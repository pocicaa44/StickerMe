use std::ffi::CStr;
use std::mem::MaybeUninit;
use std::ptr;
use std::slice;

use image::RgbaImage;
use libwebp_sys::{
    WebPAnimEncoder, WebPAnimEncoderAdd, WebPAnimEncoderAssemble, WebPAnimEncoderDelete,
    WebPAnimEncoderGetError, WebPAnimEncoderNewInternal, WebPAnimEncoderOptions,
    WebPAnimEncoderOptionsInitInternal, WebPConfig, WebPData, WebPDataClear, WebPEncode,
    WebPGetMuxABIVersion, WebPMemoryWrite, WebPMemoryWriter, WebPMemoryWriterClear,
    WebPMemoryWriterInit, WebPMuxAnimParams, WebPPicture, WebPPictureFree, WebPPictureImportRGBA,
    WebPValidateConfig,
};

use crate::error::{StickerError, StickerResult};

const STATIC_QUALITY_LADDER: &[f32] = &[
    90.0, 80.0, 70.0, 60.0, 50.0, 40.0, 30.0, 20.0, 15.0, 10.0, 5.0, 1.0,
];
const STATIC_CANVAS_PX: u32 = 512;
const ANIM_MIN_QUALITY: f32 = 4.0;
const ANIM_MAX_QUALITY: f32 = 82.0;
const ANIM_FAST_METHOD: i32 = 2;
const ANIM_TIGHT_METHOD: i32 = 3;
const ANIM_MAX_PROBES_PER_ROUND: usize = 4;

pub const MIN_ANIM_FRAME_DURATION_MS: u32 = 8;
pub const MAX_ANIM_TOTAL_DURATION_MS: u64 = 10_000;
const COLLAPSED_FRAME_DURATION_MS: u32 = 500;
const COLLAPSED_FRAME_COUNT: u32 = 2;

/// RAII wrapper for a `libwebp` `WebPPicture`.
struct ManagedPicture(WebPPicture);

impl ManagedPicture {
    fn from_rgba(img: &RgbaImage) -> StickerResult<Self> {
        let width_i32 = i32::try_from(img.width())
            .map_err(|_| StickerError::InvalidDimensions("Image width exceeds i32".into()))?;
        let height_i32 = i32::try_from(img.height())
            .map_err(|_| StickerError::InvalidDimensions("Image height exceeds i32".into()))?;
        let stride = width_i32
            .checked_mul(4)
            .ok_or_else(|| StickerError::InvalidDimensions("Image row stride overflow".into()))?;

        let mut pic = WebPPicture::new()
            .map_err(|_| StickerError::Encode("Failed to initialize WebPPicture".into()))?;
        pic.use_argb = 1;
        pic.width = width_i32;
        pic.height = height_i32;

        // SAFETY: `pic` is validly initialized with matching width/height, and `img.as_raw()`
        // holds exactly `width * height * 4` tightly packed RGBA bytes for the import copy.
        let imported =
            unsafe { WebPPictureImportRGBA(&mut pic, img.as_raw().as_ptr(), stride) };
        let managed = Self(pic);
        if imported == 0 {
            return Err(StickerError::Encode(format!(
                "WebPPictureImportRGBA failed: {:?}",
                managed.0.error_code
            )));
        }
        Ok(managed)
    }
}

impl Drop for ManagedPicture {
    fn drop(&mut self) {
        // SAFETY: `self.0` was initialized by `WebPPicture::new()`.
        unsafe { WebPPictureFree(&mut self.0) };
    }
}

/// RAII wrapper for `WebPMemoryWriter`.
struct ManagedWriter(WebPMemoryWriter);

impl ManagedWriter {
    fn new() -> Self {
        let mut writer = MaybeUninit::<WebPMemoryWriter>::uninit();
        // SAFETY: `writer` is a valid non-null stack allocation initialized by libwebp.
        unsafe {
            WebPMemoryWriterInit(writer.as_mut_ptr());
            Self(writer.assume_init())
        }
    }

    fn as_slice(&self) -> &[u8] {
        if self.0.mem.is_null() || self.0.size == 0 {
            &[]
        } else {
            // SAFETY: libwebp guarantees `mem` is valid for `size` initialized bytes.
            unsafe { slice::from_raw_parts(self.0.mem, self.0.size) }
        }
    }
}

impl Drop for ManagedWriter {
    fn drop(&mut self) {
        // SAFETY: `self.0` was initialized by `WebPMemoryWriterInit`.
        unsafe { WebPMemoryWriterClear(&mut self.0) };
    }
}

/// RAII wrapper for `WebPAnimEncoder`.
struct ManagedAnimEncoder(*mut WebPAnimEncoder);

impl ManagedAnimEncoder {
    fn new(width: u32, height: u32) -> StickerResult<Self> {
        let width_i32 = i32::try_from(width)
            .map_err(|_| StickerError::InvalidDimensions("Canvas width exceeds i32".into()))?;
        let height_i32 = i32::try_from(height)
            .map_err(|_| StickerError::InvalidDimensions("Canvas height exceeds i32".into()))?;
        let abi = WebPGetMuxABIVersion();

        let mut opts_uninit = MaybeUninit::<WebPAnimEncoderOptions>::uninit();
        // SAFETY: `opts_uninit` is a valid pointer initialized with matching mux ABI version.
        let init_ok =
            unsafe { WebPAnimEncoderOptionsInitInternal(opts_uninit.as_mut_ptr(), abi) };
        if init_ok == 0 {
            return Err(StickerError::Encode(
                "WebPAnimEncoderOptionsInitInternal failed".into(),
            ));
        }

        // SAFETY: `init_ok != 0` guarantees `opts_uninit` is initialized.
        let mut opts = unsafe { opts_uninit.assume_init() };
        opts.anim_params = WebPMuxAnimParams {
            bgcolor: 0,
            loop_count: 0,
        };
        opts.allow_mixed = 0;

        // SAFETY: `opts` is initialized and valid for the call; null return is checked below.
        let ptr = unsafe { WebPAnimEncoderNewInternal(width_i32, height_i32, &opts, abi) };
        if ptr.is_null() {
            return Err(StickerError::Encode(
                "WebPAnimEncoderNewInternal returned null".into(),
            ));
        }
        Ok(Self(ptr))
    }

    fn last_error(&self) -> String {
        // SAFETY: `self.0` is a valid non-null encoder owned by `self`.
        let err_ptr = unsafe { WebPAnimEncoderGetError(self.0) };
        if err_ptr.is_null() {
            return "Unknown libwebp animation encoder error".to_string();
        }
        // SAFETY: libwebp returns a NUL-terminated static or encoder-owned C string.
        unsafe { CStr::from_ptr(err_ptr) }
            .to_string_lossy()
            .into_owned()
    }
}

impl Drop for ManagedAnimEncoder {
    fn drop(&mut self) {
        if !self.0.is_null() {
            // SAFETY: `self.0` was created by `WebPAnimEncoderNewInternal`.
            unsafe { WebPAnimEncoderDelete(self.0) };
        }
    }
}

/// RAII wrapper for `WebPData` populated by libwebp.
struct ManagedWebPData(WebPData);

impl ManagedWebPData {
    fn as_slice(&self) -> &[u8] {
        if self.0.bytes.is_null() || self.0.size == 0 {
            &[]
        } else {
            // SAFETY: libwebp guarantees `bytes` is valid for `size` bytes.
            unsafe { slice::from_raw_parts(self.0.bytes, self.0.size) }
        }
    }
}

impl Drop for ManagedWebPData {
    fn drop(&mut self) {
        // SAFETY: `self.0` holds libwebp-allocated memory or null/0.
        unsafe { WebPDataClear(&mut self.0) };
    }
}

fn build_lossy_config(
    quality: f32,
    alpha_quality: i32,
    method: i32,
) -> StickerResult<WebPConfig> {
    let mut cfg = WebPConfig::new()
        .map_err(|_| StickerError::Encode("Failed to initialize libwebp WebPConfig".into()))?;
    cfg.lossless = 0;
    cfg.quality = quality.clamp(0.0, 100.0);
    cfg.alpha_compression = 1;
    cfg.alpha_filtering = 1;
    cfg.alpha_quality = alpha_quality.clamp(0, 100);
    cfg.method = method.clamp(0, 6);
    cfg.pass = 1;
    cfg.exact = 0;

    // SAFETY: `cfg` is initialized by `WebPConfig::new()`.
    if unsafe { WebPValidateConfig(&cfg) } == 0 {
        return Err(StickerError::Encode("Invalid libwebp WebPConfig".into()));
    }
    Ok(cfg)
}

fn encode_static_once(img: &RgbaImage, cfg: &WebPConfig) -> StickerResult<Vec<u8>> {
    let mut pic = ManagedPicture::from_rgba(img)?;
    let mut writer = ManagedWriter::new();
    pic.0.writer = Some(WebPMemoryWrite);
    pic.0.custom_ptr = (&mut writer.0 as *mut WebPMemoryWriter).cast();

    // SAFETY: `cfg` is validated, `pic.0` is valid, and `writer.0` outlives the call.
    let ok = unsafe { WebPEncode(cfg, &mut pic.0) };
    if ok == 0 {
        return Err(StickerError::Encode(format!(
            "libwebp static encode failed: {:?}",
            pic.0.error_code
        )));
    }
    Ok(writer.as_slice().to_vec())
}

/// Encodes a static non-animated lossy WebP adaptively until `bytes.len() <= target_max_bytes`.
pub fn encode_static_webp_adaptive(
    img: &RgbaImage,
    target_max_bytes: usize,
) -> StickerResult<Vec<u8>> {
    let mut last_size = 0usize;

    for &q in STATIC_QUALITY_LADDER {
        let alpha_q = if q <= 15.0 {
            35
        } else {
            (q as i32).clamp(50, 95)
        };
        let method = if q <= 20.0 { 6 } else { 4 };
        let cfg = build_lossy_config(q, alpha_q, method)?;
        let encoded = encode_static_once(img, &cfg)?;
        last_size = encoded.len();
        if last_size <= target_max_bytes {
            return Ok(encoded);
        }
    }

    Err(StickerError::SizeLimitExceeded {
        max_bytes: target_max_bytes as u64,
        actual_bytes: last_size as u64,
    })
}

/// Encodes an animated WebP (`VP8X` anim + `ANIM` loop 0 + `ANMF`) using a smart initial quality
/// estimate, fast `method = 2` bounded binary search (with optional single `method = 3` tight
/// fallback), and zero-clone index-based frame downsampling when needed to stay within budget.
pub fn encode_animated_webp_adaptive(
    frames: &[RgbaImage],
    durations_ms: &[u32],
    target_max_bytes: usize,
) -> StickerResult<Vec<u8>> {
    if frames.is_empty() {
        return Err(StickerError::InvalidArgument(
            "Animated sticker requires at least one frame".into(),
        ));
    }
    if frames.len() != durations_ms.len() {
        return Err(StickerError::InvalidArgument(format!(
            "Frame count ({}) does not match durations count ({})",
            frames.len(),
            durations_ms.len()
        )));
    }

    let first = frames
        .first()
        .ok_or_else(|| StickerError::InvalidArgument("Missing initial animation frame".into()))?;
    let width = first.width();
    let height = first.height();
    for frame in frames {
        if frame.width() != width || frame.height() != height {
            return Err(StickerError::InvalidDimensions(
                "All animated frames must share identical dimensions".into(),
            ));
        }
    }

    // Fast-path: identical 512x512 frames (e.g., solid-color or frozen video segment) would make
    // libwebp spend ~20s deduplicating down to 1 ANMF chunk, which WhatsApp rejects. Encode one
    // static WebP and losslessly wrap as 2x500ms ANMF frames (flags=0x02, instant & WA-valid).
    if width == STATIC_CANVAS_PX && height == STATIC_CANVAS_PX && all_frames_identical(frames) {
        let static_budget = (target_max_bytes.saturating_sub(256) / 2).max(1);
        let static_bytes = encode_static_webp_adaptive(first, static_budget)?;
        return wrap_static_webp_as_animated(
            &static_bytes,
            COLLAPSED_FRAME_DURATION_MS,
            COLLAPSED_FRAME_COUNT,
        );
    }

    let mut last_size = 0usize;
    let mut current_indices: Vec<usize> = (0..frames.len()).collect();
    let mut current_durations: Vec<u32> = durations_ms.to_vec();
    let mut start_q_override: Option<f32> = None;

    loop {
        let mut lo = ANIM_MIN_QUALITY;
        let mut hi = ANIM_MAX_QUALITY;
        let mut q = start_q_override
            .unwrap_or_else(|| estimate_initial_anim_quality(current_indices.len(), target_max_bytes))
            .clamp(lo, hi);
        let mut best_fit: Option<Vec<u8>> = None;
        let mut exhausted_low = false;

        for _ in 0..ANIM_MAX_PROBES_PER_ROUND {
            let alpha_q = alpha_quality_for(q);
            let encoded = encode_anim_once_indexed(
                frames,
                &current_indices,
                &current_durations,
                width,
                height,
                q,
                alpha_q,
                ANIM_FAST_METHOD,
            )?;
            let sz = encoded.len();
            last_size = sz;

            if sz <= target_max_bytes {
                best_fit = Some(encoded);
                let well_packed = sz >= (target_max_bytes.saturating_mul(72)) / 100;
                if well_packed || q >= hi - 4.0 || (hi - lo) <= 8.0 {
                    if let Some(fit) = best_fit {
                        return Ok(fit);
                    }
                }
                lo = q;
                let ratio = (target_max_bytes as f32 / sz.max(1) as f32).min(2.2);
                let next_q = (q * ratio.powf(0.55)).clamp(lo, hi);
                if next_q <= lo + 3.0 {
                    if let Some(fit) = best_fit {
                        return Ok(fit);
                    }
                }
                q = next_q;
            } else {
                hi = q;
                if let Some(fit) = best_fit {
                    if (hi - lo) <= 8.0 {
                        return Ok(fit);
                    }
                    best_fit = Some(fit);
                    q = ((lo + hi) * 0.5).clamp(lo, hi);
                } else {
                    if q <= lo + 0.5 {
                        exhausted_low = true;
                        break;
                    }
                    let ratio = (target_max_bytes as f32 / sz.max(1) as f32).clamp(0.15, 0.92);
                    let est = (q * ratio.powf(0.85)).clamp(lo, (hi - 3.0).max(lo));
                    q = if est <= lo + 2.0 { lo } else { est };
                }
            }
        }

        if let Some(fit) = best_fit {
            return Ok(fit);
        }

        // Single tight-effort fallback at low quality when close to budget before dropping frames.
        if !exhausted_low || last_size <= (target_max_bytes.saturating_mul(115)) / 100 {
            let tight = encode_anim_once_indexed(
                frames,
                &current_indices,
                &current_durations,
                width,
                height,
                ANIM_MIN_QUALITY,
                alpha_quality_for(ANIM_MIN_QUALITY),
                ANIM_TIGHT_METHOD,
            )?;
            last_size = tight.len();
            if last_size <= target_max_bytes {
                return Ok(tight);
            }
        }

        if current_indices.len() <= 2 {
            break;
        }

        let target_count = ((current_indices.len() * 3) / 4)
            .max(2)
            .min(current_indices.len() - 1);
        let (down_indices, down_durations) =
            downsample_indices(&current_indices, &current_durations, target_count)?;
        current_indices = down_indices;
        current_durations = down_durations;
        start_q_override = Some(if last_size > (target_max_bytes.saturating_mul(140)) / 100 {
            16.0
        } else {
            24.0
        });
    }

    Err(StickerError::SizeLimitExceeded {
        max_bytes: target_max_bytes as u64,
        actual_bytes: last_size as u64,
    })
}

fn estimate_initial_anim_quality(frame_count: usize, target_max_bytes: usize) -> f32 {
    let bytes_per_frame = target_max_bytes / frame_count.max(1);
    match bytes_per_frame {
        30_000.. => 72.0,
        18_000..=29_999 => 58.0,
        11_000..=17_999 => 46.0,
        7_500..=10_999 => 36.0,
        5_000..=7_499 => 26.0,
        _ => 18.0,
    }
}

fn alpha_quality_for(quality: f32) -> i32 {
    if quality <= 18.0 {
        35
    } else {
        (quality as i32).clamp(45, 85)
    }
}

fn encode_anim_once_indexed(
    frames: &[RgbaImage],
    indices: &[usize],
    durations_ms: &[u32],
    width: u32,
    height: u32,
    quality: f32,
    alpha_quality: i32,
    method: i32,
) -> StickerResult<Vec<u8>> {
    let cfg = build_lossy_config(quality, alpha_quality, method)?;
    let encoder = ManagedAnimEncoder::new(width, height)?;

    let mut timestamp_ms: i32 = 0;
    for (&idx, &dur) in indices.iter().zip(durations_ms.iter()) {
        let frame = frames
            .get(idx)
            .ok_or_else(|| StickerError::InvalidArgument("Frame index out of range".into()))?;
        let clamped = dur.max(MIN_ANIM_FRAME_DURATION_MS);
        let frame_ts = timestamp_ms;
        timestamp_ms = timestamp_ms
            .checked_add(i32::try_from(clamped).map_err(|_| {
                StickerError::InvalidArgument(format!("Frame duration overflow: {clamped}ms"))
            })?)
            .ok_or(StickerError::DurationExceeded {
                max_ms: MAX_ANIM_TOTAL_DURATION_MS,
                actual_ms: u64::MAX,
            })?;

        let mut pic = ManagedPicture::from_rgba(frame)?;
        // SAFETY: `encoder.0` is valid, `pic.0` is initialized with canvas dimensions, `cfg` is
        // validated, and `frame_ts` strictly increases across frames.
        let ok = unsafe { WebPAnimEncoderAdd(encoder.0, &mut pic.0, frame_ts, &cfg) };
        if ok == 0 {
            return Err(StickerError::Encode(format!(
                "WebPAnimEncoderAdd failed: {}",
                encoder.last_error()
            )));
        }
    }

    // Flush with the exact final cumulative timestamp so the last frame keeps its true duration.
    // SAFETY: Passing NULL frame and NULL config signals end-of-stream per libwebp API.
    let flush_ok = unsafe { WebPAnimEncoderAdd(encoder.0, ptr::null_mut(), timestamp_ms, ptr::null()) };
    if flush_ok == 0 {
        return Err(StickerError::Encode(format!(
            "WebPAnimEncoderAdd flush failed: {}",
            encoder.last_error()
        )));
    }

    let mut webp_data = WebPData::default();
    // SAFETY: `encoder.0` is valid and `webp_data` is initialized to null/0 before assembly.
    let assemble_ok = unsafe { WebPAnimEncoderAssemble(encoder.0, &mut webp_data) };
    let managed = ManagedWebPData(webp_data);
    if assemble_ok == 0 {
        return Err(StickerError::Encode(format!(
            "WebPAnimEncoderAssemble failed: {}",
            encoder.last_error()
        )));
    }

    let bytes = managed.as_slice().to_vec();
    if bytes.is_empty() {
        return Err(StickerError::Encode(
            "libwebp AnimEncoder produced empty output".into(),
        ));
    }

    ensure_animated_container(bytes, width, height, durations_ms)
}

fn downsample_indices(
    indices: &[usize],
    durations_ms: &[u32],
    target_count: usize,
) -> StickerResult<(Vec<usize>, Vec<u32>)> {
    let n = indices.len();
    if target_count == 0 || target_count >= n || durations_ms.len() != n {
        return Err(StickerError::InvalidArgument(
            "Invalid downsample target count".into(),
        ));
    }

    let mut out_indices = Vec::with_capacity(target_count);
    let mut out_durations = Vec::with_capacity(target_count);

    for i in 0..target_count {
        let start = (i * n) / target_count;
        let end = (((i + 1) * n) / target_count).max(start + 1).min(n);
        let &src_idx = indices
            .get(start)
            .ok_or_else(|| StickerError::InvalidArgument("Frame index out of range".into()))?;
        let mut dur_sum: u32 = 0;
        for d in durations_ms.get(start..end).unwrap_or(&[]) {
            dur_sum = dur_sum.saturating_add((*d).max(MIN_ANIM_FRAME_DURATION_MS));
        }
        out_indices.push(src_idx);
        out_durations.push(dur_sum.max(MIN_ANIM_FRAME_DURATION_MS));
    }

    Ok((out_indices, out_durations))
}

/// Losslessly re-muxes a valid static 512x512 WebP (`VP8 `, `VP8L`, or `VP8X`+`ALPH`+`VP8 `)
/// into a WhatsApp-compliant animated WebP container with `frame_count` identical `ANMF` frames
/// of `frame_duration_ms` each, zero pixel decode/re-encode, metadata chunks stripped, and
/// `ANMF` flags `0x02` (do-not-blend + do-not-dispose) so alpha pixels never double-composite.
pub fn wrap_static_webp_as_animated(
    bytes: &[u8],
    frame_duration_ms: u32,
    frame_count: u32,
) -> StickerResult<Vec<u8>> {
    if frame_count == 0 {
        return Err(StickerError::InvalidArgument(
            "frame_count must be at least 1".into(),
        ));
    }
    if frame_duration_ms < MIN_ANIM_FRAME_DURATION_MS {
        return Err(StickerError::Validation(format!(
            "frame_duration_ms {frame_duration_ms}ms is below minimum {MIN_ANIM_FRAME_DURATION_MS}ms"
        )));
    }
    let total_dur = u64::from(frame_duration_ms)
        .checked_mul(u64::from(frame_count))
        .ok_or(StickerError::DurationExceeded {
            max_ms: MAX_ANIM_TOTAL_DURATION_MS,
            actual_ms: u64::MAX,
        })?;
    if total_dur > MAX_ANIM_TOTAL_DURATION_MS {
        return Err(StickerError::DurationExceeded {
            max_ms: MAX_ANIM_TOTAL_DURATION_MS,
            actual_ms: total_dur,
        });
    }
    if frame_duration_ms > 0x00FF_FFFF {
        return Err(StickerError::InvalidArgument(format!(
            "frame_duration_ms exceeds 24-bit ANMF limit: {frame_duration_ms}"
        )));
    }

    if bytes.len() < 12
        || bytes.get(0..4) != Some(b"RIFF".as_slice())
        || bytes.get(8..12) != Some(b"WEBP".as_slice())
    {
        return Err(StickerError::Validation(
            "Invalid WebP RIFF/WEBP header".into(),
        ));
    }

    let riff_size_bytes: [u8; 4] = bytes
        .get(4..8)
        .and_then(|s| s.try_into().ok())
        .ok_or_else(|| StickerError::Validation("Truncated RIFF size field".into()))?;
    let expected_len = u64::from(u32::from_le_bytes(riff_size_bytes))
        .checked_add(8)
        .ok_or_else(|| StickerError::Validation("RIFF size overflow".into()))?;
    if expected_len != bytes.len() as u64 {
        return Err(StickerError::Validation(format!(
            "RIFF size mismatch: header declares {expected_len} bytes, input has {} bytes",
            bytes.len()
        )));
    }

    let mut vp8x_dims: Option<(u32, u32)> = None;
    let mut vp8x_has_alpha = false;
    let mut bitstream_dims: Option<(u32, u32)> = None;
    let mut alph_chunk: Option<&[u8]> = None;
    let mut vp8_chunk: Option<&[u8]> = None;
    let mut vp8l_chunk: Option<&[u8]> = None;
    let mut vp8l_has_alpha = false;

    let mut cursor = 12usize;
    while cursor < bytes.len() {
        let header_end = cursor
            .checked_add(8)
            .ok_or_else(|| StickerError::Validation("WebP chunk offset overflow".into()))?;
        let fourcc = bytes
            .get(cursor..cursor.checked_add(4).ok_or_else(|| {
                StickerError::Validation("WebP FourCC offset overflow".into())
            })?)
            .ok_or_else(|| StickerError::Validation("Truncated WebP chunk header".into()))?;
        let sz_bytes: [u8; 4] = bytes
            .get(cursor + 4..header_end)
            .and_then(|s| s.try_into().ok())
            .ok_or_else(|| StickerError::Validation("Truncated WebP chunk size".into()))?;
        let chunk_size = u32::from_le_bytes(sz_bytes) as usize;
        let payload_end = header_end
            .checked_add(chunk_size)
            .ok_or_else(|| StickerError::Validation("WebP chunk payload overflow".into()))?;
        let padded_end = payload_end
            .checked_add(chunk_size % 2)
            .ok_or_else(|| StickerError::Validation("WebP chunk padding overflow".into()))?;
        if padded_end > bytes.len() {
            return Err(StickerError::Validation(
                "Truncated WebP chunk payload or missing padding byte".into(),
            ));
        }
        let payload = &bytes[header_end..payload_end];
        let full_chunk = &bytes[cursor..padded_end];

        match fourcc {
            b"VP8X" => {
                if payload.len() < 10 {
                    return Err(StickerError::Validation(
                        "Truncated VP8X chunk payload".into(),
                    ));
                }
                let flags = payload[0];
                if (flags & 0x02) != 0 {
                    return Err(StickerError::Validation(
                        "Input WebP is already animated (VP8X animation flag set)".into(),
                    ));
                }
                let w = u32::from_le_bytes([payload[4], payload[5], payload[6], 0])
                    .checked_add(1)
                    .ok_or_else(|| StickerError::Validation("Invalid VP8X width".into()))?;
                let h = u32::from_le_bytes([payload[7], payload[8], payload[9], 0])
                    .checked_add(1)
                    .ok_or_else(|| StickerError::Validation("Invalid VP8X height".into()))?;
                vp8x_dims = Some((w, h));
                vp8x_has_alpha = (flags & 0x10) != 0;
            }
            b"ANIM" | b"ANMF" => {
                return Err(StickerError::Validation(
                    "Input WebP is already animated (ANIM/ANMF chunk present)".into(),
                ));
            }
            b"ICCP" | b"EXIF" | b"XMP " => {
                // Metadata chunks are stripped from the animated container.
            }
            b"ALPH" => {
                if alph_chunk.is_some() {
                    return Err(StickerError::Validation(
                        "Duplicate ALPH chunk in static WebP".into(),
                    ));
                }
                if payload.is_empty() {
                    return Err(StickerError::Validation(
                        "Empty ALPH chunk in static WebP".into(),
                    ));
                }
                alph_chunk = Some(full_chunk);
            }
            b"VP8 " => {
                if vp8_chunk.is_some() || vp8l_chunk.is_some() {
                    return Err(StickerError::Validation(
                        "Multiple image bitstream chunks in static WebP".into(),
                    ));
                }
                bitstream_dims = Some(parse_vp8_keyframe_dims(payload)?);
                vp8_chunk = Some(full_chunk);
            }
            b"VP8L" => {
                if vp8l_chunk.is_some() || vp8_chunk.is_some() {
                    return Err(StickerError::Validation(
                        "Multiple image bitstream chunks in static WebP".into(),
                    ));
                }
                let (w, h, has_alpha) = parse_vp8l_header(payload)?;
                bitstream_dims = Some((w, h));
                vp8l_has_alpha = has_alpha;
                vp8l_chunk = Some(full_chunk);
            }
            _ => {
                // Ignore unknown ancillary chunks cleanly.
            }
        }

        cursor = padded_end;
    }

    let (width, height) = bitstream_dims.ok_or_else(|| {
        StickerError::Validation("Static WebP is missing VP8 or VP8L image chunk".into())
    })?;
    if width != STATIC_CANVAS_PX || height != STATIC_CANVAS_PX {
        return Err(StickerError::InvalidDimensions(format!(
            "Static WebP must be {STATIC_CANVAS_PX}x{STATIC_CANVAS_PX}, got {width}x{height}"
        )));
    }
    if let Some((xw, xh)) = vp8x_dims {
        if xw != STATIC_CANVAS_PX || xh != STATIC_CANVAS_PX {
            return Err(StickerError::InvalidDimensions(format!(
                "VP8X canvas must be {STATIC_CANVAS_PX}x{STATIC_CANVAS_PX}, got {xw}x{xh}"
            )));
        }
        if xw != width || xh != height {
            return Err(StickerError::InvalidDimensions(format!(
                "VP8X canvas ({xw}x{xh}) does not match bitstream ({width}x{height})"
            )));
        }
    }

    if alph_chunk.is_some() && vp8_chunk.is_none() {
        return Err(StickerError::Validation(
            "Static WebP contains ALPH chunk without VP8 bitstream".into(),
        ));
    }

    let (frame_part_a, frame_part_b, has_alpha): (&[u8], &[u8], bool) = match (vp8l_chunk, vp8_chunk)
    {
        (Some(vp8l), None) => (vp8l, &[], vp8l_has_alpha || vp8x_has_alpha),
        (None, Some(vp8)) => {
            if let Some(alph) = alph_chunk {
                (alph, vp8, true)
            } else {
                (vp8, &[], false)
            }
        }
        _ => {
            return Err(StickerError::Validation(
                "Static WebP must contain exactly one VP8 or VP8L image chunk".into(),
            ));
        }
    };

    let frame_data_len = frame_part_a
        .len()
        .checked_add(frame_part_b.len())
        .ok_or_else(|| StickerError::Encode("Frame bitstream size overflow".into()))?;
    let anmf_payload_len = 16usize
        .checked_add(frame_data_len)
        .ok_or_else(|| StickerError::Encode("ANMF payload size overflow".into()))?;
    let anmf_len_u32 = u32::try_from(anmf_payload_len)
        .map_err(|_| StickerError::Encode("ANMF payload size exceeds u32".into()))?;
    let anmf_total_len = 8usize
        .checked_add(anmf_payload_len)
        .and_then(|s| s.checked_add(anmf_payload_len % 2))
        .ok_or_else(|| StickerError::Encode("ANMF chunk size overflow".into()))?;
    let all_frames_len = anmf_total_len
        .checked_mul(frame_count as usize)
        .ok_or_else(|| StickerError::Encode("Total animated WebP size overflow".into()))?;
    let total_capacity = 44usize
        .checked_add(all_frames_len)
        .ok_or_else(|| StickerError::Encode("Output capacity overflow".into()))?;

    let w_le = (STATIC_CANVAS_PX - 1).to_le_bytes();
    let h_le = (STATIC_CANVAS_PX - 1).to_le_bytes();
    let d_le = frame_duration_ms.to_le_bytes();
    let vp8x_flags: u8 = 0x02 | if has_alpha { 0x10 } else { 0x00 };

    let mut out = Vec::with_capacity(total_capacity);
    out.extend_from_slice(b"RIFF");
    out.extend_from_slice(&0u32.to_le_bytes());
    out.extend_from_slice(b"WEBP");

    // VP8X (10-byte payload): animation flag (0x02) + alpha flag (0x10) when present.
    out.extend_from_slice(b"VP8X");
    out.extend_from_slice(&10u32.to_le_bytes());
    out.push(vp8x_flags);
    out.extend_from_slice(&[0, 0, 0]);
    out.extend_from_slice(&[w_le[0], w_le[1], w_le[2]]);
    out.extend_from_slice(&[h_le[0], h_le[1], h_le[2]]);

    // ANIM (6-byte payload): transparent background + infinite loop (0).
    out.extend_from_slice(b"ANIM");
    out.extend_from_slice(&6u32.to_le_bytes());
    out.extend_from_slice(&[0, 0, 0, 0]);
    out.extend_from_slice(&0u16.to_le_bytes());

    // Emit `frame_count` identical ANMF chunks with flags = 0x02 (do-not-blend + do-not-dispose).
    for _ in 0..frame_count {
        out.extend_from_slice(b"ANMF");
        out.extend_from_slice(&anmf_len_u32.to_le_bytes());
        out.extend_from_slice(&[0, 0, 0]); // x offset / 2
        out.extend_from_slice(&[0, 0, 0]); // y offset / 2
        out.extend_from_slice(&[w_le[0], w_le[1], w_le[2]]);
        out.extend_from_slice(&[h_le[0], h_le[1], h_le[2]]);
        out.extend_from_slice(&[d_le[0], d_le[1], d_le[2]]);
        out.push(0x02);
        out.extend_from_slice(frame_part_a);
        if !frame_part_b.is_empty() {
            out.extend_from_slice(frame_part_b);
        }
        if anmf_payload_len % 2 != 0 {
            out.push(0);
        }
    }

    let riff_size = u32::try_from(out.len().saturating_sub(8))
        .map_err(|_| StickerError::Encode("RIFF container exceeds u32".into()))?;
    if let Some(slot) = out.get_mut(4..8) {
        slot.copy_from_slice(&riff_size.to_le_bytes());
    }
    Ok(out)
}

fn parse_vp8_keyframe_dims(payload: &[u8]) -> StickerResult<(u32, u32)> {
    if payload.len() < 10 {
        return Err(StickerError::Validation(
            "Truncated VP8 bitstream header".into(),
        ));
    }
    if (payload[0] & 0x01) != 0 {
        return Err(StickerError::Validation(
            "VP8 bitstream is not a key frame".into(),
        ));
    }
    if payload.get(3..6) != Some(&[0x9D, 0x01, 0x2A][..]) {
        return Err(StickerError::Validation(
            "Invalid VP8 key frame start code".into(),
        ));
    }
    let w = u32::from(u16::from_le_bytes([payload[6], payload[7]]) & 0x3FFF);
    let h = u32::from(u16::from_le_bytes([payload[8], payload[9]]) & 0x3FFF);
    Ok((w, h))
}

fn parse_vp8l_header(payload: &[u8]) -> StickerResult<(u32, u32, bool)> {
    if payload.len() < 5 {
        return Err(StickerError::Validation(
            "Truncated VP8L bitstream header".into(),
        ));
    }
    if payload[0] != 0x2F {
        return Err(StickerError::Validation(
            "Invalid VP8L signature byte".into(),
        ));
    }
    let bits = u32::from_le_bytes([payload[1], payload[2], payload[3], payload[4]]);
    let w = (bits & 0x3FFF) + 1;
    let h = ((bits >> 14) & 0x3FFF) + 1;
    let has_alpha = ((bits >> 28) & 1) != 0;
    Ok((w, h, has_alpha))
}

fn all_frames_identical(frames: &[RgbaImage]) -> bool {
    let Some(first) = frames.first() else {
        return false;
    };
    let first_bytes = first.as_raw();
    frames.iter().skip(1).all(|f| f.as_raw() == first_bytes)
}

/// Ensures the encoded WebP is a valid WhatsApp animated container (`VP8X(anim)+ANIM(loop=0)`)
/// with at least 2 `ANMF` chunks.
///
/// `libwebp` collapses identical or near-identical lossy frames into either a static bitstream or
/// a single `ANMF` chunk (e.g., `dur=10,000 ms`), which WhatsApp rejects. Whenever `anmf_count < 2`,
/// emit 2 identical `ANMF` chunks of `500 ms` each (`1,000 ms` total, `flags=0x02`) while
/// preserving any `VP8X` alpha bit.
fn ensure_animated_container(
    bytes: Vec<u8>,
    width: u32,
    height: u32,
    _durations_ms: &[u32],
) -> StickerResult<Vec<u8>> {
    let anmf_count = count_chunk(&bytes, b"ANMF");
    if has_chunk(&bytes, b"ANIM") && has_vp8x_anim_flag(&bytes) && anmf_count >= 2 {
        return Ok(bytes);
    }

    if bytes.len() < 12 || bytes.get(0..4) != Some(b"RIFF") || bytes.get(8..12) != Some(b"WEBP") {
        return Err(StickerError::Encode(
            "Encoded animation buffer is missing RIFF/WEBP header".into(),
        ));
    }

    // Parse top-level chunks once to capture VP8X flags, any single ANMF payload, or raw bitstream.
    let mut vp8x_flags: u8 = 0x02;
    let mut saw_vp8x = false;
    let mut single_anmf_payload: Option<Vec<u8>> = None;
    let mut bitstream = Vec::new();
    let mut cursor = 12usize;
    while cursor + 8 <= bytes.len() {
        let Some(fourcc) = bytes.get(cursor..cursor + 4) else {
            break;
        };
        let size_bytes: [u8; 4] = bytes
            .get(cursor + 4..cursor + 8)
            .and_then(|s| s.try_into().ok())
            .ok_or_else(|| StickerError::Encode("Corrupt chunk size from encoder".into()))?;
        let chunk_size = u32::from_le_bytes(size_bytes) as usize;
        let payload_start = cursor
            .checked_add(8)
            .ok_or_else(|| StickerError::Encode("Chunk overflow from encoder".into()))?;
        let payload_end = payload_start
            .checked_add(chunk_size)
            .ok_or_else(|| StickerError::Encode("Chunk overflow from encoder".into()))?;
        let padded_end = payload_end
            .checked_add(chunk_size % 2)
            .ok_or_else(|| StickerError::Encode("Chunk pad overflow from encoder".into()))?;
        let safe_payload_end = payload_end.min(bytes.len());
        match fourcc {
            b"VP8X" if chunk_size >= 10 => {
                if let Some(&flags) = bytes.get(payload_start) {
                    vp8x_flags = (flags & 0x10) | 0x02;
                    saw_vp8x = true;
                }
            }
            b"ANMF" if single_anmf_payload.is_none() => {
                if let Some(payload) = bytes.get(payload_start..safe_payload_end) {
                    if payload.len() >= 16 {
                        single_anmf_payload = Some(payload.to_vec());
                    }
                }
            }
            b"ANIM" | b"ANMF" | b"ICCP" | b"EXIF" | b"XMP " => {}
            _ => {
                if let Some(chunk) = bytes.get(cursor..padded_end.min(bytes.len())) {
                    bitstream.extend_from_slice(chunk);
                }
            }
        }
        cursor = padded_end;
    }

    let w_le = width.saturating_sub(1).to_le_bytes();
    let h_le = height.saturating_sub(1).to_le_bytes();
    let d_le = COLLAPSED_FRAME_DURATION_MS.to_le_bytes();

    // Case 1: Single ANMF emitted by WebPAnimEncoder (e.g. near-identical frames deduplicated).
    // Duplicate it cleanly into 2x500ms ANMF frames (flags=0x02, do-not-blend + do-not-dispose).
    if let Some(anmf_payload) = single_anmf_payload {
        if !saw_vp8x {
            let sub = anmf_payload.get(16..).unwrap_or(&[]);
            let has_alpha = slice_has_chunk(sub, b"ALPH");
            vp8x_flags = 0x02 | if has_alpha { 0x10 } else { 0x00 };
        }
        let mut dup_payload = anmf_payload;
        dup_payload[12] = d_le[0];
        dup_payload[13] = d_le[1];
        dup_payload[14] = d_le[2];
        dup_payload[15] = 0x02;

        let anmf_len_u32 = u32::try_from(dup_payload.len())
            .map_err(|_| StickerError::Encode("ANMF size exceeds u32".into()))?;
        let pad = dup_payload.len() % 2;

        let mut out = Vec::with_capacity(44 + (8 + dup_payload.len() + pad) * (COLLAPSED_FRAME_COUNT as usize));
        out.extend_from_slice(b"RIFF");
        out.extend_from_slice(&0u32.to_le_bytes());
        out.extend_from_slice(b"WEBP");

        out.extend_from_slice(b"VP8X");
        out.extend_from_slice(&10u32.to_le_bytes());
        out.push(vp8x_flags);
        out.extend_from_slice(&[0, 0, 0]);
        out.extend_from_slice(&[w_le[0], w_le[1], w_le[2]]);
        out.extend_from_slice(&[h_le[0], h_le[1], h_le[2]]);

        out.extend_from_slice(b"ANIM");
        out.extend_from_slice(&6u32.to_le_bytes());
        out.extend_from_slice(&[0, 0, 0, 0]);
        out.extend_from_slice(&0u16.to_le_bytes());

        for _ in 0..COLLAPSED_FRAME_COUNT {
            out.extend_from_slice(b"ANMF");
            out.extend_from_slice(&anmf_len_u32.to_le_bytes());
            out.extend_from_slice(&dup_payload);
            if pad != 0 {
                out.push(0);
            }
        }

        let riff_size = u32::try_from(out.len().saturating_sub(8))
            .map_err(|_| StickerError::Encode("RIFF container exceeds u32".into()))?;
        if let Some(slot) = out.get_mut(4..8) {
            slot.copy_from_slice(&riff_size.to_le_bytes());
        }
        return Ok(out);
    }

    // Case 2: No ANMF chunk at all (static VP8/VP8L fallback). Wrap into 2x500ms ANMF chunks.
    if bitstream.is_empty() {
        return Err(StickerError::Encode(
            "No frame bitstream available to wrap into animated WebP".into(),
        ));
    }

    if !saw_vp8x {
        vp8x_flags = 0x12;
    }

    let anmf_payload_len = 16usize
        .checked_add(bitstream.len())
        .ok_or_else(|| StickerError::Encode("ANMF size overflow".into()))?;
    let anmf_len_u32 = u32::try_from(anmf_payload_len)
        .map_err(|_| StickerError::Encode("ANMF size exceeds u32".into()))?;
    let pad = anmf_payload_len % 2;

    let mut out = Vec::with_capacity(44 + (8 + anmf_payload_len + pad) * (COLLAPSED_FRAME_COUNT as usize));
    out.extend_from_slice(b"RIFF");
    out.extend_from_slice(&0u32.to_le_bytes());
    out.extend_from_slice(b"WEBP");

    // VP8X (Animation + preserved Alpha flag)
    out.extend_from_slice(b"VP8X");
    out.extend_from_slice(&10u32.to_le_bytes());
    out.push(vp8x_flags);
    out.extend_from_slice(&[0, 0, 0]);
    out.extend_from_slice(&[w_le[0], w_le[1], w_le[2]]);
    out.extend_from_slice(&[h_le[0], h_le[1], h_le[2]]);

    // ANIM (transparent bg, infinite loop = 0)
    out.extend_from_slice(b"ANIM");
    out.extend_from_slice(&6u32.to_le_bytes());
    out.extend_from_slice(&[0, 0, 0, 0]);
    out.extend_from_slice(&0u16.to_le_bytes());

    for _ in 0..COLLAPSED_FRAME_COUNT {
        out.extend_from_slice(b"ANMF");
        out.extend_from_slice(&anmf_len_u32.to_le_bytes());
        out.extend_from_slice(&[0, 0, 0]);
        out.extend_from_slice(&[0, 0, 0]);
        out.extend_from_slice(&[w_le[0], w_le[1], w_le[2]]);
        out.extend_from_slice(&[h_le[0], h_le[1], h_le[2]]);
        out.extend_from_slice(&[d_le[0], d_le[1], d_le[2]]);
        out.push(0x02);
        out.extend_from_slice(&bitstream);
        if pad != 0 {
            out.push(0);
        }
    }

    let riff_size = u32::try_from(out.len().saturating_sub(8))
        .map_err(|_| StickerError::Encode("RIFF container exceeds u32".into()))?;
    if let Some(slot) = out.get_mut(4..8) {
        slot.copy_from_slice(&riff_size.to_le_bytes());
    }
    Ok(out)
}

fn count_chunk(bytes: &[u8], target: &[u8; 4]) -> usize {
    let mut count = 0usize;
    let mut cursor = 12usize;
    while cursor + 8 <= bytes.len() {
        if bytes.get(cursor..cursor + 4) == Some(target.as_slice()) {
            count = count.saturating_add(1);
        }
        let Some(size_bytes) = bytes
            .get(cursor + 4..cursor + 8)
            .and_then(|s| <[u8; 4]>::try_from(s).ok())
        else {
            break;
        };
        let chunk_size = u32::from_le_bytes(size_bytes) as usize;
        let Some(next) = cursor
            .checked_add(8)
            .and_then(|s| s.checked_add(chunk_size))
            .and_then(|s| s.checked_add(chunk_size % 2))
        else {
            break;
        };
        cursor = next;
    }
    count
}

fn has_chunk(bytes: &[u8], target: &[u8; 4]) -> bool {
    let Some(body) = bytes.get(12..) else {
        return false;
    };
    slice_has_chunk(body, target)
}

fn slice_has_chunk(bytes: &[u8], target: &[u8; 4]) -> bool {
    let mut cursor = 0usize;
    while cursor + 8 <= bytes.len() {
        if bytes.get(cursor..cursor + 4) == Some(target.as_slice()) {
            return true;
        }
        let Some(size_bytes) = bytes
            .get(cursor + 4..cursor + 8)
            .and_then(|s| <[u8; 4]>::try_from(s).ok())
        else {
            return false;
        };
        let chunk_size = u32::from_le_bytes(size_bytes) as usize;
        let Some(next) = cursor
            .checked_add(8)
            .and_then(|s| s.checked_add(chunk_size))
            .and_then(|s| s.checked_add(chunk_size % 2))
        else {
            return false;
        };
        cursor = next;
    }
    false
}

fn has_vp8x_anim_flag(bytes: &[u8]) -> bool {
    let mut cursor = 12usize;
    while cursor + 8 <= bytes.len() {
        let Some(fourcc) = bytes.get(cursor..cursor + 4) else {
            return false;
        };
        let Some(size_bytes) = bytes
            .get(cursor + 4..cursor + 8)
            .and_then(|s| <[u8; 4]>::try_from(s).ok())
        else {
            return false;
        };
        let chunk_size = u32::from_le_bytes(size_bytes) as usize;
        if fourcc == b"VP8X" && chunk_size >= 10 {
            return bytes
                .get(cursor + 8)
                .map(|&flags| (flags & 0x02) != 0)
                .unwrap_or(false);
        }
        let Some(next) = cursor
            .checked_add(8)
            .and_then(|s| s.checked_add(chunk_size))
            .and_then(|s| s.checked_add(chunk_size % 2))
        else {
            return false;
        };
        cursor = next;
    }
    false
}

/// Evenly selects `target_count` frames while accumulating skipped frame durations so total
/// animation duration is strictly preserved and every frame duration stays `>= 8ms`.
pub fn downsample_frames(
    frames: &[RgbaImage],
    durations_ms: &[u32],
    target_count: usize,
) -> StickerResult<(Vec<RgbaImage>, Vec<u32>)> {
    let n = frames.len();
    if target_count == 0 || target_count >= n || durations_ms.len() != n {
        return Err(StickerError::InvalidArgument(
            "Invalid downsample target count".into(),
        ));
    }

    let mut out_frames = Vec::with_capacity(target_count);
    let mut out_durations = Vec::with_capacity(target_count);

    for i in 0..target_count {
        let start = (i * n) / target_count;
        let end = (((i + 1) * n) / target_count).max(start + 1).min(n);
        let frame = frames
            .get(start)
            .ok_or_else(|| StickerError::InvalidArgument("Frame index out of range".into()))?;
        let mut dur_sum: u32 = 0;
        for d in durations_ms.get(start..end).unwrap_or(&[]) {
            dur_sum = dur_sum.saturating_add((*d).max(MIN_ANIM_FRAME_DURATION_MS));
        }
        out_frames.push(frame.clone());
        out_durations.push(dur_sum.max(MIN_ANIM_FRAME_DURATION_MS));
    }

    Ok((out_frames, out_durations))
}

/// Defensively normalizes frame durations so every entry is `>= min_frame_ms` and total sum is
/// `<= max_ms`.
///
/// If `durations.len() * min_frame_ms > max_ms`, trailing frames are truncated so the minimum
/// representable duration fits within `max_ms`. If `sum > max_ms`, excess is trimmed 1 ms at a
/// time from trailing frames (wrapping right-to-left) while keeping every frame `>= min_frame_ms`.
pub fn clamp_frame_durations_to_max(
    durations: &mut Vec<u32>,
    max_ms: u32,
    min_frame_ms: u32,
) {
    if durations.is_empty() {
        return;
    }
    let safe_min = min_frame_ms.max(1);
    for d in durations.iter_mut() {
        if *d < safe_min {
            *d = safe_min;
        }
    }

    let max_frames = (max_ms / safe_min) as usize;
    if max_frames == 0 {
        durations.clear();
        return;
    }
    if durations.len() > max_frames {
        durations.truncate(max_frames);
    }

    let total: u64 = durations.iter().map(|&d| u64::from(d)).sum();
    let max_u64 = u64::from(max_ms);
    if total <= max_u64 {
        return;
    }

    let mut excess = total - max_u64;
    while excess > 0 {
        let mut trimmed_any = false;
        for d in durations.iter_mut().rev() {
            if excess == 0 {
                break;
            }
            if *d > safe_min {
                *d -= 1;
                excess -= 1;
                trimmed_any = true;
            }
        }
        if !trimmed_any {
            break;
        }
    }
}

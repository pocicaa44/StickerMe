use std::fs;
use std::path::Path;

use crate::error::{OutputMetrics, StickerError, StickerResult};

pub const STATIC_SIZE_PX: u32 = 512;
pub const TRAY_SIZE_PX: u32 = 96;
pub const MIN_ANIM_FRAME_DURATION_MS: u32 = 8;
pub const MAX_ANIM_DURATION_MS: u64 = 10_000;
pub const MIN_TRIM_DURATION_MS: i64 = 500;
pub const MAX_TRIM_DURATION_MS: i64 = 10_000;

const PNG_SIGNATURE: &[u8; 8] = b"\x89PNG\r\n\x1a\n";
const MAX_MP4_DEPTH: usize = 8;
const OPUS_SAMPLE_RATE: u128 = 48_000;

fn read_u16_le(buf: &[u8], offset: usize) -> Option<u16> {
    let slice = buf.get(offset..offset.checked_add(2)?)?;
    Some(u16::from_le_bytes(slice.try_into().ok()?))
}

fn read_u24_le(buf: &[u8], offset: usize) -> Option<u32> {
    let b0 = *buf.get(offset)?;
    let b1 = *buf.get(offset.checked_add(1)?)?;
    let b2 = *buf.get(offset.checked_add(2)?)?;
    Some(u32::from_le_bytes([b0, b1, b2, 0]))
}

fn read_u32_le(buf: &[u8], offset: usize) -> Option<u32> {
    let slice = buf.get(offset..offset.checked_add(4)?)?;
    Some(u32::from_le_bytes(slice.try_into().ok()?))
}

fn read_u64_le(buf: &[u8], offset: usize) -> Option<u64> {
    let slice = buf.get(offset..offset.checked_add(8)?)?;
    Some(u64::from_le_bytes(slice.try_into().ok()?))
}

fn read_u32_be(buf: &[u8], offset: usize) -> Option<u32> {
    let slice = buf.get(offset..offset.checked_add(4)?)?;
    Some(u32::from_be_bytes(slice.try_into().ok()?))
}

fn read_u64_be(buf: &[u8], offset: usize) -> Option<u64> {
    let slice = buf.get(offset..offset.checked_add(8)?)?;
    Some(u64::from_be_bytes(slice.try_into().ok()?))
}

fn read_file_checked(path: &Path, max_bytes: usize, label: &str) -> StickerResult<Vec<u8>> {
    if !path.exists() {
        return Err(StickerError::Io(format!(
            "{label} file not found: {}",
            path.display()
        )));
    }
    let meta = fs::metadata(path).map_err(|e| StickerError::from_io("stat file", e))?;
    let len = meta.len();
    if len == 0 {
        return Err(StickerError::Validation(format!(
            "{label} file is empty: {}",
            path.display()
        )));
    }
    if max_bytes == 0 {
        return Err(StickerError::InvalidArgument(
            "max_bytes must be greater than zero".into(),
        ));
    }
    if len > max_bytes as u64 {
        return Err(StickerError::SizeLimitExceeded {
            max_bytes: max_bytes as u64,
            actual_bytes: len,
        });
    }
    let bytes = fs::read(path).map_err(|e| StickerError::from_io("read file", e))?;
    if bytes.is_empty() {
        return Err(StickerError::Validation(format!(
            "{label} file is empty: {}",
            path.display()
        )));
    }
    if bytes.len() > max_bytes {
        return Err(StickerError::SizeLimitExceeded {
            max_bytes: max_bytes as u64,
            actual_bytes: bytes.len() as u64,
        });
    }
    Ok(bytes)
}

#[derive(Debug, Default)]
struct ParsedWebp {
    width: Option<u32>,
    height: Option<u32>,
    has_vp8x: bool,
    vp8x_anim_flag: bool,
    has_anim: bool,
    anmf_count: u32,
    total_duration_ms: u64,
}

fn parse_webp_bytes(bytes: &[u8]) -> StickerResult<ParsedWebp> {
    if bytes.len() < 12
        || bytes.get(0..4) != Some(b"RIFF".as_slice())
        || bytes.get(8..12) != Some(b"WEBP".as_slice())
    {
        return Err(StickerError::Validation(
            "Invalid WebP RIFF/WEBP header".into(),
        ));
    }

    let riff_size = read_u32_le(bytes, 4)
        .ok_or_else(|| StickerError::Validation("Truncated RIFF size field".into()))?;
    let expected_len = (riff_size as u64)
        .checked_add(8)
        .ok_or_else(|| StickerError::Validation("RIFF size overflow".into()))?;
    if expected_len != bytes.len() as u64 {
        return Err(StickerError::Validation(format!(
            "RIFF size mismatch: header declares {expected_len} bytes, file has {} bytes",
            bytes.len()
        )));
    }

    let mut info = ParsedWebp::default();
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
        let chunk_size = read_u32_le(bytes, cursor + 4)
            .ok_or_else(|| StickerError::Validation("Truncated WebP chunk size".into()))?
            as usize;
        let payload_end = header_end
            .checked_add(chunk_size)
            .ok_or_else(|| StickerError::Validation("WebP chunk payload overflow".into()))?;
        let payload = bytes
            .get(header_end..payload_end)
            .ok_or_else(|| StickerError::Validation("Truncated WebP chunk payload".into()))?;

        match fourcc {
            b"VP8X" => {
                if payload.len() < 10 {
                    return Err(StickerError::Validation(
                        "Truncated VP8X chunk payload".into(),
                    ));
                }
                let flags = *payload.first().ok_or_else(|| {
                    StickerError::Validation("Missing VP8X flags byte".into())
                })?;
                let w = read_u24_le(payload, 4)
                    .and_then(|v| v.checked_add(1))
                    .ok_or_else(|| StickerError::Validation("Invalid VP8X canvas width".into()))?;
                let h = read_u24_le(payload, 7)
                    .and_then(|v| v.checked_add(1))
                    .ok_or_else(|| StickerError::Validation("Invalid VP8X canvas height".into()))?;
                info.has_vp8x = true;
                info.vp8x_anim_flag = (flags & 0x02) != 0;
                info.width = Some(w);
                info.height = Some(h);
            }
            b"VP8 " => {
                if info.width.is_none() || info.height.is_none() {
                    let (w, h) = parse_vp8_dimensions(payload)?;
                    info.width = Some(w);
                    info.height = Some(h);
                }
            }
            b"VP8L" => {
                if info.width.is_none() || info.height.is_none() {
                    let (w, h) = parse_vp8l_dimensions(payload)?;
                    info.width = Some(w);
                    info.height = Some(h);
                }
            }
            b"ANIM" => {
                if payload.len() < 6 {
                    return Err(StickerError::Validation(
                        "Truncated ANIM chunk payload".into(),
                    ));
                }
                info.has_anim = true;
            }
            b"ANMF" => {
                if payload.len() < 16 {
                    return Err(StickerError::Validation(
                        "Truncated ANMF chunk payload".into(),
                    ));
                }
                let frame_x = read_u24_le(payload, 0)
                    .and_then(|v| v.checked_mul(2))
                    .ok_or_else(|| StickerError::Validation("Invalid ANMF x offset".into()))?;
                let frame_y = read_u24_le(payload, 3)
                    .and_then(|v| v.checked_mul(2))
                    .ok_or_else(|| StickerError::Validation("Invalid ANMF y offset".into()))?;
                let frame_w = read_u24_le(payload, 6)
                    .and_then(|v| v.checked_add(1))
                    .ok_or_else(|| StickerError::Validation("Invalid ANMF frame width".into()))?;
                let frame_h = read_u24_le(payload, 9)
                    .and_then(|v| v.checked_add(1))
                    .ok_or_else(|| StickerError::Validation("Invalid ANMF frame height".into()))?;
                let duration_ms = read_u24_le(payload, 12)
                    .ok_or_else(|| StickerError::Validation("Invalid ANMF frame duration".into()))?;

                if let (Some(cw), Some(ch)) = (info.width, info.height) {
                    let right = frame_x.saturating_add(frame_w);
                    let bottom = frame_y.saturating_add(frame_h);
                    if right > cw || bottom > ch {
                        return Err(StickerError::InvalidDimensions(format!(
                            "ANMF frame ({frame_x},{frame_y} {frame_w}x{frame_h}) exceeds canvas {cw}x{ch}"
                        )));
                    }
                }

                if duration_ms < MIN_ANIM_FRAME_DURATION_MS {
                    return Err(StickerError::Validation(format!(
                        "ANMF frame duration {duration_ms}ms is below minimum {MIN_ANIM_FRAME_DURATION_MS}ms"
                    )));
                }

                info.total_duration_ms = info
                    .total_duration_ms
                    .checked_add(u64::from(duration_ms))
                    .ok_or(StickerError::DurationExceeded {
                        max_ms: MAX_ANIM_DURATION_MS,
                        actual_ms: u64::MAX,
                    })?;
                info.anmf_count = info.anmf_count.saturating_add(1);
            }
            _ => {}
        }

        let pad = chunk_size % 2;
        cursor = payload_end
            .checked_add(pad)
            .ok_or_else(|| StickerError::Validation("WebP chunk padding overflow".into()))?;
        if cursor > bytes.len() {
            return Err(StickerError::Validation(
                "Missing padding byte on odd-sized WebP chunk".into(),
            ));
        }
    }

    Ok(info)
}

fn parse_vp8_dimensions(payload: &[u8]) -> StickerResult<(u32, u32)> {
    if payload.len() < 10 {
        return Err(StickerError::Validation(
            "Truncated VP8 bitstream header".into(),
        ));
    }
    let tag0 = *payload
        .first()
        .ok_or_else(|| StickerError::Validation("Missing VP8 frame tag".into()))?;
    if (tag0 & 0x01) != 0 {
        return Err(StickerError::Validation(
            "VP8 bitstream is not a key frame".into(),
        ));
    }
    if payload.get(3..6) != Some(&[0x9D, 0x01, 0x2A][..]) {
        return Err(StickerError::Validation(
            "Invalid VP8 key frame start code".into(),
        ));
    }
    let raw_w = read_u16_le(payload, 6)
        .ok_or_else(|| StickerError::Validation("Truncated VP8 width".into()))?;
    let raw_h = read_u16_le(payload, 8)
        .ok_or_else(|| StickerError::Validation("Truncated VP8 height".into()))?;
    Ok((u32::from(raw_w & 0x3FFF), u32::from(raw_h & 0x3FFF)))
}

fn parse_vp8l_dimensions(payload: &[u8]) -> StickerResult<(u32, u32)> {
    if payload.len() < 5 {
        return Err(StickerError::Validation(
            "Truncated VP8L bitstream header".into(),
        ));
    }
    if payload.first() != Some(&0x2F) {
        return Err(StickerError::Validation(
            "Invalid VP8L signature byte".into(),
        ));
    }
    let bits = read_u32_le(payload, 1)
        .ok_or_else(|| StickerError::Validation("Truncated VP8L dimensions".into()))?;
    let w = (bits & 0x3FFF) + 1;
    let h = ((bits >> 14) & 0x3FFF) + 1;
    Ok((w, h))
}

fn parse_png_dimensions(bytes: &[u8]) -> StickerResult<(u32, u32)> {
    if bytes.len() < 8 || bytes.get(0..8) != Some(PNG_SIGNATURE.as_slice()) {
        return Err(StickerError::Validation("Invalid PNG signature".into()));
    }

    let mut cursor = 8usize;
    let mut dims: Option<(u32, u32)> = None;
    let mut saw_iend = false;

    while cursor < bytes.len() {
        let len = read_u32_be(bytes, cursor)
            .ok_or_else(|| StickerError::Validation("Truncated PNG chunk length".into()))?
            as usize;
        let type_start = cursor
            .checked_add(4)
            .ok_or_else(|| StickerError::Validation("PNG offset overflow".into()))?;
        let data_start = type_start
            .checked_add(4)
            .ok_or_else(|| StickerError::Validation("PNG offset overflow".into()))?;
        let data_end = data_start
            .checked_add(len)
            .ok_or_else(|| StickerError::Validation("PNG chunk size overflow".into()))?;
        let crc_end = data_end
            .checked_add(4)
            .ok_or_else(|| StickerError::Validation("PNG CRC overflow".into()))?;

        let chunk_type = bytes
            .get(type_start..data_start)
            .ok_or_else(|| StickerError::Validation("Truncated PNG chunk type".into()))?;
        let data = bytes
            .get(data_start..data_end)
            .ok_or_else(|| StickerError::Validation("Truncated PNG chunk payload".into()))?;
        if bytes.get(data_end..crc_end).is_none() {
            return Err(StickerError::Validation("Truncated PNG chunk CRC".into()));
        }

        match chunk_type {
            b"IHDR" => {
                if data.len() < 13 {
                    return Err(StickerError::Validation("Truncated PNG IHDR chunk".into()));
                }
                let w = read_u32_be(data, 0)
                    .ok_or_else(|| StickerError::Validation("Missing PNG width".into()))?;
                let h = read_u32_be(data, 4)
                    .ok_or_else(|| StickerError::Validation("Missing PNG height".into()))?;
                if w == 0 || h == 0 {
                    return Err(StickerError::InvalidDimensions(
                        "PNG dimensions cannot be zero".into(),
                    ));
                }
                dims = Some((w, h));
            }
            b"acTL" => {
                return Err(StickerError::Validation(
                    "Tray icon PNG must not be animated (APNG acTL chunk found)".into(),
                ));
            }
            b"IEND" => {
                saw_iend = true;
                break;
            }
            _ => {}
        }

        cursor = crc_end;
    }

    if !saw_iend {
        return Err(StickerError::Validation(
            "Truncated PNG: missing IEND chunk".into(),
        ));
    }

    dims.ok_or_else(|| StickerError::Validation("PNG is missing IHDR chunk".into()))
}

pub fn validate_static_sticker(path: &Path, max_bytes: usize) -> StickerResult<OutputMetrics> {
    let bytes = read_file_checked(path, max_bytes, "Static sticker")?;
    let info = parse_webp_bytes(&bytes)?;

    if info.vp8x_anim_flag || info.has_anim || info.anmf_count > 0 {
        return Err(StickerError::Validation(
            "Static WebP sticker must not contain ANIM/ANMF chunks or animation flag".into(),
        ));
    }

    let (w, h) = match (info.width, info.height) {
        (Some(w), Some(h)) => (w, h),
        _ => {
            return Err(StickerError::InvalidDimensions(
                "Could not determine WebP dimensions".into(),
            ));
        }
    };

    if w != STATIC_SIZE_PX || h != STATIC_SIZE_PX {
        return Err(StickerError::InvalidDimensions(format!(
            "Static sticker must be {STATIC_SIZE_PX}x{STATIC_SIZE_PX}, got {w}x{h}"
        )));
    }

    Ok(OutputMetrics {
        output_path: path.to_string_lossy().into_owned(),
        byte_size: bytes.len() as u64,
        width: w,
        height: h,
        frame_count: 1,
        duration_ms: 0,
        is_animated: false,
    })
}

pub fn validate_animated_sticker(path: &Path, max_bytes: usize) -> StickerResult<OutputMetrics> {
    let bytes = read_file_checked(path, max_bytes, "Animated sticker")?;
    let info = parse_webp_bytes(&bytes)?;

    if !info.has_vp8x || !info.vp8x_anim_flag {
        return Err(StickerError::Validation(
            "Animated WebP must include VP8X chunk with animation flag set".into(),
        ));
    }
    if !info.has_anim || info.anmf_count < 2 {
        return Err(StickerError::Validation(format!(
            "Animated WebP must include ANIM chunk and at least 2 ANMF frames (got {})",
            info.anmf_count
        )));
    }

    let (w, h) = match (info.width, info.height) {
        (Some(w), Some(h)) => (w, h),
        _ => {
            return Err(StickerError::InvalidDimensions(
                "Could not determine animated WebP dimensions".into(),
            ));
        }
    };

    if w != STATIC_SIZE_PX || h != STATIC_SIZE_PX {
        return Err(StickerError::InvalidDimensions(format!(
            "Animated sticker canvas must be {STATIC_SIZE_PX}x{STATIC_SIZE_PX}, got {w}x{h}"
        )));
    }

    if info.total_duration_ms > MAX_ANIM_DURATION_MS {
        return Err(StickerError::DurationExceeded {
            max_ms: MAX_ANIM_DURATION_MS,
            actual_ms: info.total_duration_ms,
        });
    }

    Ok(OutputMetrics {
        output_path: path.to_string_lossy().into_owned(),
        byte_size: bytes.len() as u64,
        width: w,
        height: h,
        frame_count: info.anmf_count,
        duration_ms: info.total_duration_ms,
        is_animated: true,
    })
}

pub fn validate_tray_icon(path: &Path, max_bytes: usize) -> StickerResult<OutputMetrics> {
    let bytes = read_file_checked(path, max_bytes, "Tray icon")?;

    let (w, h) = if bytes.get(0..8) == Some(PNG_SIGNATURE.as_slice()) {
        parse_png_dimensions(&bytes)?
    } else {
        let info = parse_webp_bytes(&bytes)?;
        if info.vp8x_anim_flag || info.has_anim || info.anmf_count > 0 {
            return Err(StickerError::Validation(
                "Tray icon WebP must not be animated".into(),
            ));
        }
        match (info.width, info.height) {
            (Some(w), Some(h)) => (w, h),
            _ => {
                return Err(StickerError::InvalidDimensions(
                    "Could not determine tray icon dimensions".into(),
                ));
            }
        }
    };

    if w != TRAY_SIZE_PX || h != TRAY_SIZE_PX {
        return Err(StickerError::InvalidDimensions(format!(
            "Tray icon must be {TRAY_SIZE_PX}x{TRAY_SIZE_PX}, got {w}x{h}"
        )));
    }

    Ok(OutputMetrics {
        output_path: path.to_string_lossy().into_owned(),
        byte_size: bytes.len() as u64,
        width: w,
        height: h,
        frame_count: 1,
        duration_ms: 0,
        is_animated: false,
    })
}

pub fn validate_sound_file(
    path: &Path,
    max_bytes: usize,
    max_duration_ms: u64,
) -> StickerResult<OutputMetrics> {
    if max_duration_ms == 0 {
        return Err(StickerError::InvalidArgument(
            "max_duration_ms must be greater than zero".into(),
        ));
    }

    let bytes = read_file_checked(path, max_bytes, "Sound")?;
    let ext = path
        .extension()
        .and_then(|e| e.to_str())
        .map(|s| s.to_ascii_lowercase())
        .unwrap_or_default();

    let duration_ms = match ext.as_str() {
        "m4a" => validate_m4a_bytes(&bytes, max_duration_ms)?,
        "opus" => validate_opus_bytes(&bytes, max_duration_ms)?,
        _ => {
            return Err(StickerError::Validation(format!(
                "Unsupported sound file extension '.{ext}'; expected .m4a or .opus"
            )));
        }
    };

    Ok(OutputMetrics {
        output_path: path.to_string_lossy().into_owned(),
        byte_size: bytes.len() as u64,
        width: 0,
        height: 0,
        frame_count: 0,
        duration_ms,
        is_animated: false,
    })
}

fn validate_m4a_bytes(bytes: &[u8], max_duration_ms: u64) -> StickerResult<u64> {
    let mut saw_ftyp = false;
    let mut duration_ms: Option<u64> = None;

    scan_mp4_boxes(bytes, 0, true, &mut saw_ftyp, &mut duration_ms)?;

    if !saw_ftyp {
        return Err(StickerError::Validation(
            "Invalid .m4a file: missing leading ftyp box".into(),
        ));
    }

    let dur = duration_ms.ok_or_else(|| {
        StickerError::Validation("Invalid .m4a file: missing moov/mvhd duration metadata".into())
    })?;

    if dur == 0 {
        return Err(StickerError::Validation(
            "Invalid .m4a file: duration must be greater than zero".into(),
        ));
    }
    if dur > max_duration_ms {
        return Err(StickerError::DurationExceeded {
            max_ms: max_duration_ms,
            actual_ms: dur,
        });
    }

    Ok(dur)
}

fn scan_mp4_boxes(
    slice: &[u8],
    depth: usize,
    is_root: bool,
    saw_ftyp: &mut bool,
    duration_ms: &mut Option<u64>,
) -> StickerResult<()> {
    if depth > MAX_MP4_DEPTH {
        return Err(StickerError::Validation(
            "MP4 container nesting exceeds safety limit".into(),
        ));
    }

    let mut cursor = 0usize;
    while cursor < slice.len() {
        let size32 = read_u32_be(slice, cursor)
            .ok_or_else(|| StickerError::Validation("Truncated MP4 box size".into()))?;
        let box_type = slice
            .get(cursor.saturating_add(4)..cursor.saturating_add(8))
            .ok_or_else(|| StickerError::Validation("Truncated MP4 box type".into()))?;

        let (header_len, box_len) = match size32 {
            0 => (8usize, slice.len().saturating_sub(cursor)),
            1 => {
                let large = read_u64_be(slice, cursor.saturating_add(8))
                    .ok_or_else(|| StickerError::Validation("Truncated MP4 largesize".into()))?;
                let len = usize::try_from(large).map_err(|_| {
                    StickerError::Validation("MP4 largesize exceeds platform bounds".into())
                })?;
                if len < 16 {
                    return Err(StickerError::Validation("Invalid MP4 largesize".into()));
                }
                (16usize, len)
            }
            n => {
                let len = n as usize;
                if len < 8 {
                    return Err(StickerError::Validation("Invalid MP4 box size < 8".into()));
                }
                (8usize, len)
            }
        };

        let box_end = cursor
            .checked_add(box_len)
            .ok_or_else(|| StickerError::Validation("MP4 box end overflow".into()))?;
        let payload_start = cursor
            .checked_add(header_len)
            .ok_or_else(|| StickerError::Validation("MP4 payload start overflow".into()))?;
        let payload = slice
            .get(payload_start..box_end)
            .ok_or_else(|| StickerError::Validation("Truncated MP4 box payload".into()))?;

        if is_root && cursor == 0 {
            if box_type != b"ftyp" || payload.len() < 8 {
                return Err(StickerError::Validation(
                    "Invalid .m4a container: first box must be a valid ftyp atom".into(),
                ));
            }
            let major_brand = payload.get(0..4).unwrap_or(&[]);
            if major_brand != b"M4A " {
                let brand_str = String::from_utf8_lossy(major_brand);
                return Err(StickerError::Validation(format!(
                    "Invalid .m4a file: WhatsApp requires ftyp major_brand 'M4A ', got '{brand_str}'"
                )));
            }
            *saw_ftyp = true;
        }

        match box_type {
            b"edts" | b"elst" => {
                return Err(StickerError::Validation(
                    "Invalid .m4a file: WhatsApp forbids edts/elst edit list boxes".into(),
                ));
            }
            b"mvhd" => {
                let dur = parse_mvhd_duration_ms(payload)?;
                *duration_ms = Some(dur);
            }
            b"moov" | b"trak" | b"mdia" | b"minf" | b"dinf" | b"stbl" | b"udta" => {
                scan_mp4_boxes(payload, depth + 1, false, saw_ftyp, duration_ms)?;
            }
            b"meta" => {
                if let Some(children) = meta_children_slice(payload) {
                    scan_mp4_boxes(children, depth + 1, false, saw_ftyp, duration_ms)?;
                }
            }
            _ => {}
        }

        cursor = box_end;
    }

    Ok(())
}

/// Returns the child-box slice for both ISO BMFF FullBox `meta` (4-byte version/flags header)
/// and Android `MediaMuxer`'s headerless QuickTime `meta` box (starts directly with a child atom
/// such as `hdlr`, `keys`, or `ilst`).
fn meta_children_slice(payload: &[u8]) -> Option<&[u8]> {
    const KNOWN_META_CHILDREN: &[[u8; 4]] = &[
        *b"hdlr", *b"keys", *b"ilst", *b"free", *b"skip", *b"udta", *b"dinf", *b"pitm",
        *b"iinf", *b"idat", *b"iloc", *b"iprp", *b"iref", *b"grpl",
    ];
    if let (Some(sz), Some(fourcc)) = (read_u32_be(payload, 0), payload.get(4..8)) {
        let size_valid = sz == 0 || (sz as usize >= 8 && sz as usize <= payload.len());
        let is_known_child = KNOWN_META_CHILDREN.iter().any(|k| k.as_slice() == fourcc);
        if size_valid && is_known_child {
            return Some(payload);
        }
    }
    if payload.len() >= 12 {
        payload.get(4..)
    } else {
        None
    }
}

fn parse_mvhd_duration_ms(payload: &[u8]) -> StickerResult<u64> {
    let version = *payload
        .first()
        .ok_or_else(|| StickerError::Validation("Truncated mvhd version".into()))?;

    let (timescale, raw_duration): (u32, u64) = match version {
        0 => {
            let ts = read_u32_be(payload, 12)
                .ok_or_else(|| StickerError::Validation("Truncated mvhd v0 timescale".into()))?;
            let dur = read_u32_be(payload, 16)
                .ok_or_else(|| StickerError::Validation("Truncated mvhd v0 duration".into()))?;
            (ts, u64::from(dur))
        }
        1 => {
            let ts = read_u32_be(payload, 20)
                .ok_or_else(|| StickerError::Validation("Truncated mvhd v1 timescale".into()))?;
            let dur = read_u64_be(payload, 24)
                .ok_or_else(|| StickerError::Validation("Truncated mvhd v1 duration".into()))?;
            (ts, dur)
        }
        other => {
            return Err(StickerError::Validation(format!(
                "Unsupported mvhd version {other}"
            )));
        }
    };

    if timescale == 0 {
        return Err(StickerError::Validation(
            "Invalid mvhd timescale (zero)".into(),
        ));
    }

    let numer = u128::from(raw_duration)
        .checked_mul(1000)
        .ok_or_else(|| StickerError::Validation("mvhd duration calculation overflow".into()))?;
    let ms = numer.div_ceil(u128::from(timescale));
    u64::try_from(ms)
        .map_err(|_| StickerError::DurationExceeded {
            max_ms: u64::MAX,
            actual_ms: u64::MAX,
        })
}

fn validate_opus_bytes(bytes: &[u8], max_duration_ms: u64) -> StickerResult<u64> {
    let mut cursor = 0usize;
    let mut page_index = 0usize;
    let mut saw_opus_head = false;
    let mut pre_skip: u64 = 0;
    let mut expected_serial: Option<u32> = None;
    let mut last_seq: Option<u32> = None;
    let mut last_granule: Option<u64> = None;
    let mut final_granule: Option<u64> = None;

    while cursor < bytes.len() {
        let header = bytes
            .get(cursor..cursor.checked_add(27).ok_or_else(|| {
                StickerError::Validation("Ogg page header overflow".into())
            })?)
            .ok_or_else(|| StickerError::Validation("Truncated Ogg page header".into()))?;

        if header.get(0..4) != Some(b"OggS".as_slice()) {
            return Err(StickerError::Validation(
                "Invalid .opus file: missing OggS page magic".into(),
            ));
        }
        if header.get(4) != Some(&0) {
            return Err(StickerError::Validation(
                "Invalid .opus file: unsupported Ogg stream version".into(),
            ));
        }

        let granule = read_u64_le(header, 6)
            .ok_or_else(|| StickerError::Validation("Truncated Ogg granule position".into()))?;
        let serial = read_u32_le(header, 14)
            .ok_or_else(|| StickerError::Validation("Truncated Ogg bitstream serial".into()))?;
        let page_seq = read_u32_le(header, 18)
            .ok_or_else(|| StickerError::Validation("Truncated Ogg page sequence".into()))?;
        let seg_count = *header
            .get(26)
            .ok_or_else(|| StickerError::Validation("Missing Ogg segment count".into()))?
            as usize;

        let seg_table_start = cursor.saturating_add(27);
        let seg_table_end = seg_table_start
            .checked_add(seg_count)
            .ok_or_else(|| StickerError::Validation("Ogg segment table overflow".into()))?;
        let seg_table = bytes
            .get(seg_table_start..seg_table_end)
            .ok_or_else(|| StickerError::Validation("Truncated Ogg segment table".into()))?;

        let mut body_len = 0usize;
        for &seg in seg_table {
            body_len = body_len
                .checked_add(usize::from(seg))
                .ok_or_else(|| StickerError::Validation("Ogg page body length overflow".into()))?;
        }

        let body_end = seg_table_end
            .checked_add(body_len)
            .ok_or_else(|| StickerError::Validation("Ogg page end overflow".into()))?;
        let body = bytes
            .get(seg_table_end..body_end)
            .ok_or_else(|| StickerError::Validation("Truncated Ogg page body".into()))?;

        if let Some(expected) = expected_serial {
            if serial != expected {
                return Err(StickerError::Validation(
                    "Invalid .opus file: multiple logical bitstreams are not supported".into(),
                ));
            }
        } else {
            expected_serial = Some(serial);
        }

        if let Some(prev_seq) = last_seq {
            let expected_seq = prev_seq.checked_add(1).ok_or_else(|| {
                StickerError::Validation("Ogg page sequence overflow".into())
            })?;
            if page_seq != expected_seq {
                return Err(StickerError::Validation(format!(
                    "Invalid .opus file: non-contiguous Ogg page sequence ({prev_seq} -> {page_seq})"
                )));
            }
        }
        last_seq = Some(page_seq);

        if page_index == 0 {
            if body.len() < 19 || body.get(0..8) != Some(b"OpusHead".as_slice()) {
                return Err(StickerError::Validation(
                    "Invalid .opus file: first Ogg page must start with OpusHead".into(),
                ));
            }
            pre_skip = u64::from(
                read_u16_le(body, 10)
                    .ok_or_else(|| StickerError::Validation("Missing OpusHead pre-skip".into()))?,
            );
            saw_opus_head = true;
        } else if granule != u64::MAX {
            // Negative granule values (other than -1 == u64::MAX continuation marker) are invalid.
            if (granule as i64) < 0 {
                return Err(StickerError::Validation(
                    "Invalid .opus file: negative Ogg granule position".into(),
                ));
            }
            if let Some(prev) = last_granule {
                if granule < prev {
                    return Err(StickerError::Validation(format!(
                        "Invalid .opus file: non-monotonic granule position ({prev} -> {granule})"
                    )));
                }
            }
            last_granule = Some(granule);
            final_granule = Some(granule);
        }

        cursor = body_end;
        page_index = page_index.saturating_add(1);
    }

    if !saw_opus_head {
        return Err(StickerError::Validation(
            "Invalid .opus file: missing OpusHead header".into(),
        ));
    }

    let end_gp = final_granule.ok_or_else(|| {
        StickerError::Validation("Invalid .opus file: no audio packet granule positions found".into())
    })?;
    if end_gp <= pre_skip {
        return Err(StickerError::Validation(
            "Invalid .opus file: duration is zero after pre-skip".into(),
        ));
    }

    let samples = end_gp - pre_skip;
    let numer = u128::from(samples)
        .checked_mul(1000)
        .ok_or_else(|| StickerError::Validation("Opus duration calculation overflow".into()))?;
    let duration_ms = u64::try_from(numer.div_ceil(OPUS_SAMPLE_RATE)).map_err(|_| {
        StickerError::DurationExceeded {
            max_ms: max_duration_ms,
            actual_ms: u64::MAX,
        }
    })?;

    if duration_ms == 0 {
        return Err(StickerError::Validation(
            "Invalid .opus file: zero duration".into(),
        ));
    }
    if duration_ms > max_duration_ms {
        return Err(StickerError::DurationExceeded {
            max_ms: max_duration_ms,
            actual_ms: duration_ms,
        });
    }

    Ok(duration_ms)
}

pub fn validate_trim_range(start_ms: i64, end_ms: i64, video_duration_ms: i64) -> StickerResult<()> {
    if video_duration_ms <= 0 {
        return Err(StickerError::InvalidArgument(
            "video_duration_ms must be greater than zero".into(),
        ));
    }
    if start_ms < 0 {
        return Err(StickerError::InvalidArgument(format!(
            "start_ms must be >= 0, got {start_ms}"
        )));
    }
    if end_ms <= start_ms {
        return Err(StickerError::InvalidArgument(format!(
            "end_ms ({end_ms}) must be greater than start_ms ({start_ms})"
        )));
    }
    if end_ms > video_duration_ms {
        return Err(StickerError::InvalidArgument(format!(
            "end_ms ({end_ms}) exceeds video duration ({video_duration_ms}ms)"
        )));
    }

    let duration_ms = end_ms
        .checked_sub(start_ms)
        .ok_or_else(|| StickerError::InvalidArgument("Trim duration overflow".into()))?;
    if duration_ms < MIN_TRIM_DURATION_MS {
        return Err(StickerError::Validation(format!(
            "Trim duration {duration_ms}ms is below minimum {MIN_TRIM_DURATION_MS}ms"
        )));
    }
    if duration_ms > MAX_TRIM_DURATION_MS {
        return Err(StickerError::DurationExceeded {
            max_ms: MAX_TRIM_DURATION_MS as u64,
            actual_ms: duration_ms as u64,
        });
    }

    Ok(())
}

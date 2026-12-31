use std::fs;
use std::path::{Path, PathBuf};

use image::imageops::FilterType;
use image::RgbaImage;

use crate::atomic::write_atomic;
use crate::crop::{
    composite_rgba_in_place, crop_and_resize_square, crop_and_resize_square_with_filter,
    decode_with_exif_orientation, decode_with_known_orientation, load_overlay_png,
    read_exif_orientation, CropRect,
};
use crate::error::{OutputMetrics, StickerError, StickerResult};
use crate::validators::{
    validate_animated_sticker, validate_static_sticker, validate_tray_icon, MAX_ANIM_DURATION_MS,
    MIN_ANIM_FRAME_DURATION_MS, STATIC_SIZE_PX, TRAY_SIZE_PX,
};
use crate::webp_encode::{
    clamp_frame_durations_to_max, encode_animated_webp_adaptive, encode_static_webp_adaptive,
    wrap_static_webp_as_animated,
};

/// Safe decimal ceilings strictly below WhatsApp binary KiB limits.
pub const STATIC_SAFE_TARGET_BYTES: usize = 100_000;
pub const ANIMATED_SAFE_TARGET_BYTES: usize = 500_000;
pub const TRAY_SAFE_TARGET_BYTES: usize = 50_000;
const STATIC_INPUT_MAX_BYTES: usize = 100 * 1024;
const STATIC_TO_ANIM_FRAME_DURATION_MS: u32 = 500;
const STATIC_TO_ANIM_FRAME_COUNT: u32 = 2;
const MAX_AUTO_CLAMP_DRIFT_MS: u64 = 500;

pub fn process_static_sticker(
    input_path: &Path,
    output_path: &Path,
    crop: CropRect,
    overlay_png_path: Option<&Path>,
    max_bytes: usize,
) -> StickerResult<OutputMetrics> {
    if max_bytes == 0 {
        return Err(StickerError::InvalidArgument(
            "max_bytes must be greater than zero".into(),
        ));
    }

    let img = decode_with_exif_orientation(input_path)?;
    let mut canvas = crop_and_resize_square(&img, Some(crop), STATIC_SIZE_PX)?;

    if let Some(overlay_path) = overlay_png_path {
        let overlay = load_overlay_png(overlay_path, STATIC_SIZE_PX)?;
        composite_rgba_in_place(&mut canvas, &overlay)?;
    }

    let encode_target = max_bytes.min(STATIC_SAFE_TARGET_BYTES);
    let encoded = encode_static_webp_adaptive(&canvas, encode_target)?;
    write_atomic(output_path, &encoded)?;

    // Mandatory post-write self-verification against final file on disk.
    validate_static_sticker(output_path, max_bytes)
}

pub fn process_animated_sticker_from_frames(
    frame_dir: &Path,
    frame_durations_ms: &[u32],
    crop: CropRect,
    overlay_png_path: Option<&Path>,
    max_bytes: usize,
    output_path: &Path,
) -> StickerResult<OutputMetrics> {
    if max_bytes == 0 {
        return Err(StickerError::InvalidArgument(
            "max_bytes must be greater than zero".into(),
        ));
    }
    if !frame_dir.is_dir() {
        return Err(StickerError::Io(format!(
            "Frame directory does not exist: {}",
            frame_dir.display()
        )));
    }

    let mut frame_paths = collect_sorted_frame_files(frame_dir)?;
    if frame_paths.is_empty() {
        return Err(StickerError::InvalidArgument(format!(
            "No frame image files found in {}",
            frame_dir.display()
        )));
    }
    if frame_paths.len() != frame_durations_ms.len() {
        return Err(StickerError::InvalidArgument(format!(
            "Frame file count ({}) does not match frameDurationsMs length ({})",
            frame_paths.len(),
            frame_durations_ms.len()
        )));
    }

    // Clamp individual frame durations safely to >= 8ms. Reject clearly oversized requests,
    // while defensively balancing tiny rounding drift (<= 500 ms) so total <= 10,000 ms.
    let mut normalized_durations = Vec::with_capacity(frame_durations_ms.len());
    let mut total_duration_ms = 0u64;
    for &dur in frame_durations_ms {
        let clamped = dur.max(MIN_ANIM_FRAME_DURATION_MS);
        total_duration_ms = total_duration_ms
            .checked_add(u64::from(clamped))
            .ok_or(StickerError::DurationExceeded {
                max_ms: MAX_ANIM_DURATION_MS,
                actual_ms: u64::MAX,
            })?;
        normalized_durations.push(clamped);
    }
    if total_duration_ms > MAX_ANIM_DURATION_MS.saturating_add(MAX_AUTO_CLAMP_DRIFT_MS) {
        return Err(StickerError::DurationExceeded {
            max_ms: MAX_ANIM_DURATION_MS,
            actual_ms: total_duration_ms,
        });
    }
    if total_duration_ms > MAX_ANIM_DURATION_MS {
        clamp_frame_durations_to_max(
            &mut normalized_durations,
            MAX_ANIM_DURATION_MS as u32,
            MIN_ANIM_FRAME_DURATION_MS,
        );
        if frame_paths.len() > normalized_durations.len() {
            frame_paths.truncate(normalized_durations.len());
        }
        let balanced_total: u64 = normalized_durations.iter().map(|&d| u64::from(d)).sum();
        if balanced_total > MAX_ANIM_DURATION_MS {
            return Err(StickerError::DurationExceeded {
                max_ms: MAX_ANIM_DURATION_MS,
                actual_ms: balanced_total,
            });
        }
    }

    // Validate crop once before spawning worker threads.
    let validated_crop = crop.validated()?;

    // Load and validate overlay once before processing frames (never silently skip!).
    let overlay: Option<RgbaImage> = match overlay_png_path {
        Some(path) => Some(load_overlay_png(path, STATIC_SIZE_PX)?),
        None => None,
    };

    // Parse EXIF orientation once for the frame sequence instead of re-opening every frame.
    let shared_orientation = frame_paths
        .first()
        .and_then(|p| read_exif_orientation(p))
        .unwrap_or(1);

    let processed_frames = preprocess_frames_parallel(
        &frame_paths,
        shared_orientation,
        validated_crop,
        overlay.as_ref(),
    )?;

    let encode_target = max_bytes.min(ANIMATED_SAFE_TARGET_BYTES);
    let encoded =
        encode_animated_webp_adaptive(&processed_frames, &normalized_durations, encode_target)?;
    write_atomic(output_path, &encoded)?;

    // Mandatory post-write self-verification against final file on disk.
    validate_animated_sticker(output_path, max_bytes)
}

fn preprocess_frames_parallel(
    frame_paths: &[PathBuf],
    orientation: u32,
    crop: CropRect,
    overlay: Option<&RgbaImage>,
) -> StickerResult<Vec<RgbaImage>> {
    let process_one = |frame_path: &Path| -> StickerResult<RgbaImage> {
        let img = decode_with_known_orientation(frame_path, orientation)?;
        let mut canvas =
            crop_and_resize_square_with_filter(&img, Some(crop), STATIC_SIZE_PX, FilterType::Triangle)?;
        if let Some(ov) = overlay {
            composite_rgba_in_place(&mut canvas, ov)?;
        }
        Ok(canvas)
    };

    let worker_count = if frame_paths.len() < 4 {
        1
    } else {
        std::thread::available_parallelism()
            .map(|n| n.get())
            .unwrap_or(2)
            .clamp(1, 6)
            .min(frame_paths.len())
    };

    if worker_count <= 1 {
        return frame_paths.iter().map(|p| process_one(p)).collect();
    }

    let chunk_size = frame_paths.len().div_ceil(worker_count);
    let chunk_results: Vec<StickerResult<Vec<RgbaImage>>> = std::thread::scope(|scope| {
        let handles: Vec<_> = frame_paths
            .chunks(chunk_size)
            .map(|chunk| {
                scope.spawn(move || -> StickerResult<Vec<RgbaImage>> {
                    let mut out = Vec::with_capacity(chunk.len());
                    for path in chunk {
                        out.push(process_one(path)?);
                    }
                    Ok(out)
                })
            })
            .collect();

        let mut results = Vec::with_capacity(handles.len());
        for handle in handles {
            match handle.join() {
                Ok(res) => results.push(res),
                Err(_) => results.push(Err(StickerError::PanicCaught(
                    "Worker thread panicked during frame preprocessing".into(),
                ))),
            }
        }
        results
    });

    let mut frames = Vec::with_capacity(frame_paths.len());
    for chunk_res in chunk_results {
        frames.extend(chunk_res?);
    }
    Ok(frames)
}

/// Losslessly adapts a validated static 512x512 WebP sticker (`<= 100 KiB`) into a valid
/// WhatsApp animated WebP (2 frames x 500 ms = 1000 ms) for mixed-pack export.
pub fn convert_static_to_animated_sticker(
    input_path: &Path,
    output_path: &Path,
    max_bytes: usize,
) -> StickerResult<OutputMetrics> {
    if max_bytes == 0 {
        return Err(StickerError::InvalidArgument(
            "max_bytes must be greater than zero".into(),
        ));
    }

    validate_static_sticker(input_path, STATIC_INPUT_MAX_BYTES)?;
    let bytes = fs::read(input_path).map_err(|e| StickerError::from_io("read static sticker", e))?;
    let encoded = wrap_static_webp_as_animated(
        &bytes,
        STATIC_TO_ANIM_FRAME_DURATION_MS,
        STATIC_TO_ANIM_FRAME_COUNT,
    )?;

    let encode_target = max_bytes.min(ANIMATED_SAFE_TARGET_BYTES);
    if encoded.len() > encode_target {
        return Err(StickerError::SizeLimitExceeded {
            max_bytes: encode_target as u64,
            actual_bytes: encoded.len() as u64,
        });
    }

    write_atomic(output_path, &encoded)?;

    // Mandatory post-write self-verification against final file on disk.
    validate_animated_sticker(output_path, max_bytes)
}

pub fn process_tray_icon(
    input_path: &Path,
    output_path: &Path,
    crop: Option<CropRect>,
    max_bytes: usize,
) -> StickerResult<OutputMetrics> {
    if max_bytes == 0 {
        return Err(StickerError::InvalidArgument(
            "max_bytes must be greater than zero".into(),
        ));
    }

    let img = decode_with_exif_orientation(input_path)?;
    let canvas = crop_and_resize_square(&img, crop, TRAY_SIZE_PX)?;

    let encode_target = max_bytes.min(TRAY_SAFE_TARGET_BYTES);
    let encoded = encode_static_webp_adaptive(&canvas, encode_target)?;
    write_atomic(output_path, &encoded)?;

    // Mandatory post-write self-verification against final file on disk.
    validate_tray_icon(output_path, max_bytes)
}

fn collect_sorted_frame_files(dir: &Path) -> StickerResult<Vec<PathBuf>> {
    let entries = fs::read_dir(dir).map_err(|e| StickerError::from_io("read frame dir", e))?;
    let mut files = Vec::new();
    for entry in entries {
        let entry = entry.map_err(|e| StickerError::from_io("iterate frame dir", e))?;
        let path = entry.path();
        if !path.is_file() {
            continue;
        }
        let ext = path
            .extension()
            .and_then(|e| e.to_str())
            .map(|s| s.to_ascii_lowercase());
        if matches!(ext.as_deref(), Some("png" | "jpg" | "jpeg" | "webp")) {
            files.push(path);
        }
    }
    files.sort_by(|a, b| a.file_name().cmp(&b.file_name()));
    Ok(files)
}

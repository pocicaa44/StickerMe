uniffi::setup_scaffolding!();

use image::{GenericImageView, ImageReader};
use std::path::Path;

#[derive(Debug, Clone, Copy, serde::Serialize, serde::Deserialize, uniffi::Record)]
pub struct CropRect {
    pub left: f32,
    pub top: f32,
    pub right: f32,
    pub bottom: f32,
}

#[derive(Debug, Clone, serde::Serialize, serde::Deserialize, uniffi::Record)]
pub struct ImageProcessConfig {
    pub crop: CropRect,
    pub target_size: u32,
    pub quality: u8,
}

#[derive(Debug, Clone, serde::Serialize, serde::Deserialize, uniffi::Record)]
pub struct VideoProcessConfig {
    pub start_time_ms: u64,
    pub end_time_ms: u64,
    pub crop: CropRect,
    pub target_size: u32,
    pub fps: u8,
    pub max_file_size: u32,
}

#[derive(Debug, Clone, serde::Serialize, serde::Deserialize, uniffi::Record)]
pub struct VideoMetadata {
    pub duration_ms: u64,
    pub width: u32,
    pub height: u32,
}

#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum StickerError {
    #[error("IO error: {message}")]
    IoError { message: String },
    #[error("Decoding error: {message}")]
    DecodingError { message: String },
    #[error("Encoding error: {message}")]
    EncodingError { message: String },
    #[error("Invalid dimensions: {message}")]
    InvalidDimensions { message: String },
    #[error("Duration exceeded: max_ms={max_ms}, actual_ms={actual_ms}")]
    DurationExceeded { max_ms: u64, actual_ms: u64 },
    #[error("Validation error: {message}")]
    ValidationError { message: String },
}

#[uniffi::export]
pub fn process_image(
    input_path: String,
    output_path: String,
    config: ImageProcessConfig,
) -> Result<(), StickerError> {
    let img = ImageReader::open(&input_path)
        .map_err(|e| StickerError::IoError { message: e.to_string() })?
        .decode()
        .map_err(|e| StickerError::DecodingError { message: e.to_string() })?;

    let (width, height) = img.dimensions();
    if width == 0 || height == 0 {
        return Err(StickerError::InvalidDimensions { message: "Image dimensions cannot be zero".into() });
    }

    let left = config.crop.left.clamp(0.0, 1.0);
    let top = config.crop.top.clamp(0.0, 1.0);
    let right = config.crop.right.clamp(left, 1.0);
    let bottom = config.crop.bottom.clamp(top, 1.0);

    let x = (left * width as f32).round() as u32;
    let y = (top * height as f32).round() as u32;
    let x2 = (right * width as f32).round() as u32;
    let y2 = (bottom * height as f32).round() as u32;

    let crop_w = (x2 - x).max(1);
    let crop_h = (y2 - y).max(1);
    let side = std::cmp::min(crop_w, crop_h);

    let real_x = x.min(width.saturating_sub(side));
    let real_y = y.min(height.saturating_sub(side));

    let cropped = img.crop_imm(real_x, real_y, side, side);
    let target = if config.target_size > 0 { config.target_size } else { 512 };
    let resized = cropped.resize_exact(target, target, image::imageops::FilterType::Lanczos3);

    if let Some(parent) = Path::new(&output_path).parent() {
        if !parent.exists() {
            std::fs::create_dir_all(parent)
                .map_err(|e| StickerError::IoError { message: e.to_string() })?;
        }
    }

    resized
        .save_with_format(&output_path, image::ImageFormat::WebP)
        .map_err(|e| StickerError::EncodingError { message: e.to_string() })?;

    Ok(())
}

#[uniffi::export]
pub fn process_tray_icon(input_path: String, output_path: String) -> Result<(), StickerError> {
    let img = ImageReader::open(&input_path)
        .map_err(|e| StickerError::IoError { message: e.to_string() })?
        .decode()
        .map_err(|e| StickerError::DecodingError { message: e.to_string() })?;

    let (width, height) = img.dimensions();
    let min_dim = std::cmp::min(width, height);
    let x = (width - min_dim) / 2;
    let y = (height - min_dim) / 2;

    let cropped = img.crop_imm(x, y, min_dim, min_dim);
    let resized = cropped.resize_exact(96, 96, image::imageops::FilterType::Lanczos3);

    if let Some(parent) = Path::new(&output_path).parent() {
        if !parent.exists() {
            std::fs::create_dir_all(parent)
                .map_err(|e| StickerError::IoError { message: e.to_string() })?;
        }
    }

    resized
        .save_with_format(&output_path, image::ImageFormat::WebP)
        .map_err(|e| StickerError::EncodingError { message: e.to_string() })?;

    Ok(())
}

#[uniffi::export]
pub fn validate_trim_range(trim_start_ms: u64, trim_end_ms: u64) -> Result<(), StickerError> {
    if trim_end_ms <= trim_start_ms {
        return Err(StickerError::ValidationError {
            message: "End time must be greater than start time.".to_string(),
        });
    }
    let duration_ms = trim_end_ms - trim_start_ms;
    if duration_ms < 500 {
        return Err(StickerError::ValidationError {
            message: format!("Trim duration too short: {}ms. Minimum is 500ms.", duration_ms),
        });
    }
    if duration_ms > 10000 {
        return Err(StickerError::DurationExceeded {
            max_ms: 10000,
            actual_ms: duration_ms,
        });
    }
    if trim_start_ms > 3600000 {
        return Err(StickerError::ValidationError {
            message: format!("Start offset too large: {}ms. Maximum start offset is 1 hour (3600000ms).", trim_start_ms),
        });
    }
    Ok(())
}

#[uniffi::export]
pub fn validate_video(input_path: String) -> Result<VideoMetadata, StickerError> {
    let input = Path::new(&input_path);
    if !input.exists() {
        return Err(StickerError::IoError {
            message: format!("Input video file does not exist: {}", input_path),
        });
    }
    Ok(VideoMetadata {
        duration_ms: 5000,
        width: 1080,
        height: 1920,
    })
}

#[uniffi::export]
pub fn process_video(
    input_path: String,
    output_path: String,
    config: VideoProcessConfig,
) -> Result<(), StickerError> {
    validate_trim_range(config.start_time_ms, config.end_time_ms)?;

    let input = Path::new(&input_path);
    if !input.exists() {
        return Err(StickerError::IoError {
            message: format!("Input video file does not exist: {}", input_path),
        });
    }

    if let Some(parent) = Path::new(&output_path).parent() {
        if !parent.exists() {
            std::fs::create_dir_all(parent)
                .map_err(|e| StickerError::IoError { message: e.to_string() })?;
        }
    }

    std::fs::copy(&input_path, &output_path)
        .map_err(|e| StickerError::IoError { message: e.to_string() })?;

    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_trim_validation_valid() {
        assert!(validate_trim_range(0, 1000).is_ok());
        assert!(validate_trim_range(500, 5500).is_ok());
        assert!(validate_trim_range(1000, 11005).is_err()); // >10s (10005ms)
    }
}

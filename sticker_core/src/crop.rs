use std::fs::File;
use std::io::BufReader;
use std::path::Path;

use exif::{In, Reader, Tag};
use image::imageops::FilterType;
use image::{DynamicImage, GenericImageView, ImageReader, RgbaImage};

use crate::error::{StickerError, StickerResult};

#[derive(Debug, Clone, Copy, PartialEq)]
pub struct CropRect {
    pub left: f32,
    pub top: f32,
    pub right: f32,
    pub bottom: f32,
}

impl CropRect {
    pub fn full() -> Self {
        Self {
            left: 0.0,
            top: 0.0,
            right: 1.0,
            bottom: 1.0,
        }
    }

    /// Validates that coordinates are finite and define a non-empty normalized region.
    pub fn validated(self) -> StickerResult<Self> {
        if !self.left.is_finite()
            || !self.top.is_finite()
            || !self.right.is_finite()
            || !self.bottom.is_finite()
        {
            return Err(StickerError::InvalidArgument(
                "Crop coordinates must be finite numbers".into(),
            ));
        }

        let left = self.left.clamp(0.0, 1.0);
        let top = self.top.clamp(0.0, 1.0);
        let right = self.right.clamp(0.0, 1.0);
        let bottom = self.bottom.clamp(0.0, 1.0);

        if right <= left || bottom <= top {
            return Err(StickerError::InvalidArgument(format!(
                "Crop rect must have positive area, got ({left}, {top}, {right}, {bottom})"
            )));
        }

        Ok(Self {
            left,
            top,
            right,
            bottom,
        })
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct PixelCrop {
    pub x: u32,
    pub y: u32,
    pub side: u32,
}

/// Computes a safe square pixel crop within `(width, height)` for a normalized crop rect.
pub fn compute_square_crop(width: u32, height: u32, crop: CropRect) -> StickerResult<PixelCrop> {
    if width == 0 || height == 0 {
        return Err(StickerError::InvalidDimensions(
            "Image dimensions must be greater than zero".into(),
        ));
    }

    let c = crop.validated()?;
    let w_f = width as f32;
    let h_f = height as f32;

    let x = (c.left * w_f).round().clamp(0.0, w_f) as u32;
    let y = (c.top * h_f).round().clamp(0.0, h_f) as u32;
    let x2 = (c.right * w_f).round().clamp(0.0, w_f) as u32;
    let y2 = (c.bottom * h_f).round().clamp(0.0, h_f) as u32;

    let crop_w = x2.saturating_sub(x).max(1).min(width);
    let crop_h = y2.saturating_sub(y).max(1).min(height);
    let side = crop_w.min(crop_h).max(1);

    let real_x = x.min(width.saturating_sub(side));
    let real_y = y.min(height.saturating_sub(side));

    Ok(PixelCrop {
        x: real_x,
        y: real_y,
        side,
    })
}

/// Computes a centered square cover crop within `(width, height)`.
pub fn compute_centered_square_crop(width: u32, height: u32) -> StickerResult<PixelCrop> {
    if width == 0 || height == 0 {
        return Err(StickerError::InvalidDimensions(
            "Image dimensions must be greater than zero".into(),
        ));
    }
    let side = width.min(height).max(1);
    Ok(PixelCrop {
        x: (width - side) / 2,
        y: (height - side) / 2,
        side,
    })
}

/// Opens an image, guesses format from bytes, decodes it, and applies EXIF orientation tags 1..=8.
pub fn decode_with_exif_orientation(path: &Path) -> StickerResult<DynamicImage> {
    if !path.exists() {
        return Err(StickerError::Io(format!(
            "Input image not found: {}",
            path.display()
        )));
    }

    let orientation = read_exif_orientation(path).unwrap_or(1);
    decode_with_known_orientation(path, orientation)
}

/// Opens an image, guesses format from bytes, decodes it, and applies a pre-parsed EXIF
/// orientation tag (1..=8), avoiding repeated container reads on extracted frame sequences.
pub fn decode_with_known_orientation(path: &Path, orientation: u32) -> StickerResult<DynamicImage> {
    if !path.exists() {
        return Err(StickerError::Io(format!(
            "Input image not found: {}",
            path.display()
        )));
    }

    let reader = ImageReader::open(path)
        .map_err(|e| StickerError::from_io("open image", e))?
        .with_guessed_format()
        .map_err(|e| StickerError::from_io("detect image format", e))?;
    let img = reader
        .decode()
        .map_err(|e| StickerError::Decode(format!("decode {}: {e}", path.display())))?;

    let (w, h) = img.dimensions();
    if w == 0 || h == 0 {
        return Err(StickerError::InvalidDimensions(
            "Decoded image has zero width or height".into(),
        ));
    }

    Ok(apply_exif_orientation(img, orientation))
}

pub fn read_exif_orientation(path: &Path) -> Option<u32> {
    let file = File::open(path).ok()?;
    let mut bufreader = BufReader::new(file);
    let exif = Reader::new().read_from_container(&mut bufreader).ok()?;
    let field = exif.get_field(Tag::Orientation, In::PRIMARY)?;
    let val = field.value.get_uint(0)?;
    if (1..=8).contains(&val) {
        Some(val)
    } else {
        None
    }
}

pub fn apply_exif_orientation(img: DynamicImage, orientation: u32) -> DynamicImage {
    match orientation {
        2 => img.fliph(),
        3 => img.rotate180(),
        4 => img.flipv(),
        5 => img.rotate90().fliph(),
        6 => img.rotate90(),
        7 => img.rotate270().fliph(),
        8 => img.rotate270(),
        _ => img,
    }
}

/// Crops `img` to the square rect and resizes to `target_size x target_size` with Lanczos3.
pub fn crop_and_resize_square(
    img: &DynamicImage,
    crop: Option<CropRect>,
    target_size: u32,
) -> StickerResult<RgbaImage> {
    crop_and_resize_square_with_filter(img, crop, target_size, FilterType::Lanczos3)
}

/// Crops `img` to the square rect and resizes to `target_size x target_size` with the chosen filter.
pub fn crop_and_resize_square_with_filter(
    img: &DynamicImage,
    crop: Option<CropRect>,
    target_size: u32,
    filter: FilterType,
) -> StickerResult<RgbaImage> {
    if target_size == 0 {
        return Err(StickerError::InvalidDimensions(
            "Target size must be greater than zero".into(),
        ));
    }

    let (w, h) = img.dimensions();
    let px = match crop {
        Some(c) => compute_square_crop(w, h, c)?,
        None => compute_centered_square_crop(w, h)?,
    };
    let cropped = img.crop_imm(px.x, px.y, px.side, px.side);
    Ok(cropped
        .resize_exact(target_size, target_size, filter)
        .to_rgba8())
}

/// Loads and validates an optional overlay PNG; returns an error if path is missing, corrupt,
/// or does not match `expected_size x expected_size`.
pub fn load_overlay_png(path: &Path, expected_size: u32) -> StickerResult<RgbaImage> {
    if !path.exists() {
        return Err(StickerError::Io(format!(
            "Overlay PNG not found: {}",
            path.display()
        )));
    }

    let reader = ImageReader::open(path)
        .map_err(|e| StickerError::from_io("open overlay PNG", e))?
        .with_guessed_format()
        .map_err(|e| StickerError::from_io("detect overlay format", e))?;
    let overlay = reader
        .decode()
        .map_err(|e| StickerError::Decode(format!("decode overlay {}: {e}", path.display())))?
        .to_rgba8();

    if overlay.width() != expected_size || overlay.height() != expected_size {
        return Err(StickerError::InvalidDimensions(format!(
            "Overlay PNG must be {expected_size}x{expected_size}, got {}x{}",
            overlay.width(),
            overlay.height()
        )));
    }

    Ok(overlay)
}

/// Alpha-composites straight-alpha `overlay` onto `base` in place (Porter-Duff source-over).
pub fn composite_rgba_in_place(base: &mut RgbaImage, overlay: &RgbaImage) -> StickerResult<()> {
    if base.width() != overlay.width() || base.height() != overlay.height() {
        return Err(StickerError::InvalidDimensions(format!(
            "Overlay dimensions {}x{} do not match base {}x{}",
            overlay.width(),
            overlay.height(),
            base.width(),
            base.height()
        )));
    }

    for (dst, src) in base
        .as_mut()
        .as_chunks_mut::<4>()
        .0
        .iter_mut()
        .zip(overlay.as_raw().as_chunks::<4>().0.iter())
    {
        let [dr, dg, db, da] = dst;
        let &[sr, sg, sb, sa] = src;
        if sa == 0 {
            continue;
        }
        if sa == 255 {
            *dr = sr;
            *dg = sg;
            *db = sb;
            *da = 255;
            continue;
        }

        let sa_u = u32::from(sa);
        let inv_sa = 255 - sa_u;
        let da_u = u32::from(*da);

        if da_u == 255 {
            *dr = ((u32::from(sr) * sa_u + u32::from(*dr) * inv_sa + 127) / 255) as u8;
            *dg = ((u32::from(sg) * sa_u + u32::from(*dg) * inv_sa + 127) / 255) as u8;
            *db = ((u32::from(sb) * sa_u + u32::from(*db) * inv_sa + 127) / 255) as u8;
            *da = 255;
            continue;
        }

        let s_w = sa_u * 255;
        let d_w = da_u * inv_sa;
        let out_a_255 = s_w + d_w;

        if out_a_255 == 0 {
            *dr = 0;
            *dg = 0;
            *db = 0;
            *da = 0;
        } else {
            let half = out_a_255 / 2;
            *dr = ((u32::from(sr) * s_w + u32::from(*dr) * d_w + half) / out_a_255).min(255) as u8;
            *dg = ((u32::from(sg) * s_w + u32::from(*dg) * d_w + half) / out_a_255).min(255) as u8;
            *db = ((u32::from(sb) * s_w + u32::from(*db) * d_w + half) / out_a_255).min(255) as u8;
            *da = ((out_a_255 + 127) / 255).min(255) as u8;
        }
    }

    Ok(())
}

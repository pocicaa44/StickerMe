pub mod atomic;
pub mod crop;
pub mod error;
pub mod jni_bridge;
pub mod pipeline;
pub mod validators;
pub mod webp_encode;

pub use crop::{compute_centered_square_crop, compute_square_crop, CropRect, PixelCrop};
pub use error::{ErrorCode, OutputMetrics, StickerError, StickerResult};
pub use pipeline::{
    convert_static_to_animated_sticker, process_animated_sticker_from_frames,
    process_static_sticker, process_tray_icon, ANIMATED_SAFE_TARGET_BYTES,
    STATIC_SAFE_TARGET_BYTES, TRAY_SAFE_TARGET_BYTES,
};
pub use validators::{
    validate_animated_sticker, validate_sound_file, validate_static_sticker, validate_tray_icon,
    validate_trim_range,
};
pub use webp_encode::clamp_frame_durations_to_max;

#[cfg(test)]
mod tests {
    use super::*;
    use image::{ImageFormat, Rgba, RgbaImage};
    use std::fs;
    use std::path::{Path, PathBuf};
    use std::sync::atomic::{AtomicU64, Ordering};

    static TEST_COUNTER: AtomicU64 = AtomicU64::new(0);

    fn make_temp_dir(label: &str) -> PathBuf {
        let id = TEST_COUNTER.fetch_add(1, Ordering::Relaxed);
        let dir = std::env::temp_dir().join(format!(
            "sticker_core_test_{}_{}_{}",
            std::process::id(),
            label,
            id
        ));
        let _ = fs::remove_dir_all(&dir);
        fs::create_dir_all(&dir).unwrap();
        dir
    }

    fn make_gradient_image(w: u32, h: u32, phase: u32) -> RgbaImage {
        RgbaImage::from_fn(w, h, |x, y| {
            let r = ((x.wrapping_mul(3).wrapping_add(phase)) % 256) as u8;
            let g = ((y.wrapping_mul(5).wrapping_add(phase / 2)) % 256) as u8;
            let b = ((x.wrapping_add(y).wrapping_mul(2).wrapping_add(phase)) % 256) as u8;
            let a = if (x + y) % 19 == 0 { 180 } else { 255 };
            Rgba([r, g, b, a])
        })
    }

    fn make_noisy_image(w: u32, h: u32, seed: u32) -> RgbaImage {
        let mut s = seed;
        RgbaImage::from_fn(w, h, |x, y| {
            s = s.wrapping_mul(1664525).wrapping_add(1013904223) ^ x.wrapping_mul(31) ^ y;
            let r = (s & 0xFF) as u8;
            let g = ((s >> 8) & 0xFF) as u8;
            let b = ((s >> 16) & 0xFF) as u8;
            Rgba([r, g, b, 255])
        })
    }

    fn has_webp_chunk(path: &Path, fourcc: &[u8; 4]) -> bool {
        let bytes = fs::read(path).unwrap();
        let mut cursor = 12usize;
        while cursor + 8 <= bytes.len() {
            if &bytes[cursor..cursor + 4] == fourcc {
                return true;
            }
            let sz = u32::from_le_bytes(bytes[cursor + 4..cursor + 8].try_into().unwrap()) as usize;
            cursor += 8 + sz + (sz % 2);
        }
        false
    }

    fn mp4_box(fourcc: &[u8; 4], payload: &[u8]) -> Vec<u8> {
        let mut out = Vec::with_capacity(8 + payload.len());
        out.extend_from_slice(&((8 + payload.len()) as u32).to_be_bytes());
        out.extend_from_slice(fourcc);
        out.extend_from_slice(payload);
        out
    }

    fn build_m4a(duration_ms: u32, include_edts: bool) -> Vec<u8> {
        build_m4a_with_brand(b"M4A ", duration_ms, include_edts)
    }

    fn build_m4a_with_brand(major_brand: &[u8; 4], duration_ms: u32, include_edts: bool) -> Vec<u8> {
        let mut ftyp_payload = Vec::new();
        ftyp_payload.extend_from_slice(major_brand);
        ftyp_payload.extend_from_slice(&0u32.to_be_bytes());
        ftyp_payload.extend_from_slice(b"isommp42");
        let ftyp = mp4_box(b"ftyp", &ftyp_payload);

        let mut mvhd_payload = vec![0u8; 100]; // version 0
        mvhd_payload[12..16].copy_from_slice(&1000u32.to_be_bytes()); // timescale = 1000 Hz
        mvhd_payload[16..20].copy_from_slice(&duration_ms.to_be_bytes());
        let mvhd = mp4_box(b"mvhd", &mvhd_payload);

        let mut trak_inner = Vec::new();
        if include_edts {
            let elst = mp4_box(b"elst", &[0u8; 16]);
            let edts = mp4_box(b"edts", &elst);
            trak_inner.extend_from_slice(&edts);
        }
        let trak = mp4_box(b"trak", &trak_inner);

        let mut moov_inner = Vec::new();
        moov_inner.extend_from_slice(&mvhd);
        moov_inner.extend_from_slice(&trak);
        let moov = mp4_box(b"moov", &moov_inner);

        let mut out = Vec::new();
        out.extend_from_slice(&ftyp);
        out.extend_from_slice(&moov);
        out
    }

    fn build_ogg_page(seq: u32, granule: u64, serial: u32, body: &[u8]) -> Vec<u8> {
        let mut segs = Vec::new();
        let mut remaining = body.len();
        while remaining >= 255 {
            segs.push(255u8);
            remaining -= 255;
        }
        segs.push(remaining as u8);

        let mut page = Vec::with_capacity(27 + segs.len() + body.len());
        page.extend_from_slice(b"OggS");
        page.push(0); // version
        page.push(0); // header_type
        page.extend_from_slice(&granule.to_le_bytes());
        page.extend_from_slice(&serial.to_le_bytes());
        page.extend_from_slice(&seq.to_le_bytes());
        page.extend_from_slice(&0u32.to_le_bytes()); // CRC (not validated by parser)
        page.push(segs.len() as u8);
        page.extend_from_slice(&segs);
        page.extend_from_slice(body);
        page
    }

    fn build_opus(duration_ms: u64, corrupt_granule: bool, skip_seq: bool) -> Vec<u8> {
        let mut head = vec![0u8; 19];
        head[0..8].copy_from_slice(b"OpusHead");
        head[8] = 1; // version
        head[9] = 1; // channels
        let pre_skip: u16 = 312;
        head[10..12].copy_from_slice(&pre_skip.to_le_bytes());
        head[12..16].copy_from_slice(&48_000u32.to_le_bytes());

        let total_samples = pre_skip as u64 + (duration_ms * 48);
        let mut out = Vec::new();
        out.extend_from_slice(&build_ogg_page(0, 0, 42, &head));
        out.extend_from_slice(&build_ogg_page(1, pre_skip as u64 + 960, 42, b"OpusTags"));
        let seq2 = if skip_seq { 4 } else { 2 };
        let gp2 = if corrupt_granule { 100 } else { total_samples };
        out.extend_from_slice(&build_ogg_page(seq2, gp2, 42, &[0xF8, 0xFF, 0xFE, 0x01]));
        out
    }

    #[test]
    fn test_crop_math_portrait_landscape_square_and_edges() {
        // Square full
        let c = compute_square_crop(1000, 1000, CropRect::full()).unwrap();
        assert_eq!(c, PixelCrop { x: 0, y: 0, side: 1000 });

        // Portrait centered square
        let p = compute_centered_square_crop(600, 1200).unwrap();
        assert_eq!(p, PixelCrop { x: 0, y: 300, side: 600 });

        // Landscape centered square
        let l = compute_centered_square_crop(1200, 600).unwrap();
        assert_eq!(l, PixelCrop { x: 300, y: 0, side: 600 });

        // Edge clamp (slightly > 1.0)
        let e = compute_square_crop(
            800,
            600,
            CropRect {
                left: 0.75,
                top: 0.5,
                right: 1.2,
                bottom: 1.2,
            },
        )
        .unwrap();
        assert!(e.x + e.side <= 800 && e.y + e.side <= 600 && e.side >= 1);

        // Invalid NaN / empty area rejected
        assert!(compute_square_crop(512, 512, CropRect { left: f32::NAN, top: 0.0, right: 1.0, bottom: 1.0 }).is_err());
        assert!(compute_square_crop(512, 512, CropRect { left: 0.5, top: 0.0, right: 0.5, bottom: 1.0 }).is_err());
    }

    #[test]
    fn test_static_sticker_size_and_no_anim() {
        let dir = make_temp_dir("static");
        let in_path = dir.join("in.png");
        let out_path = dir.join("out.webp");
        make_gradient_image(900, 600, 10)
            .save_with_format(&in_path, ImageFormat::Png)
            .unwrap();

        let metrics = process_static_sticker(
            &in_path,
            &out_path,
            CropRect {
                left: 0.15,
                top: 0.0,
                right: 0.85,
                bottom: 1.0,
            },
            None,
            100 * 1024,
        )
        .unwrap();

        assert_eq!(metrics.width, 512);
        assert_eq!(metrics.height, 512);
        assert!(!metrics.is_animated);
        assert!(metrics.byte_size > 0 && metrics.byte_size <= 100_000);
        assert!(!has_webp_chunk(&out_path, b"ANIM"));
        assert!(!has_webp_chunk(&out_path, b"ANMF"));
        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn test_overlay_png_alpha_composite_and_missing_error() {
        let dir = make_temp_dir("overlay");
        let in_path = dir.join("base.png");
        let overlay_path = dir.join("overlay.png");
        let out_path = dir.join("out.webp");

        RgbaImage::from_pixel(512, 512, Rgba([20, 40, 220, 255]))
            .save_with_format(&in_path, ImageFormat::Png)
            .unwrap();

        let mut overlay = RgbaImage::from_pixel(512, 512, Rgba([0, 0, 0, 0]));
        for y in 200..312 {
            for x in 200..312 {
                overlay.put_pixel(x, y, Rgba([255, 0, 0, 255]));
            }
        }
        overlay
            .save_with_format(&overlay_path, ImageFormat::Png)
            .unwrap();

        let metrics = process_static_sticker(
            &in_path,
            &out_path,
            CropRect::full(),
            Some(&overlay_path),
            100 * 1024,
        )
        .unwrap();
        assert!(metrics.byte_size <= 100_000);

        let decoded = image::open(&out_path).unwrap().to_rgba8();
        let center = decoded.get_pixel(256, 256);
        let corner = decoded.get_pixel(10, 10);
        assert!(center[0] > 180 && center[2] < 80, "Expected red overlay at center, got {center:?}");
        assert!(corner[2] > 180 && corner[0] < 80, "Expected blue base at corner, got {corner:?}");

        // Missing overlay must return Err, never silently skip
        let err = process_static_sticker(
            &in_path,
            &out_path,
            CropRect::full(),
            Some(&dir.join("missing.png")),
            100 * 1024,
        );
        assert!(err.is_err());

        // Wrong-dimension overlay must return InvalidDimensions
        let small_overlay = dir.join("small_ov.png");
        RgbaImage::new(100, 100)
            .save_with_format(&small_overlay, ImageFormat::Png)
            .unwrap();
        let dim_err = process_static_sticker(
            &in_path,
            &out_path,
            CropRect::full(),
            Some(&small_overlay),
            100 * 1024,
        )
        .unwrap_err();
        assert_eq!(dim_err.code(), ErrorCode::InvalidDimensions);

        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn test_animated_sticker_chunks_duration_and_size() {
        let dir = make_temp_dir("anim");
        let frames_dir = dir.join("frames");
        fs::create_dir_all(&frames_dir).unwrap();
        let out_path = dir.join("anim.webp");

        let mut durations = Vec::new();
        for i in 0..8u32 {
            let p = frames_dir.join(format!("frame_{i:03}.png"));
            make_gradient_image(640, 480, i * 35)
                .save_with_format(&p, ImageFormat::Png)
                .unwrap();
            durations.push(125u32); // 8 * 125 = 1000ms
        }

        let metrics = process_animated_sticker_from_frames(
            &frames_dir,
            &durations,
            CropRect {
                left: 0.125,
                top: 0.0,
                right: 0.875,
                bottom: 1.0,
            },
            None,
            500 * 1024,
            &out_path,
        )
        .unwrap();

        assert_eq!(metrics.width, 512);
        assert_eq!(metrics.height, 512);
        assert!(metrics.is_animated);
        assert!(metrics.frame_count >= 1);
        assert!(metrics.duration_ms >= 8 && metrics.duration_ms <= 10_000);
        assert!(metrics.byte_size > 0 && metrics.byte_size <= 500_000);
        assert!(has_webp_chunk(&out_path, b"VP8X"));
        assert!(has_webp_chunk(&out_path, b"ANIM"));
        assert!(has_webp_chunk(&out_path, b"ANMF"));

        // Verify ANIM loop count == 0
        let bytes = fs::read(&out_path).unwrap();
        let mut cursor = 12usize;
        let mut loop_count = None;
        while cursor + 8 <= bytes.len() {
            let fourcc = &bytes[cursor..cursor + 4];
            let sz = u32::from_le_bytes(bytes[cursor + 4..cursor + 8].try_into().unwrap()) as usize;
            if fourcc == b"ANIM" {
                loop_count = Some(u16::from_le_bytes(
                    bytes[cursor + 12..cursor + 14].try_into().unwrap(),
                ));
            }
            cursor += 8 + sz + (sz % 2);
        }
        assert_eq!(loop_count, Some(0));

        // Uneven durations must preserve exact cumulative total including final frame
        let uneven_dir = dir.join("uneven");
        fs::create_dir_all(&uneven_dir).unwrap();
        for i in 0..3u32 {
            make_gradient_image(512, 512, i * 90)
                .save_with_format(uneven_dir.join(format!("f_{i}.png")), ImageFormat::Png)
                .unwrap();
        }
        let uneven_out = dir.join("uneven.webp");
        let uneven_metrics = process_animated_sticker_from_frames(
            &uneven_dir,
            &[100, 200, 500],
            CropRect::full(),
            None,
            500 * 1024,
            &uneven_out,
        )
        .unwrap();
        assert_eq!(uneven_metrics.duration_ms, 800);

        // Total duration > 10_000ms must fail with DurationExceeded
        let too_long = vec![2000u32; 8];
        let err = process_animated_sticker_from_frames(
            &frames_dir,
            &too_long,
            CropRect::full(),
            None,
            500 * 1024,
            &out_path,
        )
        .unwrap_err();
        assert_eq!(err.code(), ErrorCode::DurationExceeded);

        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn test_tray_icon_96x96_under_50k() {
        let dir = make_temp_dir("tray");
        let in_path = dir.join("noisy.png");
        let out_path = dir.join("tray.webp");
        make_noisy_image(600, 800, 12345)
            .save_with_format(&in_path, ImageFormat::Png)
            .unwrap();

        let metrics = process_tray_icon(&in_path, &out_path, None, 50 * 1024).unwrap();
        assert_eq!(metrics.width, 96);
        assert_eq!(metrics.height, 96);
        assert!(!metrics.is_animated);
        assert!(metrics.byte_size > 0 && metrics.byte_size <= 50_000);
        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn test_truncated_and_corrupt_buffers_never_panic() {
        let dir = make_temp_dir("corrupt");
        let samples: &[(&str, &[u8])] = &[
            ("empty.webp", b""),
            ("short.webp", b"RIFF"),
            ("bad_magic.webp", b"RIFF\x10\x00\x00\x00XXXXVP8 "),
            ("trunc_vp8x.webp", b"RIFF\x0C\x00\x00\x00WEBPVP8X\x0A\x00\x00\x00"),
            ("trunc_anmf.webp", b"RIFF\x10\x00\x00\x00WEBPVP8X\x02\x00\x00\x00\x02\x00ANMF"),
            ("huge_sz.webp", b"RIFF\x0C\x00\x00\x00WEBPVP8 \xFF\xFF\xFF\xFF"),
            ("trunc_png.png", b"\x89PNG\r\n\x1a\n\x00\x00\x00\x0DIHDR"),
            ("trunc_m4a.m4a", b"\x00\x00\x00\x18ftypM4A "),
            ("trunc_opus.opus", b"OggS\x00\x00"),
        ];

        for (name, content) in samples {
            let p = dir.join(name);
            fs::write(&p, content).unwrap();
            assert!(validate_static_sticker(&p, 100 * 1024).is_err());
            assert!(validate_animated_sticker(&p, 500 * 1024).is_err());
            assert!(validate_tray_icon(&p, 50 * 1024).is_err());
            assert!(validate_sound_file(&p, 256 * 1024, 10_000).is_err());
        }
        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn test_validate_sound_file_m4a_and_opus() {
        let dir = make_temp_dir("sound");

        // Valid .m4a (5s)
        let ok_m4a = dir.join("ok.m4a");
        fs::write(&ok_m4a, build_m4a(5_000, false)).unwrap();
        let m = validate_sound_file(&ok_m4a, 256 * 1024, 10_000).unwrap();
        assert_eq!(m.duration_ms, 5_000);

        // .m4a with Android MediaMuxer headerless QuickTime `meta` box (no 4-byte version/flags)
        let mut hdlr_payload = vec![0u8; 25];
        hdlr_payload[8..12].copy_from_slice(b"mdta");
        let hdlr = mp4_box(b"hdlr", &hdlr_payload);
        let qt_meta = mp4_box(b"meta", &hdlr);
        let mut qt_m4a_bytes = build_m4a(4_714, false);
        qt_m4a_bytes.extend_from_slice(&qt_meta);
        let qt_m4a = dir.join("qt_meta.m4a");
        fs::write(&qt_m4a, qt_m4a_bytes).unwrap();
        let m_qt = validate_sound_file(&qt_m4a, 256 * 1024, 10_000).unwrap();
        assert_eq!(m_qt.duration_ms, 4_714);

        // .m4a with ISO BMFF FullBox `meta` (4-byte version/flags + hdlr)
        let mut full_meta_payload = vec![0u8; 4];
        full_meta_payload.extend_from_slice(&hdlr);
        let full_meta = mp4_box(b"meta", &full_meta_payload);
        let mut iso_m4a_bytes = build_m4a(3_500, false);
        iso_m4a_bytes.extend_from_slice(&full_meta);
        let iso_m4a = dir.join("iso_meta.m4a");
        fs::write(&iso_m4a, iso_m4a_bytes).unwrap();
        let m_iso = validate_sound_file(&iso_m4a, 256 * 1024, 10_000).unwrap();
        assert_eq!(m_iso.duration_ms, 3_500);

        // .m4a with ftyp major_brand `mp42` rejected (WhatsApp 2.26.49.97 requires `M4A `)
        let mp42_m4a = dir.join("mp42.m4a");
        fs::write(&mp42_m4a, build_m4a_with_brand(b"mp42", 4_000, false)).unwrap();
        let mp42_err = validate_sound_file(&mp42_m4a, 256 * 1024, 10_000).unwrap_err();
        assert_eq!(mp42_err.code(), ErrorCode::ValidationError);
        assert!(mp42_err.to_string().contains("M4A "), "unexpected error: {mp42_err}");

        // .m4a with edts/elst rejected
        let edts_m4a = dir.join("edts.m4a");
        fs::write(&edts_m4a, build_m4a(5_000, true)).unwrap();
        assert!(validate_sound_file(&edts_m4a, 256 * 1024, 10_000).is_err());

        // .m4a > 10s rejected
        let long_m4a = dir.join("long.m4a");
        fs::write(&long_m4a, build_m4a(11_000, false)).unwrap();
        let err = validate_sound_file(&long_m4a, 256 * 1024, 10_000).unwrap_err();
        assert_eq!(err.code(), ErrorCode::DurationExceeded);

        // Oversized .m4a rejected (must exceed 256 * 1024 = 262_144 bytes)
        let mut big = build_m4a(3_000, false);
        big.extend_from_slice(&mp4_box(b"free", &vec![0u8; 265_000]));
        let big_m4a = dir.join("big.m4a");
        fs::write(&big_m4a, big).unwrap();
        let err = validate_sound_file(&big_m4a, 256 * 1024, 10_000).unwrap_err();
        assert_eq!(err.code(), ErrorCode::SizeLimitExceeded);

        // Valid .opus (6s)
        let ok_opus = dir.join("ok.opus");
        fs::write(&ok_opus, build_opus(6_000, false, false)).unwrap();
        let m = validate_sound_file(&ok_opus, 256 * 1024, 10_000).unwrap();
        assert_eq!(m.duration_ms, 6_000);

        // Non-monotonic granule .opus rejected
        let bad_gp = dir.join("bad_gp.opus");
        fs::write(&bad_gp, build_opus(6_000, true, false)).unwrap();
        assert!(validate_sound_file(&bad_gp, 256 * 1024, 10_000).is_err());

        // Skipped Ogg sequence .opus rejected
        let bad_seq = dir.join("bad_seq.opus");
        fs::write(&bad_seq, build_opus(6_000, false, true)).unwrap();
        assert!(validate_sound_file(&bad_seq, 256 * 1024, 10_000).is_err());

        // .opus > 10s rejected
        let long_opus = dir.join("long.opus");
        fs::write(&long_opus, build_opus(10_500, false, false)).unwrap();
        let err = validate_sound_file(&long_opus, 256 * 1024, 10_000).unwrap_err();
        assert_eq!(err.code(), ErrorCode::DurationExceeded);

        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn test_validate_trim_range() {
        assert!(validate_trim_range(0, 500, 10_000).is_ok());
        assert!(validate_trim_range(0, 10_000, 60_000).is_ok());
        assert!(validate_trim_range(5_000, 15_000, 60_000).is_ok());
        // 30-minute video (1_800_000 ms), 25-minute offset trim
        assert!(validate_trim_range(1_500_000, 1_510_000, 1_800_000).is_ok());
        assert!(validate_trim_range(1_790_000, 1_800_000, 1_800_000).is_ok());
        assert!(validate_trim_range(1_790_000, 1_800_001, 1_800_000).is_err());
        assert!(validate_trim_range(1_500_000, 1_510_001, 1_800_000).is_err());
        assert!(validate_trim_range(0, 499, 10_000).is_err());
        assert!(validate_trim_range(0, 10_001, 60_000).is_err());
        assert!(validate_trim_range(-100, 1_000, 60_000).is_err());
        assert!(validate_trim_range(5_000, 5_000, 60_000).is_err());
        assert!(validate_trim_range(5_000, 11_000, 10_000).is_err());
        assert!(validate_trim_range(0, 1_000, 0).is_err());
    }

    #[test]
    fn test_clamp_frame_durations_to_max() {
        // 10_008 ms rounding overshoot trimmed cleanly to 10_000 ms from trailing frames
        let mut drift = vec![1_000u32; 9];
        drift.push(1_008);
        clamp_frame_durations_to_max(&mut drift, 10_000, 8);
        assert_eq!(drift.len(), 10);
        assert_eq!(drift.iter().map(|&d| u64::from(d)).sum::<u64>(), 10_000);
        assert!(drift.iter().all(|&d| d >= 8));

        // 10_008 ms distributed across many small frames (434 * 23 + 26 = 10_008)
        let mut aac_like = vec![23u32; 434];
        aac_like.push(26);
        clamp_frame_durations_to_max(&mut aac_like, 10_000, 8);
        assert_eq!(aac_like.iter().map(|&d| u64::from(d)).sum::<u64>(), 10_000);
        assert!(aac_like.iter().all(|&d| d >= 8));

        // Valid shorter duration left completely unchanged
        let mut short = vec![125u32; 8];
        clamp_frame_durations_to_max(&mut short, 10_000, 8);
        assert_eq!(short, vec![125u32; 8]);

        // Frame count exceeding max_ms / min_frame_ms (10_000 / 8 = 1_250) truncated
        let mut too_many = vec![8u32; 1_300];
        clamp_frame_durations_to_max(&mut too_many, 10_000, 8);
        assert_eq!(too_many.len(), 1_250);
        assert_eq!(too_many.iter().map(|&d| u64::from(d)).sum::<u64>(), 10_000);
        assert!(too_many.iter().all(|&d| d >= 8));

        // Tiny entries lifted to min_frame_ms
        let mut sub_min = vec![0u32, 3, 50];
        clamp_frame_durations_to_max(&mut sub_min, 10_000, 8);
        assert_eq!(sub_min, vec![8, 8, 50]);
    }

    #[test]
    fn test_animated_10s_exact_across_fps() {
        let dir = make_temp_dir("anim_10s_fps");
        let fps_list: &[usize] = &[10, 12, 14, 15, 20, 24, 30];

        // Reuse 30 small distinct frames so test completes fast while exercising full 10s
        // downsampling & duration normalization across every requested FPS.
        let base_frames: Vec<RgbaImage> = (0..30u32)
            .map(|i| make_gradient_image(512, 512, i * 17))
            .collect();

        for &fps in fps_list {
            let frame_count = (fps * 10).min(120);
            let total_target = 10_000u32;
            let base_dur = total_target / frame_count as u32;
            let rem = total_target - base_dur * frame_count as u32;
            let durations: Vec<u32> = (0..frame_count)
                .map(|i| base_dur + if (i as u32) < rem { 1 } else { 0 })
                .collect();
            assert_eq!(durations.iter().map(|&d| u64::from(d)).sum::<u64>(), 10_000);

            let frames: Vec<RgbaImage> = (0..frame_count)
                .map(|i| base_frames[i % base_frames.len()].clone())
                .collect();
            let encoded = webp_encode::encode_animated_webp_adaptive(
                &frames,
                &durations,
                ANIMATED_SAFE_TARGET_BYTES,
            )
            .unwrap();
            let out_path = dir.join(format!("fps_{fps}.webp"));
            fs::write(&out_path, &encoded).unwrap();

            let metrics = validate_animated_sticker(&out_path, 500 * 1024).unwrap();
            assert!(metrics.is_animated, "fps={fps} must be animated");
            assert!(
                metrics.duration_ms <= 10_000,
                "fps={fps} duration exceeded: {}",
                metrics.duration_ms
            );
            assert!(
                metrics.byte_size <= 500_000,
                "fps={fps} byte_size exceeded: {}",
                metrics.byte_size
            );

            let chunks = extract_webp_chunks(&encoded);
            let anmfs: Vec<_> = chunks.iter().filter(|(c, _)| c == b"ANMF").collect();
            assert!(!anmfs.is_empty(), "fps={fps} missing ANMF chunks");
            let mut sum_ms = 0u64;
            for (_, payload) in anmfs {
                let dur = u32::from_le_bytes([payload[12], payload[13], payload[14], 0]);
                assert!(dur >= 8, "fps={fps} frame duration < 8ms: {dur}");
                sum_ms += u64::from(dur);
            }
            assert!(sum_ms <= 10_000, "fps={fps} ANMF sum exceeded: {sum_ms}");
        }

        // Tiny rounding drift (10_008 ms) auto-clamps inside process_animated_sticker_from_frames
        let drift_dir = dir.join("drift_frames");
        fs::create_dir_all(&drift_dir).unwrap();
        for i in 0..10u32 {
            make_gradient_image(512, 512, i * 29)
                .save_with_format(drift_dir.join(format!("f_{i:02}.png")), ImageFormat::Png)
                .unwrap();
        }
        let mut drift_durations = vec![1_000u32; 9];
        drift_durations.push(1_008);
        let drift_out = dir.join("drift_clamped.webp");
        let drift_metrics = process_animated_sticker_from_frames(
            &drift_dir,
            &drift_durations,
            CropRect::full(),
            None,
            500 * 1024,
            &drift_out,
        )
        .unwrap();
        assert!(drift_metrics.duration_ms <= 10_000);
        assert!(drift_metrics.byte_size <= 500_000);

        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn test_identical_and_near_identical_frames_emit_at_least_two_anmf() {
        let dir = make_temp_dir("identical_anmf");

        // 1. 80 identical solid-blue RGBA frames (reproduces qa_video_70s.mp4 00:50-01:00 bug)
        let solid_blue = RgbaImage::from_pixel(512, 512, Rgba([0, 0, 255, 255]));
        let identical_frames: Vec<RgbaImage> = vec![solid_blue.clone(); 80];
        let durations = vec![125u32; 80]; // 10,000 ms

        let start = std::time::Instant::now();
        let encoded = webp_encode::encode_animated_webp_adaptive(
            &identical_frames,
            &durations,
            ANIMATED_SAFE_TARGET_BYTES,
        )
        .unwrap();
        let elapsed = start.elapsed();
        assert!(
            elapsed < std::time::Duration::from_secs(2),
            "identical-frame fast-path took unexpectedly long: {elapsed:?}"
        );

        let out_path = dir.join("identical_blue.webp");
        fs::write(&out_path, &encoded).unwrap();
        let metrics = validate_animated_sticker(&out_path, 500 * 1024).unwrap();
        assert!(metrics.is_animated);
        assert_eq!(metrics.frame_count, 2);
        assert_eq!(metrics.duration_ms, 1_000);
        assert!(metrics.byte_size <= 500_000);

        let chunks = extract_webp_chunks(&encoded);
        let vp8x = chunks.iter().find(|(c, _)| c == b"VP8X").unwrap();
        assert_eq!(vp8x.1[0] & 0x02, 0x02);
        let anim = chunks.iter().find(|(c, _)| c == b"ANIM").unwrap();
        assert_eq!(u16::from_le_bytes(anim.1[4..6].try_into().unwrap()), 0);
        let anmfs: Vec<_> = chunks.iter().filter(|(c, _)| c == b"ANMF").collect();
        assert!(anmfs.len() >= 2);
        for (_, payload) in anmfs {
            let dur = u32::from_le_bytes([payload[12], payload[13], payload[14], 0]);
            assert_eq!(dur, 500);
            assert_eq!(payload[15], 0x02);
        }

        // 2. Near-identical frames (1-pixel +/-1 blue jitter so all_frames_identical == false,
        //    exercising post-encode ANMF >= 2 guard when lossy WebPAnimEncoder collapses to 1 frame)
        let mut near_frames: Vec<RgbaImage> = vec![solid_blue.clone(); 80];
        let mut jittered = solid_blue.clone();
        jittered.put_pixel(256, 256, Rgba([0, 0, 254, 255]));
        near_frames[10] = jittered;
        let near_encoded = webp_encode::encode_animated_webp_adaptive(
            &near_frames,
            &durations,
            ANIMATED_SAFE_TARGET_BYTES,
        )
        .unwrap();
        let near_path = dir.join("near_identical_blue.webp");
        fs::write(&near_path, &near_encoded).unwrap();
        let near_metrics = validate_animated_sticker(&near_path, 500 * 1024).unwrap();
        assert!(near_metrics.frame_count >= 2);
        assert!(near_metrics.duration_ms <= 10_000);
        assert!(near_metrics.byte_size <= 500_000);
        let near_chunks = extract_webp_chunks(&near_encoded);
        let near_anmfs: Vec<_> = near_chunks.iter().filter(|(c, _)| c == b"ANMF").collect();
        assert!(near_anmfs.len() >= 2);
        for (_, payload) in near_anmfs {
            let dur = u32::from_le_bytes([payload[12], payload[13], payload[14], 0]);
            assert!(dur >= 8);
        }

        // 3. Synthetic 1-frame ANMF WebP (dur=10,000ms) MUST be rejected by validate_animated_sticker
        let static_blue = webp_encode::encode_static_webp_adaptive(&solid_blue, 100 * 1024).unwrap();
        let static_chunks = extract_webp_chunks(&static_blue);
        let vp8_payload = &static_chunks.iter().find(|(c, _)| c == b"VP8 ").unwrap().1;
        let mut one_anmf_payload = vec![0u8; 16];
        let dim_le = 511u32.to_le_bytes();
        one_anmf_payload[6..9].copy_from_slice(&dim_le[0..3]);
        one_anmf_payload[9..12].copy_from_slice(&dim_le[0..3]);
        let dur_10s = 10_000u32.to_le_bytes();
        one_anmf_payload[12..15].copy_from_slice(&dur_10s[0..3]);
        one_anmf_payload[15] = 0x02;
        one_anmf_payload.extend_from_slice(b"VP8 ");
        one_anmf_payload.extend_from_slice(&(vp8_payload.len() as u32).to_le_bytes());
        one_anmf_payload.extend_from_slice(vp8_payload);
        if vp8_payload.len() % 2 != 0 {
            one_anmf_payload.push(0);
        }
        let mut vp8x_payload = vec![0u8; 10];
        vp8x_payload[0] = 0x02;
        vp8x_payload[4..7].copy_from_slice(&dim_le[0..3]);
        vp8x_payload[7..10].copy_from_slice(&dim_le[0..3]);
        let anim_payload = [0u8, 0, 0, 0, 0, 0];
        let one_frame_webp = build_riff_webp(&[
            (b"VP8X", &vp8x_payload),
            (b"ANIM", &anim_payload),
            (b"ANMF", &one_anmf_payload),
        ]);
        let one_frame_path = dir.join("one_frame_10s.webp");
        fs::write(&one_frame_path, &one_frame_webp).unwrap();
        let err = validate_animated_sticker(&one_frame_path, 500 * 1024).unwrap_err();
        assert_eq!(err.code(), ErrorCode::ValidationError);

        let _ = fs::remove_dir_all(&dir);
    }

    fn build_riff_webp(chunks: &[(&[u8; 4], &[u8])]) -> Vec<u8> {
        let mut out = Vec::new();
        out.extend_from_slice(b"RIFF");
        out.extend_from_slice(&0u32.to_le_bytes());
        out.extend_from_slice(b"WEBP");
        for (fourcc, payload) in chunks {
            out.extend_from_slice(*fourcc);
            out.extend_from_slice(&(payload.len() as u32).to_le_bytes());
            out.extend_from_slice(payload);
            if payload.len() % 2 != 0 {
                out.push(0);
            }
        }
        let riff_size = (out.len() - 8) as u32;
        out[4..8].copy_from_slice(&riff_size.to_le_bytes());
        out
    }

    fn extract_webp_chunks(bytes: &[u8]) -> Vec<([u8; 4], Vec<u8>)> {
        let mut out = Vec::new();
        let mut cursor = 12usize;
        while cursor + 8 <= bytes.len() {
            let fourcc: [u8; 4] = bytes[cursor..cursor + 4].try_into().unwrap();
            let sz = u32::from_le_bytes(bytes[cursor + 4..cursor + 8].try_into().unwrap()) as usize;
            let payload = bytes[cursor + 8..cursor + 8 + sz].to_vec();
            out.push((fourcc, payload));
            cursor += 8 + sz + (sz % 2);
        }
        out
    }

    fn assert_wrapped_static_anim_container(path: &Path, expect_alpha_flag: bool) {
        let bytes = fs::read(path).unwrap();
        assert!(bytes.len() <= 500_000);
        let chunks = extract_webp_chunks(&bytes);
        assert!(!chunks.iter().any(|(c, _)| c == b"ICCP" || c == b"EXIF" || c == b"XMP "));

        let vp8x = chunks.iter().find(|(c, _)| c == b"VP8X").unwrap();
        let expected_flags = if expect_alpha_flag { 0x12 } else { 0x02 };
        assert_eq!(vp8x.1[0], expected_flags);

        let anim = chunks.iter().find(|(c, _)| c == b"ANIM").unwrap();
        assert_eq!(&anim.1[0..4], &[0, 0, 0, 0]);
        assert_eq!(u16::from_le_bytes(anim.1[4..6].try_into().unwrap()), 0);

        let anmfs: Vec<_> = chunks.iter().filter(|(c, _)| c == b"ANMF").collect();
        assert_eq!(anmfs.len(), 2);
        for (_, payload) in anmfs {
            let dur = u32::from_le_bytes([payload[12], payload[13], payload[14], 0]);
            assert_eq!(dur, 500);
            assert_eq!(payload[15], 0x02);
        }
    }

    #[test]
    fn test_convert_static_to_animated_vp8_vp8l_alph_and_rejections() {
        let dir = make_temp_dir("static_to_anim");

        // 1. Plain opaque VP8 (lossy 512x512)
        let opaque_img = RgbaImage::from_fn(512, 512, |x, y| {
            Rgba([((x * 2) % 256) as u8, ((y * 2) % 256) as u8, 128, 255])
        });
        let vp8_bytes = webp_encode::encode_static_webp_adaptive(&opaque_img, 100 * 1024).unwrap();
        let vp8_in = dir.join("vp8.webp");
        let vp8_out = dir.join("vp8_anim.webp");
        fs::write(&vp8_in, &vp8_bytes).unwrap();
        let m_vp8 = convert_static_to_animated_sticker(&vp8_in, &vp8_out, 500 * 1024).unwrap();
        assert!(m_vp8.is_animated);
        assert_eq!(m_vp8.width, 512);
        assert_eq!(m_vp8.height, 512);
        assert_eq!(m_vp8.frame_count, 2);
        assert_eq!(m_vp8.duration_ms, 1_000);
        assert_wrapped_static_anim_container(&vp8_out, false);

        // 2. Lossless VP8L with semi-transparent alpha (preserving alpha bit + pixel alpha)
        let alpha_img = RgbaImage::from_fn(512, 512, |x, y| {
            let a = if x < 256 && y < 256 { 0 } else if x >= 256 && y < 256 { 128 } else { 255 };
            Rgba([220, 40, 80, a])
        });
        let vp8l_in = dir.join("vp8l.webp");
        let vp8l_out = dir.join("vp8l_anim.webp");
        alpha_img.save_with_format(&vp8l_in, ImageFormat::WebP).unwrap();
        let vp8l_raw = fs::read(&vp8l_in).unwrap();
        assert!(
            extract_webp_chunks(&vp8l_raw).iter().any(|(c, _)| c == b"VP8L"),
            "expected image crate WebP encoder to emit VP8L"
        );
        let m_vp8l = convert_static_to_animated_sticker(&vp8l_in, &vp8l_out, 500 * 1024).unwrap();
        assert!(m_vp8l.is_animated);
        assert_eq!(m_vp8l.frame_count, 2);
        assert_eq!(m_vp8l.duration_ms, 1_000);
        assert_wrapped_static_anim_container(&vp8l_out, true);
        let decoded_vp8l = image::open(&vp8l_out).unwrap().to_rgba8();
        assert_eq!(decoded_vp8l.get_pixel(10, 10)[3], 0);
        assert_eq!(decoded_vp8l.get_pixel(400, 10)[3], 128);
        assert_eq!(decoded_vp8l.get_pixel(400, 400)[3], 255);

        // 3. VP8X + ALPH + VP8 + metadata chunks (ICCP/EXIF/XMP stripped, alpha preserved)
        let vp8x_src_bytes = webp_encode::encode_static_webp_adaptive(&alpha_img, 100 * 1024).unwrap();
        let src_chunks = extract_webp_chunks(&vp8x_src_bytes);
        let mut with_meta: Vec<(&[u8; 4], &[u8])> = Vec::new();
        let fake_iccp = b"ICC123";
        let fake_exif = b"EXIF12345"; // odd size to exercise padding
        let fake_xmp = b"<xmp/>";
        for (c, p) in &src_chunks {
            with_meta.push((c, p.as_slice()));
        }
        with_meta.push((b"ICCP", fake_iccp));
        with_meta.push((b"EXIF", fake_exif));
        with_meta.push((b"XMP ", fake_xmp));
        let meta_webp = build_riff_webp(&with_meta);
        assert!(extract_webp_chunks(&meta_webp).iter().any(|(c, _)| c == b"ALPH"));
        let meta_in = dir.join("meta_alph.webp");
        let meta_out = dir.join("meta_alph_anim.webp");
        fs::write(&meta_in, &meta_webp).unwrap();
        let m_meta = convert_static_to_animated_sticker(&meta_in, &meta_out, 500 * 1024).unwrap();
        assert!(m_meta.is_animated);
        assert_eq!(m_meta.frame_count, 2);
        assert_eq!(m_meta.duration_ms, 1_000);
        assert_wrapped_static_anim_container(&meta_out, true);
        let decoded_meta = image::open(&meta_out).unwrap().to_rgba8();
        assert!(decoded_meta.get_pixel(10, 10)[3] < 16);
        assert!((decoded_meta.get_pixel(400, 10)[3] as i32 - 128).abs() < 20);
        assert!(decoded_meta.get_pixel(400, 400)[3] > 240);

        // 4. Reject already-animated input
        assert!(convert_static_to_animated_sticker(&vp8_out, &dir.join("rej_anim.webp"), 500 * 1024).is_err());

        // 5. Reject oversized (> 100 KiB) input
        let mut oversized = vp8_bytes.clone();
        let pad_len = (101 * 1024usize).saturating_sub(oversized.len());
        let pad_payload = vec![0u8; pad_len];
        let mut chunks_big: Vec<(&[u8; 4], &[u8])> = Vec::new();
        let vp8_parsed = extract_webp_chunks(&oversized);
        for (c, p) in &vp8_parsed {
            chunks_big.push((c, p.as_slice()));
        }
        chunks_big.push((b"JUNK", &pad_payload));
        oversized = build_riff_webp(&chunks_big);
        let big_in = dir.join("oversized.webp");
        fs::write(&big_in, &oversized).unwrap();
        let err_big = convert_static_to_animated_sticker(&big_in, &dir.join("rej_big.webp"), 500 * 1024).unwrap_err();
        assert_eq!(err_big.code(), ErrorCode::SizeLimitExceeded);

        // 6. Reject non-512x512 input directly in wrap_static_webp_as_animated and pipeline
        let small_img = RgbaImage::from_pixel(256, 256, Rgba([10, 20, 30, 255]));
        let small_bytes = webp_encode::encode_static_webp_adaptive(&small_img, 100 * 1024).unwrap();
        assert_eq!(
            webp_encode::wrap_static_webp_as_animated(&small_bytes, 500, 2).unwrap_err().code(),
            ErrorCode::InvalidDimensions
        );
        let small_in = dir.join("small.webp");
        fs::write(&small_in, &small_bytes).unwrap();
        assert!(convert_static_to_animated_sticker(&small_in, &dir.join("rej_small.webp"), 500 * 1024).is_err());

        // 7. Reject malformed/truncated input
        assert!(webp_encode::wrap_static_webp_as_animated(b"RIFF\x04\x00\x00\x00WEBP", 500, 2).is_err());
        assert!(webp_encode::wrap_static_webp_as_animated(&vp8_bytes, 7, 2).is_err());
        assert!(webp_encode::wrap_static_webp_as_animated(&vp8_bytes, 500, 0).is_err());

        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn test_integer_alpha_composite_semi_transparent_parity() {
        let mut base = RgbaImage::from_pixel(2, 1, Rgba([0, 100, 200, 128]));
        base.put_pixel(1, 0, Rgba([20, 60, 180, 255]));
        let overlay = RgbaImage::from_pixel(2, 1, Rgba([255, 0, 50, 128]));
        crop::composite_rgba_in_place(&mut base, &overlay).unwrap();

        let p0 = base.get_pixel(0, 0);
        assert!((p0[0] as i32 - 170).abs() <= 1 && (p0[3] as i32 - 192).abs() <= 1, "got {p0:?}");
        let p1 = base.get_pixel(1, 0);
        assert!((p1[0] as i32 - 138).abs() <= 1 && p1[3] == 255, "got {p1:?}");
    }

    #[test]
    fn test_overlay_edge_alpha_and_oversized_overflow_crop_512() {
        let dir = make_temp_dir("overlay_edge_overflow");
        let base_path = dir.join("base_rect.png");
        let edge_overlay_path = dir.join("edge_overlay.png");
        let oversized_overlay_path = dir.join("oversized_overlay.png");
        let static_out = dir.join("static_edge.webp");
        let frames_dir = dir.join("frames");
        let anim_out = dir.join("anim_edge.webp");
        fs::create_dir_all(&frames_dir).unwrap();

        // Non-square base image with semi-transparent pixels and solid blue interior.
        let base_img = RgbaImage::from_fn(900, 600, |x, y| {
            let a = if (x + y) % 13 == 0 { 160 } else { 255 };
            Rgba([20, 50, 210, a])
        });
        base_img
            .save_with_format(&base_path, ImageFormat::Png)
            .unwrap();

        // Overflowing crop rect extending past all four normalized bounds.
        let overflow_crop = CropRect {
            left: -0.2,
            top: -0.2,
            right: 1.2,
            bottom: 1.2,
        };

        // Direct crop + resize yields exact 512x512 RGBA without panic/OOB.
        let mut canvas = crop::crop_and_resize_square(
            &image::DynamicImage::ImageRgba8(base_img.clone()),
            Some(overflow_crop),
            512,
        )
        .unwrap();
        assert_eq!((canvas.width(), canvas.height()), (512, 512));
        assert_eq!(canvas.as_raw().len(), 512 * 512 * 4);

        // Oversized 640x640 overlay must be rejected with InvalidDimensions (no panic/OOB).
        let oversized = RgbaImage::from_pixel(640, 640, Rgba([255, 255, 0, 220]));
        let direct_err = crop::composite_rgba_in_place(&mut canvas, &oversized).unwrap_err();
        assert_eq!(direct_err.code(), ErrorCode::InvalidDimensions);
        oversized
            .save_with_format(&oversized_overlay_path, ImageFormat::Png)
            .unwrap();
        let static_ov_err = process_static_sticker(
            &base_path,
            &static_out,
            overflow_crop,
            Some(&oversized_overlay_path),
            100 * 1024,
        )
        .unwrap_err();
        assert_eq!(static_ov_err.code(), ErrorCode::InvalidDimensions);

        // High-opacity text-band overlay reaching all four outer boundaries (x=0/511, y=0/511).
        let mut edge_overlay = RgbaImage::from_pixel(512, 512, Rgba([0, 0, 0, 0]));
        for y in 0..512u32 {
            for x in 0..512u32 {
                if y < 24 || y >= 488 {
                    // Top/bottom bands reaching y=0 and y=511 (opaque on outer edge, semi-transparent inside).
                    let a = if y == 0 || y == 511 { 255 } else { 220 };
                    edge_overlay.put_pixel(x, y, Rgba([245, 40, 30, a]));
                } else if x < 8 || x >= 504 {
                    // Left/right edge strokes reaching x=0 and x=511.
                    let a = if x == 0 || x == 511 { 255 } else { 210 };
                    edge_overlay.put_pixel(x, y, Rgba([250, 220, 20, a]));
                }
            }
        }
        edge_overlay
            .save_with_format(&edge_overlay_path, ImageFormat::Png)
            .unwrap();

        crop::composite_rgba_in_place(&mut canvas, &edge_overlay).unwrap();
        assert_eq!((canvas.width(), canvas.height()), (512, 512));
        assert_eq!(canvas.as_raw().len(), 512 * 512 * 4);
        for &(x, y) in &[
            (0, 0),
            (511, 0),
            (0, 511),
            (511, 511),
            (256, 0),
            (256, 511),
        ] {
            let p = canvas.get_pixel(x, y);
            assert_eq!(*p, Rgba([245, 40, 30, 255]), "edge pixel mismatch at ({x},{y})");
        }
        for &(x, y) in &[(0, 256), (511, 256)] {
            let p = canvas.get_pixel(x, y);
            assert_eq!(*p, Rgba([250, 220, 20, 255]), "side edge pixel mismatch at ({x},{y})");
        }
        let interior = canvas.get_pixel(256, 256);
        assert!(interior[2] > 180 && interior[0] < 60, "expected base blue interior, got {interior:?}");

        // End-to-end static sticker with overflowing crop + edge-reaching overlay.
        let static_metrics = process_static_sticker(
            &base_path,
            &static_out,
            overflow_crop,
            Some(&edge_overlay_path),
            100 * 1024,
        )
        .unwrap();
        assert_eq!((static_metrics.width, static_metrics.height), (512, 512));
        assert!(static_metrics.byte_size > 0 && static_metrics.byte_size <= 100_000);
        let decoded_static = image::open(&static_out).unwrap().to_rgba8();
        assert_eq!((decoded_static.width(), decoded_static.height()), (512, 512));
        assert!(decoded_static.get_pixel(0, 0)[0] > 180);
        assert!(decoded_static.get_pixel(511, 511)[0] > 180);
        assert!(decoded_static.get_pixel(256, 256)[2] > 180);

        // End-to-end animated sticker (2 frames) with overflowing crop + oversized rejection + edge overlay.
        for i in 0..2u32 {
            make_gradient_image(640, 480, i * 60)
                .save_with_format(frames_dir.join(format!("frame_{i:02}.png")), ImageFormat::Png)
                .unwrap();
        }
        let anim_ov_err = process_animated_sticker_from_frames(
            &frames_dir,
            &[250, 250],
            overflow_crop,
            Some(&oversized_overlay_path),
            500 * 1024,
            &anim_out,
        )
        .unwrap_err();
        assert_eq!(anim_ov_err.code(), ErrorCode::InvalidDimensions);

        let anim_metrics = process_animated_sticker_from_frames(
            &frames_dir,
            &[250, 250],
            overflow_crop,
            Some(&edge_overlay_path),
            500 * 1024,
            &anim_out,
        )
        .unwrap();
        assert_eq!((anim_metrics.width, anim_metrics.height), (512, 512));
        assert!(anim_metrics.is_animated);
        assert!(anim_metrics.frame_count >= 2);
        assert!(anim_metrics.duration_ms <= 10_000);
        assert!(anim_metrics.byte_size > 0 && anim_metrics.byte_size <= 500_000);

        let _ = fs::remove_dir_all(&dir);
    }
}

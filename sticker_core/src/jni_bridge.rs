use std::panic::{catch_unwind, AssertUnwindSafe};
use std::path::Path;

use jni::objects::{JClass, JIntArray, JString};
use jni::sys::{jboolean, jfloat, jint, jlong, jstring, JNI_TRUE};
use jni::JNIEnv;

use crate::crop::CropRect;
use crate::error::{ErrorCode, OutputMetrics, StickerError, StickerResult};
use crate::pipeline::{
    convert_static_to_animated_sticker, process_animated_sticker_from_frames,
    process_static_sticker, process_tray_icon,
};
use crate::validators::{
    validate_animated_sticker, validate_sound_file, validate_static_sticker, validate_tray_icon,
    validate_trim_range,
};

fn get_required_string(env: &mut JNIEnv<'_>, input: &JString<'_>, name: &str) -> StickerResult<String> {
    if input.is_null() {
        return Err(StickerError::InvalidArgument(format!(
            "{name} must not be null"
        )));
    }
    env.get_string(input)
        .map(Into::into)
        .map_err(|e| StickerError::InvalidArgument(format!("Failed to read {name}: {e}")))
}

fn get_optional_string(env: &mut JNIEnv<'_>, input: &JString<'_>, name: &str) -> StickerResult<Option<String>> {
    if input.is_null() {
        return Ok(None);
    }
    let val: String = env
        .get_string(input)
        .map(Into::into)
        .map_err(|e| StickerError::InvalidArgument(format!("Failed to read {name}: {e}")))?;
    if val.is_empty() {
        Ok(None)
    } else {
        Ok(Some(val))
    }
}

fn format_metrics_ok(metrics: &OutputMetrics) -> String {
    let anim = if metrics.is_animated { 1 } else { 0 };
    format!(
        "OK|{}|{}|{}|{}|{}|{}|{}",
        metrics.byte_size,
        metrics.width,
        metrics.height,
        metrics.frame_count,
        metrics.duration_ms,
        anim,
        metrics.output_path
    )
}

fn format_err(err: &StickerError) -> String {
    format!("ERR|{}|{}", err.code().as_str(), err)
}

fn finish_jstring(env: &mut JNIEnv<'_>, payload: &str) -> jstring {
    match env.new_string(payload) {
        Ok(s) => s.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

fn panic_payload_to_string(payload: Box<dyn std::any::Any + Send>) -> String {
    if let Some(s) = payload.downcast_ref::<&str>() {
        (*s).to_string()
    } else if let Some(s) = payload.downcast_ref::<String>() {
        s.clone()
    } else {
        "Unknown native panic".to_string()
    }
}

fn run_metrics<F>(mut env: JNIEnv<'_>, op: F) -> jstring
where
    F: FnOnce(&mut JNIEnv<'_>) -> StickerResult<OutputMetrics>,
{
    let response = match catch_unwind(AssertUnwindSafe(|| op(&mut env))) {
        Ok(Ok(metrics)) => format_metrics_ok(&metrics),
        Ok(Err(err)) => format_err(&err),
        Err(payload) => format!(
            "ERR|{}|{}",
            ErrorCode::PanicCaught.as_str(),
            panic_payload_to_string(payload)
        ),
    };
    finish_jstring(&mut env, &response)
}

fn run_unit<F>(mut env: JNIEnv<'_>, op: F) -> jstring
where
    F: FnOnce(&mut JNIEnv<'_>) -> StickerResult<()>,
{
    let response = match catch_unwind(AssertUnwindSafe(|| op(&mut env))) {
        Ok(Ok(())) => "OK_UNIT".to_string(),
        Ok(Err(err)) => format_err(&err),
        Err(payload) => format!(
            "ERR|{}|{}",
            ErrorCode::PanicCaught.as_str(),
            panic_payload_to_string(payload)
        ),
    };
    finish_jstring(&mut env, &response)
}

fn checked_max_bytes(max_bytes: jint) -> StickerResult<usize> {
    if max_bytes <= 0 {
        return Err(StickerError::InvalidArgument(format!(
            "maxBytes must be positive, got {max_bytes}"
        )));
    }
    usize::try_from(max_bytes).map_err(|_| {
        StickerError::InvalidArgument(format!("maxBytes out of range: {max_bytes}"))
    })
}

fn checked_max_duration(max_duration_ms: jlong) -> StickerResult<u64> {
    if max_duration_ms <= 0 {
        return Err(StickerError::InvalidArgument(format!(
            "maxDurationMs must be positive, got {max_duration_ms}"
        )));
    }
    Ok(max_duration_ms as u64)
}

#[no_mangle]
pub extern "system" fn Java_com_example_stickerme_native_StickerCoreBridge_nativeProcessStaticSticker<'local>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    input_path: JString<'local>,
    output_path: JString<'local>,
    crop_left: jfloat,
    crop_top: jfloat,
    crop_right: jfloat,
    crop_bottom: jfloat,
    overlay_png_path: JString<'local>,
    max_bytes: jint,
) -> jstring {
    run_metrics(env, |env| {
        let in_path = get_required_string(env, &input_path, "inputPath")?;
        let out_path = get_required_string(env, &output_path, "outputPath")?;
        let overlay = get_optional_string(env, &overlay_png_path, "overlayPngPath")?;
        let limit = checked_max_bytes(max_bytes)?;
        let crop = CropRect {
            left: crop_left,
            top: crop_top,
            right: crop_right,
            bottom: crop_bottom,
        };
        process_static_sticker(
            Path::new(&in_path),
            Path::new(&out_path),
            crop,
            overlay.as_deref().map(Path::new),
            limit,
        )
    })
}

#[no_mangle]
pub extern "system" fn Java_com_example_stickerme_native_StickerCoreBridge_nativeProcessAnimatedStickerFromFrames<'local>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    frame_dir: JString<'local>,
    frame_durations_ms: JIntArray<'local>,
    crop_left: jfloat,
    crop_top: jfloat,
    crop_right: jfloat,
    crop_bottom: jfloat,
    overlay_png_path: JString<'local>,
    max_bytes: jint,
    output_path: JString<'local>,
) -> jstring {
    run_metrics(env, |env| {
        let dir = get_required_string(env, &frame_dir, "frameDir")?;
        let out_path = get_required_string(env, &output_path, "outputPath")?;
        let overlay = get_optional_string(env, &overlay_png_path, "overlayPngPath")?;
        let limit = checked_max_bytes(max_bytes)?;

        if frame_durations_ms.is_null() {
            return Err(StickerError::InvalidArgument(
                "frameDurationsMs must not be null".into(),
            ));
        }
        let len = env
            .get_array_length(&frame_durations_ms)
            .map_err(|e| StickerError::InvalidArgument(format!("Read array length failed: {e}")))?;
        if len <= 0 {
            return Err(StickerError::InvalidArgument(
                "frameDurationsMs must not be empty".into(),
            ));
        }
        let mut raw_durations = vec![0i32; len as usize];
        env.get_int_array_region(&frame_durations_ms, 0, &mut raw_durations)
            .map_err(|e| StickerError::InvalidArgument(format!("Read frameDurationsMs failed: {e}")))?;

        let mut durations_u32 = Vec::with_capacity(raw_durations.len());
        for d in raw_durations {
            if d < 0 {
                return Err(StickerError::InvalidArgument(format!(
                    "Frame duration must be non-negative, got {d}ms"
                )));
            }
            durations_u32.push(d as u32);
        }

        let crop = CropRect {
            left: crop_left,
            top: crop_top,
            right: crop_right,
            bottom: crop_bottom,
        };
        process_animated_sticker_from_frames(
            Path::new(&dir),
            &durations_u32,
            crop,
            overlay.as_deref().map(Path::new),
            limit,
            Path::new(&out_path),
        )
    })
}

#[no_mangle]
pub extern "system" fn Java_com_example_stickerme_native_StickerCoreBridge_nativeConvertStaticToAnimatedSticker<'local>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    input_path: JString<'local>,
    output_path: JString<'local>,
    max_bytes: jint,
) -> jstring {
    run_metrics(env, |env| {
        let in_path = get_required_string(env, &input_path, "inputPath")?;
        let out_path = get_required_string(env, &output_path, "outputPath")?;
        let limit = checked_max_bytes(max_bytes)?;
        convert_static_to_animated_sticker(Path::new(&in_path), Path::new(&out_path), limit)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_example_stickerme_native_StickerCoreBridge_nativeProcessTrayIcon<'local>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    input_path: JString<'local>,
    output_path: JString<'local>,
    has_crop: jboolean,
    crop_left: jfloat,
    crop_top: jfloat,
    crop_right: jfloat,
    crop_bottom: jfloat,
    max_bytes: jint,
) -> jstring {
    run_metrics(env, |env| {
        let in_path = get_required_string(env, &input_path, "inputPath")?;
        let out_path = get_required_string(env, &output_path, "outputPath")?;
        let limit = checked_max_bytes(max_bytes)?;
        let crop = if has_crop == JNI_TRUE {
            Some(CropRect {
                left: crop_left,
                top: crop_top,
                right: crop_right,
                bottom: crop_bottom,
            })
        } else {
            None
        };
        process_tray_icon(Path::new(&in_path), Path::new(&out_path), crop, limit)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_example_stickerme_native_StickerCoreBridge_nativeValidateStaticSticker<'local>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    path: JString<'local>,
    max_bytes: jint,
) -> jstring {
    run_metrics(env, |env| {
        let p = get_required_string(env, &path, "path")?;
        let limit = checked_max_bytes(max_bytes)?;
        validate_static_sticker(Path::new(&p), limit)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_example_stickerme_native_StickerCoreBridge_nativeValidateAnimatedSticker<'local>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    path: JString<'local>,
    max_bytes: jint,
) -> jstring {
    run_metrics(env, |env| {
        let p = get_required_string(env, &path, "path")?;
        let limit = checked_max_bytes(max_bytes)?;
        validate_animated_sticker(Path::new(&p), limit)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_example_stickerme_native_StickerCoreBridge_nativeValidateTrayIcon<'local>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    path: JString<'local>,
    max_bytes: jint,
) -> jstring {
    run_metrics(env, |env| {
        let p = get_required_string(env, &path, "path")?;
        let limit = checked_max_bytes(max_bytes)?;
        validate_tray_icon(Path::new(&p), limit)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_example_stickerme_native_StickerCoreBridge_nativeValidateSoundFile<'local>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    path: JString<'local>,
    max_bytes: jint,
    max_duration_ms: jlong,
) -> jstring {
    run_metrics(env, |env| {
        let p = get_required_string(env, &path, "path")?;
        let limit = checked_max_bytes(max_bytes)?;
        let max_dur = checked_max_duration(max_duration_ms)?;
        validate_sound_file(Path::new(&p), limit, max_dur)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_example_stickerme_native_StickerCoreBridge_nativeValidateTrimRange<'local>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    start_ms: jlong,
    end_ms: jlong,
    video_duration_ms: jlong,
) -> jstring {
    run_unit(env, |_env| {
        validate_trim_range(start_ms, end_ms, video_duration_ms)
    })
}

use std::fs::{self, File};
use std::io::Write;
use std::path::{Path, PathBuf};

use crate::error::{StickerError, StickerResult};

/// RAII guard that removes a temporary file unless disarmed after a successful rename.
struct TempFileGuard {
    path: PathBuf,
    armed: bool,
}

impl TempFileGuard {
    fn new(path: PathBuf) -> Self {
        Self { path, armed: true }
    }

    fn disarm(&mut self) {
        self.armed = false;
    }
}

impl Drop for TempFileGuard {
    fn drop(&mut self) {
        if self.armed {
            let _ = fs::remove_file(&self.path);
        }
    }
}

/// Writes `bytes` to `<output_path>.tmp`, flushes and syncs to disk, then atomically renames
/// into `output_path`. Any error cleans up the temporary file automatically.
pub fn write_atomic(output_path: &Path, bytes: &[u8]) -> StickerResult<()> {
    if let Some(parent) = output_path.parent() {
        if !parent.as_os_str().is_empty() && !parent.exists() {
            fs::create_dir_all(parent)
                .map_err(|e| StickerError::from_io("create parent directory", e))?;
        }
    }

    let tmp_name = match output_path.file_name().and_then(|n| n.to_str()) {
        Some(name) if !name.is_empty() => format!("{name}.tmp"),
        _ => {
            return Err(StickerError::InvalidArgument(format!(
                "Invalid output path: {}",
                output_path.display()
            )));
        }
    };

    let tmp_path = output_path.with_file_name(tmp_name);
    let mut guard = TempFileGuard::new(tmp_path.clone());

    {
        let mut file =
            File::create(&tmp_path).map_err(|e| StickerError::from_io("create temp file", e))?;
        file.write_all(bytes)
            .map_err(|e| StickerError::from_io("write temp file", e))?;
        file.flush()
            .map_err(|e| StickerError::from_io("flush temp file", e))?;
        file.sync_all()
            .map_err(|e| StickerError::from_io("sync temp file", e))?;
    }

    fs::rename(&tmp_path, output_path)
        .map_err(|e| StickerError::from_io("rename temp file to destination", e))?;
    guard.disarm();
    Ok(())
}

use thiserror::Error;

/// Error codes mirrored verbatim by Kotlin `com.example.stickerme.native.NativeErrorCode`.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ErrorCode {
    IoError,
    DecodeError,
    EncodeError,
    InvalidDimensions,
    DurationExceeded,
    SizeLimitExceeded,
    ValidationError,
    InvalidArgument,
    PanicCaught,
}

impl ErrorCode {
    pub fn as_str(self) -> &'static str {
        match self {
            Self::IoError => "IO_ERROR",
            Self::DecodeError => "DECODE_ERROR",
            Self::EncodeError => "ENCODE_ERROR",
            Self::InvalidDimensions => "INVALID_DIMENSIONS",
            Self::DurationExceeded => "DURATION_EXCEEDED",
            Self::SizeLimitExceeded => "SIZE_LIMIT_EXCEEDED",
            Self::ValidationError => "VALIDATION_ERROR",
            Self::InvalidArgument => "INVALID_ARGUMENT",
            Self::PanicCaught => "PANIC_CAUGHT",
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct OutputMetrics {
    pub output_path: String,
    pub byte_size: u64,
    pub width: u32,
    pub height: u32,
    pub frame_count: u32,
    pub duration_ms: u64,
    pub is_animated: bool,
}

#[derive(Debug, Error)]
pub enum StickerError {
    #[error("IO error: {0}")]
    Io(String),
    #[error("Decode error: {0}")]
    Decode(String),
    #[error("Encode error: {0}")]
    Encode(String),
    #[error("Invalid dimensions: {0}")]
    InvalidDimensions(String),
    #[error("Duration exceeded: max_ms={max_ms}, actual_ms={actual_ms}")]
    DurationExceeded { max_ms: u64, actual_ms: u64 },
    #[error("Size limit exceeded: max_bytes={max_bytes}, actual_bytes={actual_bytes}")]
    SizeLimitExceeded { max_bytes: u64, actual_bytes: u64 },
    #[error("Validation error: {0}")]
    Validation(String),
    #[error("Invalid argument: {0}")]
    InvalidArgument(String),
    #[error("Unexpected panic caught at native boundary: {0}")]
    PanicCaught(String),
}

impl StickerError {
    pub fn code(&self) -> ErrorCode {
        match self {
            Self::Io(_) => ErrorCode::IoError,
            Self::Decode(_) => ErrorCode::DecodeError,
            Self::Encode(_) => ErrorCode::EncodeError,
            Self::InvalidDimensions(_) => ErrorCode::InvalidDimensions,
            Self::DurationExceeded { .. } => ErrorCode::DurationExceeded,
            Self::SizeLimitExceeded { .. } => ErrorCode::SizeLimitExceeded,
            Self::Validation(_) => ErrorCode::ValidationError,
            Self::InvalidArgument(_) => ErrorCode::InvalidArgument,
            Self::PanicCaught(_) => ErrorCode::PanicCaught,
        }
    }

    pub fn from_io(context: &str, err: std::io::Error) -> Self {
        Self::Io(format!("{context}: {err}"))
    }
}

pub type StickerResult<T> = Result<T, StickerError>;

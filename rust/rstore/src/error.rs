use thiserror::Error;

/// A failure in the store layer.
#[derive(Debug, Error)]
pub enum Error {
    #[error(transparent)]
    Backend(#[from] rusqlite::Error),

    /// The database directory could not be created.
    #[error("store directory: {0}")]
    Io(#[from] std::io::Error),

    /// An invalid query, e.g. an empty filter set.
    #[error("invalid query: {0}")]
    Query(&'static str),
}

pub type Result<T> = std::result::Result<T, Error>;

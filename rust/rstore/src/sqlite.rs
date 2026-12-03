use std::path::Path;

use rusqlite::{Connection, OptionalExtension, params};

use crate::error::Result;
use crate::table::StoreTable;

const SCHEMA_VERSION_TABLE: &str = "\
    CREATE TABLE IF NOT EXISTS schema_version (\
        table_name TEXT PRIMARY KEY,\
        version    TEXT NOT NULL\
    );";

/// SQLite connection that creates and migrates [`StoreTable`] tables.
pub struct Sqlite {
    conn: Connection,
}

impl Sqlite {
    /// Opens the database at `path` with foreign keys enforced, creating its parent directory if missing.
    pub fn new(path: impl AsRef<Path>) -> Result<Self> {
        let path = path.as_ref();
        // SQLite creates the file but not its directory, e.g. a data directory on a fresh device.
        if let Some(dir) = path.parent() {
            std::fs::create_dir_all(dir)?;
        }
        let conn = Connection::open(path)?;
        // Off by default in SQLite; ON DELETE CASCADE needs it.
        conn.execute_batch("PRAGMA foreign_keys = ON;")?;
        Ok(Self { conn })
    }

    /// Creates `T`'s table if missing, or migrates it to `T::get_table_version()`.
    pub fn init_table<T: StoreTable>(&self) -> Result<()> {
        let table = T::get_table_name();
        let target = T::get_table_version();

        self.conn.execute_batch(SCHEMA_VERSION_TABLE)?;
        self.conn.execute_batch(T::get_create_sql())?;

        let stored: Option<String> = self
            .conn
            .query_row(
                "SELECT version FROM schema_version WHERE table_name = ?1",
                params![table],
                |row| row.get(0),
            )
            .optional()?;

        match stored.as_deref() {
            Some(v) if v == target => {}
            // Version is recorded only after the migration succeeds, so a failed one retries next start.
            Some(v) => {
                tracing::info!("migrating table={table} version {v} -> {target}");
                self.conn.execute_batch(T::get_migration_sql())?;
                self.record_version(table, target)?;
            }
            // Fresh table, already at the current schema.
            None => self.record_version(table, target)?,
        }
        Ok(())
    }

    fn record_version(&self, table: &str, version: &str) -> Result<()> {
        self.conn.execute(
            "INSERT INTO schema_version (table_name, version) VALUES (?1, ?2) \
             ON CONFLICT(table_name) DO UPDATE SET version = excluded.version",
            params![table, version],
        )?;
        Ok(())
    }

    pub fn get_conn(&self) -> &Connection {
        &self.conn
    }
}

use rusqlite::Row;
use rusqlite::types::Value;

/// A type stored as one SQLite table: its schema, plus the queries [`crate::Store`] runs on it.
pub trait StoreTable: Sized {
    fn table_name() -> &'static str;

    /// The current schema, indexes included.
    fn create_sql() -> &'static str;

    /// Bumped whenever `create_sql` changes.
    fn table_version() -> &'static str;

    /// Upgrades an existing older table to `table_version`; `""` when there is nothing to migrate.
    fn migration_sql() -> &'static str;

    fn select_all_sql() -> &'static str;

    /// `select_all_sql`'s projection with `where_clause` spliced in.
    fn select_filtered_sql(where_clause: &str) -> String;

    /// `INSERT … ON CONFLICT(<pk>) DO UPDATE SET …`
    fn upsert_sql() -> &'static str;

    fn delete_sql(where_clause: &str) -> String {
        format!("DELETE FROM {} {where_clause}", Self::table_name())
    }

    fn from_row(row: &Row<'_>) -> rusqlite::Result<Self>;

    /// Values bound to `?1..?N` in `upsert_sql`.
    fn upsert_params(&self) -> Vec<Value>;
}

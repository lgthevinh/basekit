use rusqlite::Row;
use rusqlite::types::Value;

/// A type stored as one SQLite table: its schema, plus the queries [`crate::Store`] runs on it.
pub trait StoreTable: Sized {
    fn get_table_name() -> &'static str;

    /// The current schema, indexes included.
    fn get_create_sql() -> &'static str;

    /// Bumped whenever `get_create_sql` changes.
    fn get_table_version() -> &'static str;

    /// Upgrades an existing older table to `get_table_version`; `""` when there is nothing to migrate.
    fn get_migration_sql() -> &'static str;

    fn get_select_all_sql() -> &'static str;

    /// `get_select_all_sql`'s projection with `where_clause` spliced in.
    fn get_select_filtered_sql(where_clause: &str) -> String;

    /// `INSERT … ON CONFLICT(<pk>) DO UPDATE SET …`
    fn get_upsert_sql() -> &'static str;

    fn get_delete_sql(where_clause: &str) -> String {
        format!("DELETE FROM {} {where_clause}", Self::get_table_name())
    }

    fn parse_row(row: &Row<'_>) -> rusqlite::Result<Self>;

    /// Values bound to `?1..?N` in `get_upsert_sql`.
    fn get_upsert_params(&self) -> Vec<Value>;
}

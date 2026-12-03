# rstore

Generic SQLite persistence for Rust. A type implements `StoreTable` (its table name, schema,
version, migration and SQL), then is read, upserted and deleted through `Store`.

`rstore` is blocking, like SQLite itself. Async apps call it through `spawn_blocking` or a
dedicated thread, with the `Store` behind a `Mutex`.

## Install

```toml
[dependencies]
rstore = { git = "https://github.com/lgthevinh/basekit", tag = "rstore-v0.2.0" }
rusqlite = "0.39"   # StoreTable uses rusqlite's Row and Value
```

## StoreTable

| Method | Returns |
|---|---|
| `table_name()` | Table name |
| `create_sql()` | `CREATE TABLE IF NOT EXISTS …` for the current schema, indexes included |
| `table_version()` | Schema version; bump it whenever `create_sql` changes |
| `migration_sql()` | SQL that upgrades an older table to `table_version`; `""` if none |
| `select_all_sql()` | `SELECT …` of every row |
| `select_filtered_sql(where_clause)` | `select_all_sql` with a `WHERE` clause appended |
| `upsert_sql()` | `INSERT … ON CONFLICT(<pk>) DO UPDATE SET …` |
| `delete_sql(where_clause)` | `DELETE FROM <table> <where_clause>`; has a default |
| `from_row(row)` | One value built from a row |
| `upsert_params()` | Values bound to `?1..?N` in `upsert_sql` |

## Store

| Method | Does |
|---|---|
| `Store::new(path)` | Opens the database, creating its directory; enables foreign keys |
| `init::<T>()` | Creates `T`'s table, or migrates it to `T::table_version()` |
| `read_all::<T>()` | Every row of `T` |
| `read::<T>(filters)` | Rows matching all `filters` |
| `upsert(&item)` | Inserts or updates one row |
| `delete::<T>(filters)` | Deletes rows matching all `filters` |
| `clear::<T>()` | Deletes every row of `T` |
| `run_transaction(f)` | Runs `f` in a transaction: commits on `Ok`, rolls back on `Err` or panic |

`read` and `delete` reject an empty filter list, so a scoped call never becomes a full-table one.
`Filter::match_text(column, value)` builds one `column = value` predicate.

## Schema versions

`init` records each table's version in a `schema_version` table. When the stored version
differs from `table_version()`, it runs `migration_sql()` and then records the new version; a
failed migration is retried on the next start.

## Example

```rust
use rstore::{Filter, Store, StoreTable};
use rusqlite::Row;
use rusqlite::types::Value;

struct Note {
    id: String,
    text: String,
}

impl StoreTable for Note {
    fn table_name() -> &'static str { "notes" }
    fn create_sql() -> &'static str {
        "CREATE TABLE IF NOT EXISTS notes (id TEXT PRIMARY KEY, text TEXT NOT NULL);"
    }
    fn table_version() -> &'static str { "1" }
    fn migration_sql() -> &'static str { "" }
    fn select_all_sql() -> &'static str { "SELECT id, text FROM notes" }
    fn select_filtered_sql(where_clause: &str) -> String {
        format!("SELECT id, text FROM notes {where_clause}")
    }
    fn upsert_sql() -> &'static str {
        "INSERT INTO notes (id, text) VALUES (?1, ?2) \
         ON CONFLICT(id) DO UPDATE SET text = excluded.text"
    }
    fn from_row(row: &Row<'_>) -> rusqlite::Result<Self> {
        Ok(Self { id: row.get(0)?, text: row.get(1)? })
    }
    fn upsert_params(&self) -> Vec<Value> {
        vec![Value::Text(self.id.clone()), Value::Text(self.text.clone())]
    }
}

let store = Store::new("/var/lib/myapp/app.db")?;
store.init::<Note>()?;
store.upsert(&Note { id: "a".into(), text: "hello".into() })?;
let found: Vec<Note> = store.read(&[Filter::match_text("id", "a")])?;
```

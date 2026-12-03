//! Generic SQLite persistence: a type implements [`StoreTable`], then gets
//! read / upsert / delete through [`Store`].

mod error;
mod filter;
mod sqlite;
mod table;

use std::path::Path;

use rusqlite::ToSql;

pub use error::{Error, Result};
pub use filter::Filter;
pub use sqlite::Sqlite;
pub use table::StoreTable;

/// Generic CRUD over [`Sqlite`] for any [`StoreTable`].
pub struct Store {
    db: Sqlite,
}

impl Store {
    pub fn new(path: impl AsRef<Path>) -> Result<Self> {
        Ok(Self {
            db: Sqlite::new(path)?,
        })
    }

    pub fn init<T: StoreTable>(&self) -> Result<()> {
        self.db.init_table::<T>()
    }

    pub fn read_all<T: StoreTable>(&self) -> Result<Vec<T>> {
        let mut stmt = self.db.get_conn().prepare(T::get_select_all_sql())?;
        let rows = stmt.query_map([], T::parse_row)?;
        Ok(rows.collect::<rusqlite::Result<Vec<_>>>()?)
    }

    /// Rows matching all `filters`; an empty slice is rejected.
    pub fn read<T: StoreTable>(&self, filters: &[Filter]) -> Result<Vec<T>> {
        let sql = T::get_select_filtered_sql(&build_where_clause(filters)?);
        let mut stmt = self.db.get_conn().prepare(&sql)?;
        let rows = stmt.query_map(collect_filter_params(filters).as_slice(), T::parse_row)?;
        Ok(rows.collect::<rusqlite::Result<Vec<_>>>()?)
    }

    pub fn upsert<T: StoreTable>(&self, item: &T) -> Result<()> {
        self.db.get_conn().execute(
            T::get_upsert_sql(),
            rusqlite::params_from_iter(item.get_upsert_params()),
        )?;
        Ok(())
    }

    /// Runs `f` in a transaction: commits on `Ok`, rolls back on `Err` or panic.
    pub fn run_transaction(&self, f: impl FnOnce(&Self) -> Result<()>) -> Result<()> {
        // Unchecked because `f` writes through the same `&self` connection.
        let tx = self.db.get_conn().unchecked_transaction()?;
        f(self)?;
        tx.commit()?;
        Ok(())
    }

    /// Deletes every row of `T`'s table.
    pub fn clear<T: StoreTable>(&self) -> Result<()> {
        self.db
            .get_conn()
            .execute(&format!("DELETE FROM {}", T::get_table_name()), [])?;
        Ok(())
    }

    /// Deletes rows matching all `filters`; an empty slice is rejected.
    pub fn delete<T: StoreTable>(&self, filters: &[Filter]) -> Result<()> {
        let sql = T::get_delete_sql(&build_where_clause(filters)?);
        self.db
            .get_conn()
            .execute(&sql, collect_filter_params(filters).as_slice())?;
        Ok(())
    }
}

/// `[a, b]` → `WHERE a = ?1 AND b = ?2`.
fn build_where_clause(filters: &[Filter]) -> Result<String> {
    // An empty WHERE would turn a scoped read/delete into a full-table one.
    if filters.is_empty() {
        return Err(Error::Query("store filters cannot be empty"));
    }
    let predicates = filters
        .iter()
        .enumerate()
        .map(|(i, f)| format!("{} = ?{}", f.column, i + 1))
        .collect::<Vec<_>>()
        .join(" AND ");
    Ok(format!("WHERE {predicates}"))
}

fn collect_filter_params(filters: &[Filter]) -> Vec<&dyn ToSql> {
    filters.iter().map(|f| &f.value as &dyn ToSql).collect()
}

#[cfg(test)]
mod tests {
    use rusqlite::Row;
    use rusqlite::types::Value;

    use super::*;

    #[derive(Debug, PartialEq)]
    struct Note {
        id: String,
        text: String,
    }

    impl StoreTable for Note {
        fn get_table_name() -> &'static str {
            "notes"
        }
        fn get_create_sql() -> &'static str {
            "CREATE TABLE IF NOT EXISTS notes (id TEXT PRIMARY KEY, text TEXT NOT NULL);"
        }
        fn get_table_version() -> &'static str {
            "1"
        }
        fn get_migration_sql() -> &'static str {
            ""
        }
        fn get_select_all_sql() -> &'static str {
            "SELECT id, text FROM notes"
        }
        fn get_select_filtered_sql(where_clause: &str) -> String {
            format!("SELECT id, text FROM notes {where_clause}")
        }
        fn get_upsert_sql() -> &'static str {
            "INSERT INTO notes (id, text) VALUES (?1, ?2) \
             ON CONFLICT(id) DO UPDATE SET text = excluded.text"
        }
        fn parse_row(row: &Row<'_>) -> rusqlite::Result<Self> {
            Ok(Self {
                id: row.get(0)?,
                text: row.get(1)?,
            })
        }
        fn get_upsert_params(&self) -> Vec<Value> {
            vec![Value::Text(self.id.clone()), Value::Text(self.text.clone())]
        }
    }

    fn note(id: &str, text: &str) -> Note {
        Note {
            id: id.into(),
            text: text.into(),
        }
    }

    #[test]
    fn upsert_read_delete_roundtrip() {
        let store = Store::new(":memory:").unwrap();
        store.init::<Note>().unwrap();

        store.upsert(&note("a", "one")).unwrap();
        store.upsert(&note("b", "two")).unwrap();
        store.upsert(&note("a", "uno")).unwrap();

        let found: Vec<Note> = store.read(&[Filter::match_text("id", "a")]).unwrap();
        assert_eq!(found, vec![note("a", "uno")]);

        store
            .delete::<Note>(&[Filter::match_text("id", "a")])
            .unwrap();
        assert_eq!(store.read_all::<Note>().unwrap(), vec![note("b", "two")]);
    }

    #[test]
    fn empty_filters_are_rejected() {
        let store = Store::new(":memory:").unwrap();
        store.init::<Note>().unwrap();
        assert!(store.read::<Note>(&[]).is_err());
        assert!(store.delete::<Note>(&[]).is_err());
    }
}

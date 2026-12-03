use rusqlite::types::Value;

/// One `column = value` predicate; a slice becomes `WHERE c1 = ?1 AND c2 = ?2 …`.
#[derive(Debug, Clone, PartialEq)]
pub struct Filter {
    pub column: &'static str,
    pub value: Value,
}

impl Filter {
    pub fn match_text(column: &'static str, value: impl Into<String>) -> Self {
        Self {
            column,
            value: Value::Text(value.into()),
        }
    }
}

# Base Platform JVM

## DAO

Two DAO implementations are provided: `DaoSqlite` for structured relational data and `DaoFile` for flat JSON file storage.

---

## DaoSqlite

SQLite-backed DAO with connection pooling (HikariCP), WAL mode, reflection-based mapping, and versioned schema migration.

### Setup

#### 1. Annotate your entity

```java
@DaoTable(name = "users", version = 1)
public class User {

    @DaoColumn(name = "id", primaryKey = true, autoIncrement = true, nullable = false)
    public int id;

    @DaoColumn(name = "username", nullable = false, unique = true)
    public String username;

    @DaoColumn(name = "email")
    public String email;

    @DaoColumn(name = "active", defaultValue = "1")
    public boolean active;

    // DaoSqlite requires a public no-arg constructor
    public User() {}
}
```

**`@DaoTable` attributes**

| Attribute | Type | Default | Description |
|---|---|---|---|
| `name` | `String` | — | Table name in SQLite |
| `version` | `int` | `1` | Schema version — increment when entity fields change |

**`@DaoColumn` attributes**

| Attribute | Type | Default | Description |
|---|---|---|---|
| `name` | `String` | `""` (field name) | Column name in SQLite |
| `primaryKey` | `boolean` | `false` | Mark as PRIMARY KEY |
| `nullable` | `boolean` | `true` | Add NOT NULL constraint when `false` |
| `autoIncrement` | `boolean` | `false` | Add AUTOINCREMENT |
| `unique` | `boolean` | `false` | Add UNIQUE constraint |
| `defaultValue` | `String` | `""` | SQL DEFAULT value |

**Java → SQLite type mapping**

| Java type | SQLite type |
|---|---|
| `String` | TEXT |
| `int` / `Integer` | INTEGER |
| `boolean` / `Boolean` | INTEGER (0/1) |
| `double` / `Double` | REAL |
| anything else | BLOB |

---

#### 2. Create and initialise

```java
DaoSqlite dao = new DaoSqlite("/path/to/app.db");

// No migrations — version 1 assumed for all entities
dao.initDao(new Class[]{ User.class });
```

Call `initDao` once at startup. It:
- Creates any missing tables (`CREATE TABLE IF NOT EXISTS`)
- Creates the internal `_schema_versions` meta-table
- Runs any pending migrations in order
- Enables WAL mode automatically on construction

---

### Write operations

All write methods throw `DaoTransactionException` on failure. No return value — success means no exception was thrown.

```java
// Insert or replace by primary key
dao.insertOrUpdate(user);

// Insert or replace with explicit class (useful for subclasses)
dao.insertOrUpdate(User.class, user);

// Insert multiple records — throws on first failure
dao.insertBatch(new User[]{ user1, user2, user3 });

// Delete by primary key value
dao.delete(User.class, 42);

// Delete by the entity's own primary key field(s)
dao.delete(user);

// Delete by any column
dao.deleteByColumn(User.class, "username", "alice");

// Delete all rows
dao.deleteAll(User.class);
```

---

### Read operations

All read methods return an empty array (never `null`) when no rows match. Throw `DaoQueryException` on failure.

```java
// All rows
User[] users = dao.readAll(User.class);

// Single column match
User[] active = dao.query(User.class, "active", "1");

// Multiple column match (AND)
User[] result = dao.query(User.class,
    new String[]{ "active", "email" },
    new String[]{ "1", "alice@example.com" }
);

// Raw SQL query, mapped to entity
User[] admins = dao.query(User.class,
    "SELECT * FROM users WHERE role = 'admin' ORDER BY id DESC LIMIT 10"
);

// Raw SQL query, returned as Map array (no entity mapping)
Map[] rows = dao.queryRaw("SELECT id, username FROM users WHERE active = 1");
for (Map row : rows) {
    System.out.println(row.get("username"));
}
```

---

### Schema migration

Increment `@DaoTable(version = N)` and supply a `Migration` for each version step.

```java
@DaoTable(name = "users", version = 2)
public class User {
    @DaoColumn(name = "id", primaryKey = true, autoIncrement = true, nullable = false)
    public int id;

    @DaoColumn(name = "username", nullable = false, unique = true)
    public String username;

    @DaoColumn(name = "age")   // added in v2
    public int age;

    public User() {}
}
```

```java
dao.initDao(
    new Class[]{ User.class },
    new Migration(1, 2) {
        @Override
        public void migrate(MigrationContext ctx) {
            ctx.execSQL("ALTER TABLE users ADD COLUMN age INTEGER DEFAULT 0");
        }
    }
);
```

**Migration rules**

- Each `Migration(from, to)` covers one version step (e.g. 1→2, 2→3)
- Steps are chained automatically in order — migrating from 1 to 3 runs `1→2` then `2→3`
- All steps for a table run inside a single transaction — failure rolls back the entire migration
- Downgrade (stored version > `@DaoTable.version`) throws `DaoMigrationException`
- A gap in the chain (e.g. missing `2→3`) throws `DaoMigrationException` before any SQL runs
- Version is stored per-table in `_schema_versions`, not globally

---

### Exception hierarchy

All exceptions extend `DaoException` (unchecked — no `throws` declaration required).

| Exception | Thrown by |
|---|---|
| `DaoException` | Base — `initDao`, connection failures, table creation |
| `DaoTransactionException` | `insertOrUpdate`, `insertBatch`, `delete*` |
| `DaoQueryException` | `readAll`, `query*`, `queryRaw` |
| `DaoMigrationException` | `initDao` when migration chain is invalid or a step fails |

```java
try {
    dao.insertOrUpdate(user);
} catch (DaoTransactionException e) {
    // constraint violation, connection lost, etc.
}

// Or catch the base type for all DAO errors
try {
    dao.initDao(new Class[]{ User.class });
} catch (DaoException e) {
    // any DAO failure
}
```

---

### Lifecycle

```java
// Construction enables WAL mode automatically
DaoSqlite dao = new DaoSqlite("/path/to/app.db");

// Close the connection pool explicitly when done
dao.close();
```

When used inside a `Service`, `shutdown()` is called automatically via a JVM shutdown hook registered in `Service.init()` — call `dao.close()` inside your `shutdown()` override and the pool will be closed on `SIGTERM`, `Ctrl+C`, or `System.exit()`.

```java
@Override
public void shutdown() {
    dao.close();
    super.shutdown();
}
```

---

## DaoFile

Simple file-based storage for text and JSON content. Writes are atomic — a temp file is written first then moved into place, so a crash mid-write never corrupts the target file.

### Setup

```java
DaoFile daoFile = new DaoFile("/path/to/data/dir");
```

The `rootPath` is the base directory. All file paths passed to read/write are resolved relative to it.

### Read

```java
// Returns file content as a String, or null if the file does not exist
String json = daoFile.readFile("settings/config.json");

if (json != null) {
    // parse json...
}
```

### Write

```java
// Write any text file with an explicit extension
daoFile.writeFile("settings/config.properties", content, "properties");

// Convenience method for JSON files
daoFile.writeJsonFile("settings/config.json", json);
```

Both methods:
- Create parent directories automatically if they do not exist
- Write to a temp file in the same directory first
- Atomically move the temp file to the target path (`ATOMIC_MOVE + REPLACE_EXISTING`)
- Delete the temp file on failure and rethrow the exception
- Throw `IOException` on any I/O error

### Change root path at runtime

```java
daoFile.setRootPath("/new/data/dir");
String value = daoFile.getRootPath(); // "/new/data/dir"
```

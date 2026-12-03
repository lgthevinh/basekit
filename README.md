# basekit

Lightweight base libraries for building applications with persistent storage, in Java and Rust.

| Path | Contents |
|---|---|
| `java/` | Java 11 library (Gradle): service lifecycle, annotation-driven DAO, caching, logging and preferences |
| `rust/` | Rust crates (Cargo workspace): `rstore`, generic SQLite persistence |
| `docs/` | Detailed docs |

## Table of Contents

- [Java](#java)
  - [Modules](#modules)
  - [Requirements](#requirements)
  - [Build](#build)
  - [Usage](#usage)
  - [Runtime Directory](#runtime-directory)
- [Rust](#rust)
  - [rstore](#rstore)

## Java

### Modules

| Module | Package | Description |
|---|---|---|
| `base-core` | `basekit` | Interfaces, annotations and the `Service` base class. No runtime dependencies. |
| `base-platform-jvm` | `basekit.platform.jvm` | Standard JVM implementations: `DaoSqlite`, `DaoFile`, `LRUCache`, `LFUCache`, `ILogImpl`, `PropertiesPreferences`. |
| `base-ai` | `basekit.ai` | Vector similarity search on SQLite (`DaoVectorSqlite`) with bundled native extensions. |

Dependency chain: `base-core` → `base-platform-jvm` → `base-ai`.

### Requirements

- Java 11+
- Gradle wrapper included

### Build

```bash
cd java
./gradlew build                      # all modules
./gradlew :base-platform-jvm:build   # single module
```

Jars are written to `java/<module>/build/libs/<module>.jar`.

### Usage

#### Service

```java
public class MyApp extends Service {
    public MyApp() {
        super("myapp");
    }

    @Override
    protected void onServiceInit() {
        // wire up DAO, load config, etc.
    }
}

MyApp app = new MyApp();
app.init();
// ...
app.shutdown();
```

#### DAO

```java
@DaoTable(name = "users", version = 1)
public class User {
    @DaoColumn(name = "id", primaryKey = true, autoIncrement = true)
    public int id;

    @DaoColumn(name = "username", nullable = false, unique = true)
    public String username;

    public User() {}
}

DaoSqlite dao = new DaoSqlite("/path/to/app.db");
dao.initDao(new Class[]{ User.class });
dao.insertOrUpdate(user);
User[] users = dao.readAll(User.class);
```

See [`docs/base-platform-jvm.md`](docs/base-platform-jvm.md) for migrations and `DaoFile`.

#### Preferences

```java
app.setPreferencesFactory(PropertiesPreferences::new); // before init()
app.init();

Preferences prefs = app.getPreferences();
prefs.put("theme", "dark");
String theme = prefs.getString("theme", "light");
```

### Runtime Directory

`Service.init()` creates:

```
~/.basekit/<appDirName>/
    ├── config.properties
    └── application.log
```

## Rust

```bash
cd rust
cargo build
cargo test
```

### rstore

Generic SQLite persistence. Implement `StoreTable` for a type (its table name, schema, version,
migration and SQL), then read, upsert and delete it through `Store`. Blocking: async apps wrap
calls in `spawn_blocking` or a dedicated thread.

```toml
[dependencies]
rstore = { git = "https://github.com/lgthevinh/basekit", tag = "rstore-v0.1.0" }
```

```rust
let store = rstore::Store::new("/var/lib/myapp/app.db")?;
store.init::<Device>()?;
store.upsert(&device)?;
let found: Vec<Device> = store.read(&[rstore::Filter::match_text("id", "a1")])?;
```

## License

[Apache-2.0](LICENSE)

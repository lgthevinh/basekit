# ApplicationBase

A lightweight Java 11 library for building applications with persistent storage: service lifecycle, annotation-driven DAO, caching, logging and preferences.

## Table of Contents

- [Modules](#modules)
- [Requirements](#requirements)
- [Build](#build)
- [Usage](#usage)
  - [Service](#service)
  - [DAO](#dao)
  - [Preferences](#preferences)
- [Runtime Directory](#runtime-directory)

## Modules

| Module | Package | Description |
|---|---|---|
| `base-core` | `agp.base` | Interfaces, annotations and the `Service` base class. No runtime dependencies. |
| `base-platform-jvm` | `agp.base.platform.jvm` | Standard JVM implementations: `DaoSqlite`, `DaoFile`, `LRUCache`, `LFUCache`, `ILogImpl`, `PropertiesPreferences`. |
| `base-ai` | `agp.base.ai` | Vector similarity search on SQLite (`DaoVectorSqlite`) with bundled native extensions. |

Dependency chain: `base-core` → `base-platform-jvm` → `base-ai`.

## Requirements

- Java 11+
- Gradle wrapper included

## Build

```bash
./gradlew build                      # all modules
./gradlew :base-platform-jvm:build   # single module
```

Jars are written to `<module>/build/libs/<module>.jar`.

## Usage

### Service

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

### DAO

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

See [`base-platform-jvm/README.md`](base-platform-jvm/README.md) for migrations and `DaoFile`.

### Preferences

```java
app.setPreferencesFactory(PropertiesPreferences::new); // before init()
app.init();

Preferences prefs = app.getPreferences();
prefs.put("theme", "dark");
String theme = prefs.getString("theme", "light");
```

## Runtime Directory

`Service.init()` creates:

```
~/.agp/<appDirName>/
    ├── config.properties
    └── application.log
```

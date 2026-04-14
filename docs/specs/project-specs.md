# ApplicationBase — Project Specs

> **Organization:** org.thingai
> **Repository:** https://github.com/lgthevinh/applicationbase.git
> **Last Updated:** 2026-04-14

---

## Project Overview

**ApplicationBase** is a lightweight, extensible Java framework that serves as a foundational layer for building desktop applications with persistent data storage. It is **not a standalone application** — it is designed to be integrated as a library dependency.

### Goals

- Provide a clean, annotation-driven ORM-like DAO layer for multiple database backends
- Abstract away lifecycle management, logging, and configuration boilerplate
- Deliver production-grade performance through proven libraries (HikariCP, Log4j 2)
- Stay lightweight and easy to extend without pulling in a full JPA/Spring stack

### Scope

| In Scope | Out of Scope |
|---|---|
| SQLite & file-based persistence | Web server / HTTP APIs |
| CRUD and raw query operations | Frontend / UI layer |
| Service lifecycle management | Cloud / microservices deployment |
| LRU in-memory caching | Full ORM (relationships, lazy loading) |
| Structured logging | Authentication & authorization |

---

## Technology Stack

| Layer | Technology | Version |
|---|---|---|
| Language | Java | 11+ |
| Build System | Gradle (Kotlin DSL) | 8.13 (root), 9.0.0 (desktop) |
| Database | SQLite via JDBC | 3.43.2.0 |
| Connection Pool | HikariCP | 5.1.0 |
| JSON | Jackson (core, databind, annotations) | 2.17.2 |
| Logging API | SLF4J | 2.0.9 |
| Logging Impl | Apache Log4j 2 | 2.24.3 |
| Obfuscation | ProGuard | 7.8.1 |
| Testing | JUnit 5 (Jupiter) | 5.10.0 |

---

## Architecture

Two Gradle modules with a clear separation of concerns:

```
applicationbase/                        ← Root module (core abstractions)
│
├── src/main/java/org/thingai/base/
│   ├── Service.java                    ← Service lifecycle base class
│   ├── cache/
│   │   └── LRUCache.java              ← LRU cache implementation
│   ├── dao/
│   │   ├── Dao.java                   ← DAO interface (multi-backend contract)
│   │   └── annotations/
│   │       ├── DaoTable.java          ← Maps class to DB table
│   │       ├── DaoColumn.java         ← Maps field to DB column
│   │       └── DaoIgnore.java         ← Exclude field from mapping (deprecated)
│   └── log/
│       └── ILog.java                  ← Static logging utility
│
desktopplatform/                        ← Platform module (concrete implementations)
│
└── src/main/java/org/thingai/platform/dao/
    ├── DaoSqlite.java                  ← SQLite-backed DAO implementation
    └── DaoFile.java                    ← File-backed DAO implementation
```

### Design Patterns

| Pattern | Where Used | Purpose |
|---|---|---|
| DAO (Data Access Object) | `Dao` interface + `DaoSqlite`, `DaoFile` | Decouple business logic from persistence |
| Annotation-Driven Mapping | `@DaoTable`, `@DaoColumn` | Reduce boilerplate, enable reflection-based ORM |
| Template Method | `Service.onServiceInit()` | Let subclasses customize initialization |
| Cache-aside | `LRUCache` | Improve read performance with bounded memory |
| Singleton-friendly Service | `Service` class | Structured application entry point |

### Module Responsibilities

| Module | Package | Role |
|---|---|---|
| `applicationbase` | `org.thingai.base` | All abstract definitions, interfaces, utilities. Zero runtime dependencies. |
| `desktopplatform` | `org.thingai.platform.dao` | Concrete DAO implementations. Depends on `applicationbase.jar`. |

---

## Build & Development

### Prerequisites

- Java 11+
- Gradle wrapper included (no separate install needed)

### Build Commands

```bash
# Build root module first (produces applicationbase.jar)
./gradlew build

# Build with ProGuard obfuscation
./gradlew proguard

# Build desktop platform (depends on root module JAR being present)
cd desktopplatform
./gradlew build
```

### Output Artifacts

| Artifact | Path | Purpose |
|---|---|---|
| Core library | `build/libs/applicationbase.jar` | Local dependency for desktopplatform |
| Obfuscated core | `build/libs/applicationbase-obfuscated.jar` | Distribution artifact |
| Desktop platform | `desktopplatform/build/libs/desktopplatform.jar` | Final distributable |

### Build Order (Dependency Chain)

```
applicationbase  →  applicationbase.jar
                          │
                          ▼
                  desktopplatform  →  desktopplatform.jar
```

### Entry Points

This framework has **no `main()` entry point** — it is a library. The intended entry point for consumer applications is:

```java
// 1. Extend Service
public class MyApp extends Service {
    @Override
    protected void onServiceInit() {
        // wire up DAO, load config, etc.
    }
}

// 2. Bootstrap
public static void main(String[] args) {
    MyApp app = new MyApp();
    app.init();      // sets up ~/.thingai/{appDirName}/, calls onServiceInit()
    // ...
    app.shutdown();
}
```

### App Directory (Runtime)

On `Service.init()`, the framework auto-creates:

```
~/.thingai/{appDirName}/
    ├── config.properties
    └── application.log
```

---

## Further Reference

| Topic | File |
|---|---|
| Full public API (Dao, Service, LRUCache, ILog) | [`api-reference.md`](../technical/api-reference.md) |
| Data modeling & annotations | [`data-modeling.md`](../technical/data-modeling.md) |
| Dependencies, configuration & testing | [`dependencies-config.md`](../technical/dependencies-config.md) |

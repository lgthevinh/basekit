# ApplicationBase — Project Specs

> **Organization:** org.thingai
> **Repository:** https://github.com/lgthevinh/applicationbase.git
> **Last Updated:** 2026-04-17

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

Three Gradle modules with a clear separation of concerns:

```
applicationbase/                        ← Root module (core abstractions, pkg: org.thingai.base)
│
├── src/main/java/org/thingai/base/
│   ├── Service.java                    ← Service lifecycle base class
│   ├── cache/
│   │   ├── Cache.java                  ← Cache interface
│   │   ├── AbstractCache.java          ← Shared cache behavior
│   │   ├── EvictionCause.java
│   │   └── EvictionListener.java
│   ├── dao/
│   │   ├── Dao.java                    ← DAO interface (multi-backend contract)
│   │   ├── Migration.java              ← Schema migration step
│   │   ├── MigrationContext.java       ← Context passed to migrations
│   │   ├── annotations/
│   │   │   ├── DaoTable.java           ← Maps class to DB table
│   │   │   └── DaoColumn.java          ← Maps field to DB column
│   │   └── exceptions/
│   │       ├── DaoException.java
│   │       ├── DaoQueryException.java
│   │       ├── DaoTransactionException.java
│   │       └── DaoMigrationException.java
│   ├── log/
│   │   └── ILog.java                   ← Static logging utility
│   └── utils/
│       └── ArrayUtils.java
│
edgeplatform/                           ← Edge/desktop platform (pkg: org.thingai.platform)
│
└── src/main/java/org/thingai/platforn/
    ├── cache/
    │   ├── LRUCache.java               ← LRU cache implementation
    │   └── LFUCache.java               ← LFU cache implementation
    ├── dao/
    │   ├── DaoSqlite.java              ← SQLite-backed DAO
    │   └── DaoFile.java                ← File-backed DAO
    └── log/
        └── ILogImpl.java               ← SLF4J-backed logger impl
│
aisdk/                                  ← AI extensions (pkg: org.thingai.sdk.ai)
│
└── src/main/java/org/thingai/sdk/ai/vector/
    ├── dao/
    │   ├── DaoEmbedding.java           ← Embedding entity
    │   └── DaoVectorSqlite.java        ← Vector-capable SQLite DAO
    └── define/
        └── DistanceMetric.java
```

> ⚠️ The platform package is spelled `org.thingai.platform` (typo preserved across the codebase). Do **not** "fix" it — external consumers import from this name.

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
| `applicationbase` | `org.thingai.base` | All abstract definitions, interfaces, utilities. Zero runtime dependencies (JUnit only in tests). |
| `edgeplatform` | `org.thingai.platform` | Concrete DAO / cache / log implementations. Depends on `applicationbase.jar`, HikariCP, SQLite JDBC, SLF4J, Gson. |
| `aisdk` | `org.thingai.sdk.ai` | AI / vector extensions. Depends on `applicationbase.jar` and `edgeplatform.jar`. |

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

# Build edge platform (depends on root module JAR being present)
cd edgeplatform
./gradlew build

# Build AI SDK (depends on both root and edgeplatform JARs)
cd aisdk
./gradlew build
```

### Output Artifacts

| Artifact | Path | Purpose |
|---|---|---|
| Core library | `build/libs/applicationbase.jar` | Local dependency for edgeplatform & aisdk |
| Obfuscated core | `build/libs/applicationbase-obfuscated.jar` | Distribution artifact |
| Edge platform | `edgeplatform/build/libs/edgeplatform.jar` | Platform distributable (used by aisdk) |
| AI SDK | `aisdk/build/libs/aisdk.jar` | AI/vector extension distributable |

### Build Order (Dependency Chain)

```
applicationbase  →  applicationbase.jar
                          │
                          ▼
                  edgeplatform   →  edgeplatform.jar
                          │
                          ▼
                       aisdk      →  aisdk.jar
```

> ⚠️ **Flat-file JAR linkage, not a composite build.** `edgeplatform` and `aisdk` declare `implementation(files("../build/libs/applicationbase.jar"))` — they will fail to compile until the upstream `build` task has actually produced the JAR. Always run `./gradlew build` at the root first when starting clean.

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
| AI agent behavioral guardrails | [`ai-guidences.md`](./ai-guidences.md) |

---

## AI Agent Instructions

This section is the authoritative working guide for AI coding agents (Claude Code, Cursor, Copilot agents, etc.) operating on this repository. Behavioral guardrails in [`ai-guidences.md`](./ai-guidences.md) take precedence; this section covers *how* to make changes once you are authorized to do so.

### Prime directives

1. **Do not research or implement unless explicitly asked.** Default mode is answering questions and proposing approaches. See `ai-guidences.md`.
2. **Ask for clarification** on ambiguous requests — never guess requirements.
3. **Respect module boundaries.** Core abstractions live in `applicationbase` (zero runtime deps); concrete implementations live in `edgeplatform` / `aisdk`. Do not leak SQLite/HikariCP/SLF4J imports into `org.thingai.base.*`.
4. **Preserve the `org.thingai.platform` spelling.** It is not a typo to fix; it is the published package name.
5. **Never add a `main()` to this project.** It is a library, consumed by downstream apps.

### Where new code belongs

| Change type | Target module | Target package |
|---|---|---|
| New abstract interface or annotation | `applicationbase` | `org.thingai.base.<area>` |
| New exception type for DAO | `applicationbase` | `org.thingai.base.dao.exceptions` |
| New DAO backend (e.g. Postgres) | `edgeplatform` | `org.thingai.platform.dao` |
| New cache strategy | `edgeplatform` | `org.thingai.platform.cache` |
| Vector / embedding / AI feature | `aisdk` | `org.thingai.sdk.ai.*` |
| New migration step for a schema change | consumer code (not this repo) | use `Migration` + `MigrationContext` |

**Rule of thumb:** if the change adds a runtime dependency, it cannot go in `applicationbase`.

### Code conventions

- **Java 11**, 4-space indentation, braces on same line (K&R).
- Package-private by default; expose via `public` only when required by the API contract.
- Reflection caches (e.g. `TABLE_NAME_CACHE`, `FIELDS_CACHE` in `DaoSqlite`) use `ConcurrentHashMap<Class<?>, …>`. Follow the same pattern for any new reflection-heavy code.
- Logging: use `org.thingai.base.log.ILog` with a `private static final String TAG = "ClassName";` at the top of each class that logs. Do not call SLF4J directly from `applicationbase` code.
- Exceptions thrown by DAO implementations must be subclasses of `DaoException` (`DaoQueryException`, `DaoTransactionException`, `DaoMigrationException`). Do not leak raw `SQLException`.
- Public API: keep the `Dao` interface stable. Adding methods is a breaking change for every external implementer — discuss before doing it.

### `Service` lifecycle contract

- Extend `Service`, pass a non-empty name to `super(name)`.
- Setters (`setVersion`, `setAppDirName`, `setConfigFile`, `setLogFile`) must be called **before** `init()` — they throw `IllegalStateException` afterwards.
- Override `onServiceInit()` for startup; override `onServiceShutdown()` for cleanup. A JVM shutdown hook is registered automatically.
- `init()` auto-creates `~/.thingai/{appDirName}/{config.properties, application.log}` — do not duplicate this logic.

### DAO / entity conventions

- Annotate entity classes with `@DaoTable(name = "…", version = N)` and each persisted field with `@DaoColumn(...)`.
- Transient fields (not marked `@DaoColumn`) are ignored; do **not** use the deprecated `@DaoIgnore`.
- For schema evolution, bump `@DaoTable.version` and register a `Migration` via `initDao(Class[], Migration...)`.
- Never call `queryRaw(...)` from `applicationbase` code — it is consumer-facing escape hatch only.

### Testing

- JUnit 5 (Jupiter) via `org.junit:junit-bom:5.10.0` in every module.
- Test sources go under `<module>/src/test/java/...` mirroring the main package layout. (No test sources currently exist — when adding the first tests, create the directory and follow this layout.)
- Run: `./gradlew test` from the module root. For a single module: `./gradlew :edgeplatform:test`.
- DAO tests that need a SQLite file should write into a `@TempDir` — never into the user's `~/.thingai` directory.

### Build gotchas (read before editing Gradle files)

- The three modules are **independent Gradle builds** glued together by flat JAR references, not a Gradle composite/multi-project build. Each has its own `settings.gradle.kts`.
- If `edgeplatform` or `aisdk` fails with `Could not find applicationbase.jar`, you forgot to run `./gradlew build` at the root first.
- Do **not** promote to a multi-project build without explicit user approval — downstream consumers depend on the current flat-JAR shape.
- `group` coordinates: `org.thingai` (root), `org.thingai.platform` (edgeplatform — note: no typo here, only the Java package has the `platforn` spelling), `org.thingai.base.ai` (aisdk).
- ProGuard: `./gradlew proguard` at the root; rules in `proguard-rules.pro`.

### Docs workflow

- Specs (`docs/specs/`): what the project is, scope, agent guidance. Update here when scope or module layout changes.
- Technical (`docs/technical/`): API reference, data modeling, dependency/config details. Update here when public APIs or annotations change.
- When you add a new public type in `applicationbase`, update `api-reference.md` in the same change.
- When modifying this file, bump the `Last Updated` date at the top.

### Commit / PR etiquette for agents

- One logical change per commit; never mix a refactor with a feature.
- Commit messages: imperative mood, short subject (≤ 72 chars), body explains *why*.
- Do not commit generated `build/` output, IDE files, or `~/.thingai` artifacts.
- Never force-push or rewrite shared branches without explicit instruction.

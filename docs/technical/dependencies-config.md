# Dependencies, Configuration & Testing

---

## Dependencies

### Root Module — `applicationbase`

No runtime dependencies. Test only.

| Scope | Dependency | Version |
|---|---|---|
| `testImplementation` | `org.junit:junit-bom` (BOM) | 5.10.0 |
| `testImplementation` | `org.junit.jupiter:junit-jupiter` | (via BOM) |

### Desktop Platform Module — `desktopplatform`

| Scope | Dependency | Version | Purpose |
|---|---|---|---|
| `implementation` | `applicationbase.jar` (local file) | — | Core framework |
| `implementation` | `org.xerial:sqlite-jdbc` | 3.43.2.0 | SQLite JDBC driver |
| `implementation` | `com.zaxxer:HikariCP` | 5.1.0 | DB connection pooling |
| `implementation` | `org.slf4j:slf4j-api` | 2.0.9 | Logging facade |
| `implementation` | `com.fasterxml.jackson.core:jackson-core` | 2.17.2 | JSON streaming |
| `implementation` | `com.fasterxml.jackson.core:jackson-databind` | 2.17.2 | JSON object mapping |
| `implementation` | `com.fasterxml.jackson.core:jackson-annotations` | 2.17.2 | JSON annotations |
| `implementation` | `org.apache.logging.log4j:log4j-core` | 2.24.3 | Log4j 2 implementation |
| `classpath` | `com.guardsquare:proguard-gradle` | 7.8.1 | Code obfuscation |
| `testImplementation` | `org.junit:junit-bom` (BOM) | 5.10.0 | Testing |
| `testImplementation` | `org.junit.jupiter:junit-jupiter` | (via BOM) | Testing |
| `testRuntimeOnly` | `org.junit.platform:junit-platform-launcher` | (via BOM) | Test runner |

---

## Configuration

### Application Directory (Runtime)

`Service.init()` creates the following under the OS home directory:

```
~/.thingai/{appDirName}/
    ├── config.properties    ← auto-created on first run
    └── application.log      ← auto-created on first run
```

### Service Properties

| Property | Default | Description |
|---|---|---|
| `name` | *(required)* | Human-readable service name |
| `version` | `"1.0.0"` | Application version string |
| `appDirName` | same as `name` | Directory name under `~/.thingai/` |
| `configFile` | `"config.properties"` | Config filename |
| `logFile` | `"application.log"` | Log filename |

### Logging

```java
ILog.ENABLE_LOGGING = true;   // Master on/off switch
ILog.logLevel = 1;            // 1=DEBUG  2=INFO  3=WARN  4=ERROR
```

### HikariCP Pool (SQLite)

| Setting | Value |
|---|---|
| Maximum pool size | 10 |
| Connection timeout | 30,000 ms |
| Idle timeout | 600,000 ms (10 min) |
| Max connection lifetime | 1,800,000 ms (30 min) |

### ProGuard

| Setting | Value |
|---|---|
| Input | `build/libs/applicationbase.jar` |
| Output | `build/libs/applicationbase-obfuscated.jar` |
| Flags | `dontwarn`, `dontoptimize`, `dontpreverify` |
| Kept | all `public static void main(String[])` methods |

---

## Testing

### Framework

JUnit 5 (Jupiter) with `useJUnitPlatform()` configured in both modules.

### Current State

Testing infrastructure is configured; **no test cases have been written yet.** Source roots exist at `src/test/java/` in both modules.

### Recommended Coverage

| Area | Test Type | Priority |
|---|---|---|
| `DaoSqlite` — full CRUD | Integration (in-memory SQLite) | High |
| `DaoFile` — read/write round-trip | Integration (temp dir) | High |
| `LRUCache` — eviction, capacity limits | Unit | High |
| `ILog` — level filtering, enable flag | Unit | Medium |
| `Service` — init/shutdown, dir creation | Unit (mocked FS) | Medium |
| Annotation reflection logic | Unit | Medium |

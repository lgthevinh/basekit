# basekit

Lightweight base libraries for building applications with persistent storage, in Java and Rust.

| Path | Contents |
|---|---|
| `java/` | Java 11 library (Gradle): service lifecycle, annotation-driven DAO, caching, logging and preferences |
| `rust/` | Rust crates (Cargo workspace): `rstore`, generic SQLite persistence |
| `docs/` | Docs |

## Build

```bash
cd java && ./gradlew build   # Java 11+
cd rust && cargo test
```

## Docs

- [docs/java.md](docs/java.md) — Java modules, build and usage
- [docs/base-platform-jvm.md](docs/base-platform-jvm.md) — `DaoSqlite`, migrations and `DaoFile`
- [docs/rstore.md](docs/rstore.md) — `rstore`: `StoreTable`, `Store` and schema versions

## License

[Apache-2.0](LICENSE)

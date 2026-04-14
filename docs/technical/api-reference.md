# API Reference

> Public API surface of the `applicationbase` core module.

---

## `Dao` Interface

`org.thingai.base.dao.Dao`

The central contract for all persistence backends.

```java
public interface Dao {
    // Backend type constants
    String SQLITE       = "sqlite";
    String MYSQL        = "mysql";
    String POSTGRESQL   = "postgresql";
    String MONGODB      = "mongodb";
    String IN_MEMORY    = "in_memory";
    String FILE         = "file";

    // Schema initialization — call once at startup with all entity classes
    void initDao(Class[] classes);

    // Read
    <T> T[] readAll(Class<T> clazz);

    // Write
    <T> void insertOrUpdate(T t);
    <T> void insertOrUpdate(Class<T> clazz, T t);
    <T> void insertBatch(T[] t);

    // Delete
    <T, K> void delete(Class<T> clazz, K id);
    <T> void delete(T t);
    <T> void deleteByColumn(Class<T> clazz, String column, String value);
    <T> void deleteAll(Class<T> clazz);

    // Query
    <T> T[] query(Class<T> clazz, String column, String value);
    <T> T[] query(Class<T> clazz, String[] columns, String[] values);
    <T> T[] query(Class<T> clazz, String rawQuery);

    // Raw SQL
    Map<String, Object>[] queryRaw(String query);
}
```

### SQLite Implementation Notes (`DaoSqlite`)

- Constructor takes the database file path as a `String`
- HikariCP pool: max 10 connections, 30 s timeout, 10 min idle, 30 min max lifetime
- Java → SQLite type mapping:

| Java Type | SQLite Type |
|---|---|
| `String` | `TEXT` |
| `int` / `Integer` | `INTEGER` |
| `boolean` / `Boolean` | `INTEGER` (1 / 0) |
| `double` / `Double` | `REAL` |
| Other | `BLOB` |

---

## `Service` (Abstract Class)

`org.thingai.base.Service`

Base class for application lifecycle management.

```java
public abstract class Service {
    public String name;           // Application/service name (required)
    public String version;        // Version string (default: "1.0.0")
    public String appDirName;     // Subdirectory under ~/.thingai/ (default: name)
    public String configFile;     // Config filename (default: "config.properties")
    public String logFile;        // Log filename  (default: "application.log")

    public void init();           // Creates dirs/files, then calls onServiceInit()
    public void shutdown();       // Graceful teardown

    protected abstract void onServiceInit();  // Override for custom startup logic
}
```

---

## `LRUCache<K, V>`

`org.thingai.base.cache.LRUCache`

Bounded least-recently-used cache backed by a doubly linked list + HashMap. All operations are O(1). **Not thread-safe.**

```java
public class LRUCache<K, V> {
    // maxCacheSize: maximum number of entries before eviction
    // cacheMap: backing map, typically new HashMap<>()
    public LRUCache(int maxCacheSize, Map<K, CacheNode<K, V>> cacheMap);

    public V       get(K key);            // Returns null if absent; promotes entry
    public void    put(K key, V value);   // Inserts/updates; evicts LRU if full
    public V       remove(K key);         // Removes and returns value, or null
    public boolean containsKey(K key);
    public int     size();
    public void    clear();
}
```

---

## `ILog` (Abstract Utility)

`org.thingai.base.log.ILog`

Static structured logging. Configure once at startup; call from anywhere.

```java
public abstract class ILog {
    public static boolean ENABLE_LOGGING;  // Master on/off switch
    public static int     logLevel;        // 1=DEBUG, 2=INFO, 3=WARN, 4=ERROR

    public static void d(String tag, String... messages);  // DEBUG
    public static void i(String tag, String... messages);  // INFO
    public static void w(String tag, String... messages);  // WARN
    public static void e(String tag, String... messages);  // ERROR
}
```

**Typical setup:**

```java
ILog.ENABLE_LOGGING = true;
ILog.logLevel = 1; // show DEBUG and above
```

# Data Modeling

> How to define persistent entities using the annotation-driven DAO layer.

---

## Annotations

### `@DaoTable`

`org.thingai.base.dao.annotations.DaoTable`

Applied at the **class level**. Declares the database table name.

```java
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface DaoTable {
    String name();   // Required — the DB table name
}
```

---

### `@DaoColumn`

`org.thingai.base.dao.annotations.DaoColumn`

Applied at the **field level**. Declares column metadata. Fields without this annotation are **not persisted**.

```java
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
public @interface DaoColumn {
    String  name()          default "";     // Column name; defaults to field name if empty
    boolean primaryKey()    default false;
    boolean nullable()      default true;   // false → NOT NULL constraint
    boolean autoIncrement() default false;  // Only meaningful on numeric primary keys
    boolean unique()        default false;
    String  defaultValue()  default "";     // SQL DEFAULT value
}
```

---

### `@DaoIgnore` *(Deprecated)*

`org.thingai.base.dao.annotations.DaoIgnore`

Originally used to exclude a field from mapping. **Deprecated** — simply omit `@DaoColumn` to exclude a field.

---

## Java → SQLite Type Mapping

| Java Type | SQLite Affinity |
|---|---|
| `String` | `TEXT` |
| `int` / `Integer` | `INTEGER` |
| `boolean` / `Boolean` | `INTEGER` (1 = true, 0 = false) |
| `double` / `Double` | `REAL` |
| Other | `BLOB` |

---

## Example Entity

```java
import org.thingai.base.dao.annotations.DaoTable;
import org.thingai.base.dao.annotations.DaoColumn;

@DaoTable(name = "users")
public class User {

    @DaoColumn(name = "id", primaryKey = true, autoIncrement = true)
    public int id;

    @DaoColumn(name = "username", nullable = false, unique = true)
    public String username;

    @DaoColumn(name = "email", unique = true)
    public String email;

    @DaoColumn(name = "active", defaultValue = "1")
    public boolean active;

    // No annotation → not persisted
    public String runtimeOnlyData;
}
```

---

## Registering Entities

Pass all entity classes to `initDao()` once at startup. The framework auto-creates tables if they don't exist.

```java
dao.initDao(new Class[]{ User.class, Product.class, Order.class });
```

---

## Constraints Reference

| `@DaoColumn` attribute | SQL equivalent |
|---|---|
| `primaryKey = true` | `PRIMARY KEY` |
| `nullable = false` | `NOT NULL` |
| `unique = true` | `UNIQUE` |
| `autoIncrement = true` | `AUTOINCREMENT` |
| `defaultValue = "x"` | `DEFAULT x` |

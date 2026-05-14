package org.thingai.platform.dao;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.thingai.base.dao.Dao;
import org.thingai.base.dao.Migration;
import org.thingai.base.dao.MigrationContext;
import org.thingai.base.dao.annotations.DaoColumn;
import org.thingai.base.dao.annotations.DaoTable;
import org.thingai.base.dao.exceptions.DaoException;
import org.thingai.base.dao.exceptions.DaoMigrationException;
import org.thingai.base.dao.exceptions.DaoQueryException;
import org.thingai.base.dao.exceptions.DaoTransactionException;
import org.thingai.base.log.ILog;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.sql.Connection;
import java.sql.ResultSet;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class DaoSqlite implements Dao {
    private static final String TAG                  = "DaoSqlite";
    private static final String DAO_VERSION_TABLE = "_dao_versions";
    private static final ConcurrentHashMap<Class<?>, String>  TABLE_NAME_CACHE = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Class<?>, Field[]> FIELDS_CACHE     = new ConcurrentHashMap<>();
    protected final HikariDataSource dataSource;
    private final String dbPath;
    private final String extensionPath;

    public DaoSqlite(String dbPath) {
        this(dbPath, null);
    }

    /**
     * Create a DAO that auto-loads a SQLite loadable extension on every pooled connection.
     *
     * <p>{@code extensionPath} is a base path WITHOUT the platform suffix — SQLite appends
     * {@code .so} / {@code .dll} / {@code .dylib} for you. Example:
     * <pre>
     *   new DaoSqlite(dbPath, "./sqlite-extensions/vector-linux-x86_64/vector")
     * </pre>
     * loads {@code ./sqlite-extensions/vector-linux-x86_64/vector.so} on Linux.
     *
     * <p>Pass {@code null} to skip extension loading (same behavior as the single-arg constructor).
     */
    public DaoSqlite(String dbPath, String extensionPath) {
        this.dbPath = dbPath;
        this.extensionPath = extensionPath == null ? null : extensionPath.replace("\\", "/");

        HikariConfig config = new HikariConfig();
        config.setJdbcUrl("jdbc:sqlite:" + dbPath);
        config.setDriverClassName("org.sqlite.JDBC");
        config.setMaximumPoolSize(3);
        config.setConnectionTimeout(30000);
        config.setIdleTimeout(600000);
        config.setMaxLifetime(1800000);

        if (this.extensionPath != null) {
            // Let each pooled connection load the extension on creation.
            // SQLite resolves the platform-specific suffix (.so/.dll/.dylib) itself.
            config.addDataSourceProperty("enable_load_extension", "true");
            config.setConnectionInitSql("SELECT load_extension('" + this.extensionPath + "');");
            ILog.d(TAG, "extension: ", this.extensionPath);
        }

        this.dataSource = new HikariDataSource(config);
        enableWalMode();
    }

    private void enableWalMode() {
        try (Connection connection = dataSource.getConnection()) {
            connection.createStatement().executeUpdate("PRAGMA journal_mode=WAL;");
            ILog.d(TAG, "WAL: ", dbPath);
        } catch (Exception e) {
            ILog.w(TAG, "WAL failed: ", e.getMessage());
        }
    }

    public void close() {
        if (dataSource != null && !dataSource.isClosed()) {
            dataSource.close();
        }
    }

    protected static String getTableName(Class clazz) {
        return TABLE_NAME_CACHE.computeIfAbsent(clazz, c -> {
            DaoTable daoTable = (DaoTable) c.getAnnotation(DaoTable.class);
            if (daoTable == null) {
                throw new IllegalArgumentException("Class " + c.getSimpleName() + " is missing @DaoTable annotation.");
            }
            return daoTable.name();
        });
    }

    protected static Field[] getAllFields(Class clazz) {
        return FIELDS_CACHE.computeIfAbsent(clazz, c -> {
            List<Field> fields = new ArrayList<>();
            while (c != null) {
                fields.addAll(Arrays.asList(c.getDeclaredFields()));
                c = c.getSuperclass();
            }
            fields.removeIf(field -> !field.isAnnotationPresent(DaoColumn.class));
            fields.forEach(f -> f.setAccessible(true));
            return fields.toArray(new Field[0]);
        });
    }

    @Override
    public void initDao(Class[] classes) {
        initDao(classes, new Migration[0]);
    }

    @Override
    public void initDao(Class[] classes, Migration... migrations) {
        ILog.d(TAG, "Initializing DAO: ", dbPath);
        try (Connection connection = dataSource.getConnection()) {
            ensureSchemaVersionTable(connection);
            for (Class clazz : classes) {
                createTableIfNotExists(connection, clazz);
                runMigrations(connection, clazz, migrations);
            }
        } catch (DaoException e) {
            throw e;
        } catch (Exception e) {
            throw new DaoException("Failed to initialize DAO at: " + dbPath, e);
        }
    }

    // -------------------------------------------------------------------------
    // Private — table creation
    // -------------------------------------------------------------------------

    private void createTableIfNotExists(Connection connection, Class clazz) throws DaoException {
        try {
            String tableName = getTableName(clazz);
            StringBuilder query = new StringBuilder("CREATE TABLE IF NOT EXISTS ").append(tableName).append(" (");

            Field[] fields = getAllFields(clazz);
            for (Field field : fields) {
                DaoColumn daoColumn = field.getAnnotation(DaoColumn.class);
                if (daoColumn != null) {
                    query.append(daoColumn.name().isEmpty() ? field.getName() : daoColumn.name()).append(" ");

                    if (field.getType() == String.class) {
                        query.append("TEXT");
                    } else if (field.getType() == int.class || field.getType() == Integer.class) {
                        query.append("INTEGER");
                    } else if (field.getType() == boolean.class || field.getType() == Boolean.class) {
                        query.append("INTEGER");
                    } else if (field.getType() == double.class || field.getType() == Double.class) {
                        query.append("REAL");
                    } else {
                        query.append("BLOB");
                    }

                    if (daoColumn.primaryKey())              query.append(" PRIMARY KEY");
                    if (!daoColumn.nullable())               query.append(" NOT NULL");
                    if (daoColumn.unique())                  query.append(" UNIQUE");
                    if (daoColumn.autoIncrement())           query.append(" AUTOINCREMENT");
                    if (!daoColumn.defaultValue().isEmpty()) query.append(" DEFAULT ").append(daoColumn.defaultValue());
                }
                query.append(", ");
            }

            if (query.toString().endsWith(", ")) {
                query.setLength(query.length() - 2);
            }
            query.append(");");

            ILog.d(TAG, "createTable: ", query.toString());
            connection.createStatement().executeUpdate(query.toString());
        } catch (DaoException e) {
            throw e;
        } catch (Exception e) {
            throw new DaoException("Failed to create table for: " + clazz.getSimpleName(), e);
        }
    }

    // -------------------------------------------------------------------------
    // Private — schema version tracking
    // -------------------------------------------------------------------------

    private void ensureSchemaVersionTable(Connection connection) throws DaoException {
        try {
            String sql = "CREATE TABLE IF NOT EXISTS " + DAO_VERSION_TABLE + " ("
                    + "table_name TEXT PRIMARY KEY NOT NULL, "
                    + "version    INTEGER NOT NULL DEFAULT 1"
                    + ");";
            connection.createStatement().executeUpdate(sql);
        } catch (Exception e) {
            throw new DaoException("Failed to create schema version table.", e);
        }
    }

    private int getStoredVersion(Connection connection, String tableName) throws DaoException {
        try {
            String sql = "SELECT version FROM " + DAO_VERSION_TABLE + " WHERE table_name = ?;";
            try (var ps = connection.prepareStatement(sql)) {
                ps.setString(1, tableName);
                try (var rs = ps.executeQuery()) {
                    return rs.next() ? rs.getInt("version") : 0;
                }
            }
        } catch (Exception e) {
            throw new DaoException("Failed to read schema version for table: " + tableName, e);
        }
    }

    private void setStoredVersion(Connection connection, String tableName, int version) throws DaoException {
        try {
            String sql = "INSERT OR REPLACE INTO " + DAO_VERSION_TABLE
                    + " (table_name, version) VALUES (?, ?);";
            try (var ps = connection.prepareStatement(sql)) {
                ps.setString(1, tableName);
                ps.setInt(2, version);
                ps.executeUpdate();
            }
        } catch (Exception e) {
            throw new DaoException("Failed to set schema version for table: " + tableName, e);
        }
    }

    // -------------------------------------------------------------------------
    // Private — migration runner
    // -------------------------------------------------------------------------

    private void runMigrations(Connection connection, Class clazz, Migration[] migrations)
            throws DaoMigrationException {
        DaoTable daoTable = (DaoTable) clazz.getAnnotation(DaoTable.class);
        int targetVersion = daoTable.version();
        String tableName  = daoTable.name();

        int currentVersion = getStoredVersion(connection, tableName);

        // New table — just record the current version, nothing to migrate
        if (currentVersion == 0) {
            ILog.d(TAG, "new table: ", tableName);
            setStoredVersion(connection, tableName, targetVersion);
            return;
        }

        if (currentVersion == targetVersion) {
            ILog.d(TAG, "up-to-date: ", tableName);
            return;
        }

        if (currentVersion > targetVersion) {
            throw new DaoMigrationException(
                "Downgrade not supported for table '" + tableName + "': "
                + "stored version " + currentVersion + " > target version " + targetVersion
            );
        }

        // Collect and sort applicable migrations
        List<Migration> chain = new ArrayList<>();
        for (Migration m : migrations) {
            if (m.fromVersion >= currentVersion && m.toVersion <= targetVersion) {
                chain.add(m);
            }
        }
        chain.sort(Comparator.comparingInt(m -> m.fromVersion));

        // Validate contiguous chain: currentVersion → ... → targetVersion
        int expected = currentVersion;
        for (Migration m : chain) {
            if (m.fromVersion != expected) {
                throw new DaoMigrationException(
                    "Missing migration for table '" + tableName + "': "
                    + "expected fromVersion=" + expected + " but found fromVersion=" + m.fromVersion
                );
            }
            expected = m.toVersion;
        }
        if (expected != targetVersion) {
            throw new DaoMigrationException(
                "Incomplete migration chain for table '" + tableName + "': "
                + "chain ends at version " + expected + " but target is " + targetVersion
            );
        }

        // Execute each step in a single transaction
        ILog.i(TAG, "migrate: ", tableName, currentVersion + " -> " + targetVersion);
        try {
            connection.setAutoCommit(false);
            MigrationContext ctx = sql -> {
                try {
                ILog.d(TAG, "migrationSql: ", sql);
                    connection.createStatement().executeUpdate(sql);
                } catch (Exception e) {
                    throw new DaoMigrationException("Migration SQL failed: " + sql, e);
                }
            };
            for (Migration m : chain) {
                ILog.d(TAG, "applyMigration: ", m.fromVersion + " -> " + m.toVersion, tableName);
                m.migrate(ctx);
            }
            setStoredVersion(connection, tableName, targetVersion);
            connection.commit();
            ILog.i(TAG, "migrated: ", tableName);
        } catch (DaoMigrationException e) {
            try { connection.rollback(); } catch (Exception rb) { ILog.e(TAG, "rollback failed: ", rb.getMessage()); }
            throw e;
        } catch (Exception e) {
            try { connection.rollback(); } catch (Exception rb) { ILog.e(TAG, "rollback failed: ", rb.getMessage()); }
            throw new DaoMigrationException("Migration failed for table '" + tableName + "', transaction rolled back.", e);
        } finally {
            try { connection.setAutoCommit(true); } catch (Exception ex) { ILog.w(TAG, "autoCommit restore failed: ", ex.getMessage()); }
        }
    }

    // -------------------------------------------------------------------------
    // Public — write operations
    // -------------------------------------------------------------------------

    @Override
    public <T> void insertOrUpdate(T t) {
        if (t == null) throw new IllegalArgumentException("Cannot insert null object.");
        Class<?> clazz = t.getClass();
        String tableName = getTableName(clazz);
        String query = buildInsertQuery(tableName, getAllFields(clazz));
        try (Connection connection = dataSource.getConnection()) {
            var ps = connection.prepareStatement(query);
            bindFields(ps, getAllFields(clazz), t);
            ILog.d(TAG, "insertOrUpdate: ", ps.toString());
            ps.executeUpdate();
        } catch (Exception e) {
            throw new DaoTransactionException("insertOrUpdate failed for: " + clazz.getSimpleName(), e);
        }
    }

    @Override
    public <T> void insertOrUpdate(Class<T> clazz, T t) {
        if (t == null) throw new IllegalArgumentException("Cannot insert null object.");
        String tableName = getTableName(clazz);
        String query = buildInsertQuery(tableName, getAllFields(clazz));
        try (Connection connection = dataSource.getConnection()) {
            var ps = connection.prepareStatement(query);
            bindFields(ps, getAllFields(clazz), t);
            ILog.d(TAG, "insertOrUpdate: ", ps.toString());
            ps.executeUpdate();
        } catch (Exception e) {
            throw new DaoTransactionException("insertOrUpdate failed for: " + clazz.getSimpleName(), e);
        }
    }

    @Override
    public <T> void insertBatch(T[] t) {
        for (T item : t) {
            insertOrUpdate(item);
        }
    }

    @Override
    public <T, K> void delete(Class<T> clazz, K id) {
        if (id == null) throw new IllegalArgumentException("Cannot delete with null id.");
        String tableName = getTableName(clazz);
        String query = "DELETE FROM " + tableName + " WHERE id = ?;";
        try (Connection connection = dataSource.getConnection()) {
            var ps = connection.prepareStatement(query);
            ps.setObject(1, id);
            ps.executeUpdate();
        } catch (Exception e) {
            throw new DaoTransactionException("delete by id failed for: " + clazz.getSimpleName() + ", id=" + id, e);
        }
    }

    @Override
    public <T> void delete(T t) {
        String tableName = getTableName(t.getClass());
        String whereClause = " WHERE ";
        Field[] fields = getAllFields(t.getClass());
        List<Object> values = new ArrayList<>();
        for (Field field : fields) {
            DaoColumn daoColumn = field.getAnnotation(DaoColumn.class);
            if (daoColumn != null && daoColumn.primaryKey()) {
                whereClause += (daoColumn.name().isEmpty() ? field.getName() : daoColumn.name()) + " = ? AND ";
                try {
                    values.add(field.get(t));
                } catch (IllegalAccessException e) {
                    throw new DaoTransactionException("Failed to access primary key field on: " + t.getClass().getSimpleName(), e);
                }
            }
        }
        if (whereClause.endsWith(" AND ")) {
            whereClause = whereClause.substring(0, whereClause.length() - 5);
        }
        String query = "DELETE FROM " + tableName + whereClause + ";";
        try (Connection connection = dataSource.getConnection()) {
            var ps = connection.prepareStatement(query);
            for (int i = 0; i < values.size(); i++) ps.setObject(i + 1, values.get(i));
            ps.executeUpdate();
        } catch (Exception e) {
            throw new DaoTransactionException("delete failed for: " + t.getClass().getSimpleName(), e);
        }
    }

    @Override
    public <T> void deleteByColumn(Class<T> clazz, String column, String value) {
        String tableName = getTableName(clazz);
        String query = "DELETE FROM " + tableName + " WHERE " + column + " = ?;";
        try (Connection connection = dataSource.getConnection()) {
            var ps = connection.prepareStatement(query);
            ps.setObject(1, value);
            ps.executeUpdate();
        } catch (Exception e) {
            throw new DaoTransactionException("deleteByColumn failed for: " + clazz.getSimpleName() + ", column=" + column, e);
        }
    }

    @Override
    public <T> void deleteAll(Class<T> clazz) {
        String tableName = getTableName(clazz);
        String query = "DELETE FROM " + tableName + ";";
        try (Connection connection = dataSource.getConnection()) {
            connection.prepareStatement(query).executeUpdate();
        } catch (Exception e) {
            throw new DaoTransactionException("deleteAll failed for: " + clazz.getSimpleName(), e);
        }
    }

    // -------------------------------------------------------------------------
    // Public — read operations
    // -------------------------------------------------------------------------

    @Override
    public <T> T[] readAll(Class<T> clazz) {
        String tableName = getTableName(clazz);
        String query = "SELECT * FROM " + tableName + ";";
        ILog.d(TAG, "readAll: ", query);
        List<T> results = new ArrayList<>();
        try (Connection connection = dataSource.getConnection()) {
            var resultSet = connection.prepareStatement(query).executeQuery();
            while (resultSet.next()) results.add(fromResultSet(clazz, resultSet));
            T[] array = (T[]) Array.newInstance(clazz, results.size());
            return results.toArray(array);
        } catch (Exception e) {
            throw new DaoQueryException("readAll failed for: " + clazz.getSimpleName(), e);
        }
    }

    @Override
    public <T> T[] query(Class<T> clazz, String column, String value) {
        if (column == null || value == null) throw new IllegalArgumentException("Cannot query with null column or value.");
        String tableName = getTableName(clazz);
        String query = "SELECT * FROM " + tableName + " WHERE " + column + " = ?;";
        List<T> results = new ArrayList<>();
        try (Connection connection = dataSource.getConnection()) {
            var ps = connection.prepareStatement(query);
            ps.setObject(1, value);
            var resultSet = ps.executeQuery();
            while (resultSet.next()) results.add(fromResultSet(clazz, resultSet));
            T[] array = (T[]) Array.newInstance(clazz, results.size());
            return results.toArray(array);
        } catch (Exception e) {
            throw new DaoQueryException("query failed for: " + clazz.getSimpleName() + ", column=" + column, e);
        }
    }

    @Override
    public <T> T[] query(Class<T> clazz, String[] column, String[] value) {
        if (column == null || value == null) throw new IllegalArgumentException("Cannot query with null column or value.");
        String tableName = getTableName(clazz);
        StringBuilder where = new StringBuilder();
        for (int i = 0; i < column.length; i++) {
            where.append(column[i]).append(" = ?");
            if (i < column.length - 1) where.append(" AND ");
        }
        String query = "SELECT * FROM " + tableName + " WHERE " + where + ";";
        List<T> results = new ArrayList<>();
        try (Connection connection = dataSource.getConnection()) {
            var ps = connection.prepareStatement(query);
            for (int i = 0; i < value.length; i++) ps.setObject(i + 1, value[i]);
            var resultSet = ps.executeQuery();
            while (resultSet.next()) results.add(fromResultSet(clazz, resultSet));
            T[] array = (T[]) Array.newInstance(clazz, results.size());
            return results.toArray(array);
        } catch (Exception e) {
            throw new DaoQueryException("query failed for: " + clazz.getSimpleName(), e);
        }
    }

    @Override
    public <T> T[] query(Class<T> clazz, String query) {
        List<T> results = new ArrayList<>();
        try (Connection connection = dataSource.getConnection()) {
            var resultSet = connection.prepareStatement(query).executeQuery();
            while (resultSet.next()) results.add(fromResultSet(clazz, resultSet));
            T[] array = (T[]) Array.newInstance(clazz, results.size());
            return results.toArray(array);
        } catch (Exception e) {
            throw new DaoQueryException("query(raw) failed for: " + clazz.getSimpleName(), e);
        }
    }

    @Override
    public Map[] queryRaw(String query) {
        try (Connection connection = dataSource.getConnection()) {
            var resultSet = connection.prepareStatement(query).executeQuery();
            List<Map<String, Object>> results = new ArrayList<>();
            var metaData = resultSet.getMetaData();
            int columnCount = metaData.getColumnCount();
            while (resultSet.next()) {
                Map<String, Object> row = new HashMap<>();
                for (int i = 1; i <= columnCount; i++) {
                    row.put(metaData.getColumnName(i), resultSet.getObject(i));
                }
                results.add(row);
            }
            return results.toArray(new Map[0]);
        } catch (Exception e) {
            throw new DaoQueryException("queryRaw failed: " + query, e);
        }
    }

    // -------------------------------------------------------------------------
    // Private — helpers
    // -------------------------------------------------------------------------

    private String buildInsertQuery(String tableName, Field[] fields) {
        StringBuilder columns = new StringBuilder();
        StringBuilder placeholders = new StringBuilder();
        for (Field field : fields) {
            DaoColumn daoColumn = field.getAnnotation(DaoColumn.class);
            if (daoColumn != null) {
                columns.append(daoColumn.name().isEmpty() ? field.getName() : daoColumn.name()).append(", ");
                placeholders.append("?, ");
            }
        }
        if (columns.length() > 0) {
            columns.setLength(columns.length() - 2);
            placeholders.setLength(placeholders.length() - 2);
        }
        return "INSERT OR REPLACE INTO " + tableName + " (" + columns + ") VALUES (" + placeholders + ");";
    }

    protected <T> void bindFields(java.sql.PreparedStatement ps, Field[] fields, T t) throws Exception {
        int index = 1;
        for (Field field : fields) {
            DaoColumn daoColumn = field.getAnnotation(DaoColumn.class);
            if (daoColumn != null) {
                if (field.getType() == boolean.class || field.getType() == Boolean.class) {
                    Boolean boolValue = (Boolean) field.get(t);
                    ps.setObject(index++, boolValue != null && boolValue ? 1 : 0);
                } else {
                    ps.setObject(index++, field.get(t));
                }
            }
        }
    }

    protected <T> T fromResultSet(Class<T> clazz, ResultSet resultSet) throws DaoQueryException {
        try {
            T instance = clazz.getDeclaredConstructor().newInstance();
            for (Field field : getAllFields(clazz)) {
                DaoColumn daoColumn = field.getAnnotation(DaoColumn.class);
                if (daoColumn != null) {
                    String colName = daoColumn.name().isEmpty() ? field.getName() : daoColumn.name();
                    if (field.getType() == boolean.class || field.getType() == Boolean.class) {
                        field.set(instance, resultSet.getInt(colName) != 0);
                    } else {
                        field.set(instance, resultSet.getObject(colName));
                    }
                }
            }
            return instance;
        } catch (Exception e) {
            throw new DaoQueryException("Failed to map ResultSet to: " + clazz.getSimpleName(), e);
        }
    }
}

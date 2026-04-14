package org.thingai.platform.dao;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.thingai.base.dao.Dao;
import org.thingai.base.dao.Migration;
import org.thingai.base.dao.MigrationContext;
import org.thingai.base.dao.annotations.DaoColumn;
import org.thingai.base.dao.annotations.DaoTable;
import org.thingai.base.dao.exceptions.DaoMigrationException;
import org.thingai.base.log.ILog;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.sql.Connection;
import java.sql.ResultSet;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class DaoSqlite implements Dao {
    private static final String TAG                   = "DaoSqlite";
    private static final String SCHEMA_VERSION_TABLE  = "_schema_versions";
    private static final ConcurrentHashMap<Class<?>, String>  TABLE_NAME_CACHE = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Class<?>, Field[]> FIELDS_CACHE     = new ConcurrentHashMap<>();
    private final HikariDataSource dataSource;
    private final String dbPath;

    public DaoSqlite(String dbPath) {
        this.dbPath = dbPath;
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl("jdbc:sqlite:" + dbPath);
        config.setDriverClassName("org.sqlite.JDBC");
        config.setMaximumPoolSize(3);
        config.setConnectionTimeout(30000);
        config.setIdleTimeout(600000);
        config.setMaxLifetime(1800000);
        this.dataSource = new HikariDataSource(config);
        enableWalMode();
    }

    private void enableWalMode() {
        try (Connection connection = dataSource.getConnection()) {
            connection.createStatement().executeUpdate("PRAGMA journal_mode=WAL;");
            ILog.d(TAG, "WAL mode enabled for database at: ", dbPath);
        } catch (Exception e) {
            ILog.w(TAG, "Failed to enable WAL mode: ", e.getMessage());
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
        ILog.d(TAG, "Initializing SQLite DAO with database at: ", dbPath);
        try (Connection connection = dataSource.getConnection()) {
            ensureSchemaVersionTable(connection);
            for (Class clazz : classes) {
                createTableIfNotExists(connection, clazz);
                runMigrations(connection, clazz, migrations);
            }
        } catch (DaoMigrationException e) {
            throw new RuntimeException(e.getMessage(), e);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    // -------------------------------------------------------------------------
    // Private — table creation
    // -------------------------------------------------------------------------

    private void createTableIfNotExists(Connection connection, Class clazz) throws Exception {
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

                if (daoColumn.primaryKey())           query.append(" PRIMARY KEY");
                if (!daoColumn.nullable())             query.append(" NOT NULL");
                if (daoColumn.unique())                query.append(" UNIQUE");
                if (daoColumn.autoIncrement())         query.append(" AUTOINCREMENT");
                if (!daoColumn.defaultValue().isEmpty()) query.append(" DEFAULT ").append(daoColumn.defaultValue());
            }
            query.append(", ");
        }

        if (query.toString().endsWith(", ")) {
            query.setLength(query.length() - 2);
        }
        query.append(");");

        ILog.d(TAG, "Executing query: ", query.toString());
        connection.createStatement().executeUpdate(query.toString());
    }

    // -------------------------------------------------------------------------
    // Private — schema version tracking
    // -------------------------------------------------------------------------

    private void ensureSchemaVersionTable(Connection connection) throws Exception {
        String sql = "CREATE TABLE IF NOT EXISTS " + SCHEMA_VERSION_TABLE + " ("
                + "table_name TEXT PRIMARY KEY NOT NULL, "
                + "version    INTEGER NOT NULL DEFAULT 1"
                + ");";
        connection.createStatement().executeUpdate(sql);
    }

    private int getStoredVersion(Connection connection, String tableName) throws Exception {
        String sql = "SELECT version FROM " + SCHEMA_VERSION_TABLE + " WHERE table_name = ?;";
        try (var ps = connection.prepareStatement(sql)) {
            ps.setString(1, tableName);
            try (var rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt("version") : 0;
            }
        }
    }

    private void setStoredVersion(Connection connection, String tableName, int version) throws Exception {
        String sql = "INSERT OR REPLACE INTO " + SCHEMA_VERSION_TABLE
                + " (table_name, version) VALUES (?, ?);";
        try (var ps = connection.prepareStatement(sql)) {
            ps.setString(1, tableName);
            ps.setInt(2, version);
            ps.executeUpdate();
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

        int currentVersion;
        try {
            currentVersion = getStoredVersion(connection, tableName);
        } catch (Exception e) {
            throw new DaoMigrationException("Failed to read schema version for table: " + tableName, e);
        }

        // New table — just record the current version, nothing to migrate
        if (currentVersion == 0) {
            ILog.d(TAG, "New table '" + tableName + "', recording version " + targetVersion);
            try {
                setStoredVersion(connection, tableName, targetVersion);
            } catch (Exception e) {
                throw new DaoMigrationException("Failed to record initial version for table: " + tableName, e);
            }
            return;
        }

        if (currentVersion == targetVersion) {
            ILog.d(TAG, "Table '" + tableName + "' is up-to-date at version " + currentVersion);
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
        ILog.i(TAG, "Migrating table '" + tableName + "' from version " + currentVersion + " to " + targetVersion);
        try {
            connection.setAutoCommit(false);
            MigrationContext ctx = sql -> {
                try {
                    ILog.d(TAG, "Migration SQL: ", sql);
                    connection.createStatement().executeUpdate(sql);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            };
            for (Migration m : chain) {
                ILog.d(TAG, "Applying migration " + m.fromVersion + " -> " + m.toVersion + " on '" + tableName + "'");
                m.migrate(ctx);
            }
            setStoredVersion(connection, tableName, targetVersion);
            connection.commit();
            ILog.i(TAG, "Table '" + tableName + "' migrated successfully to version " + targetVersion);
        } catch (Exception e) {
            try { connection.rollback(); } catch (Exception rb) { rb.printStackTrace(); }
            throw new DaoMigrationException(
                "Migration failed for table '" + tableName + "', transaction rolled back.", e
            );
        } finally {
            try { connection.setAutoCommit(true); } catch (Exception ex) { ex.printStackTrace(); }
        }
    }

    @Override
    public <T> boolean insertOrUpdate(T t) {
        if (t == null) {
            throw new IllegalArgumentException("Cannot insert null object.");
        }
        Class<?> clazz = t.getClass();
        String tableName = getTableName(clazz);

        String query = "INSERT OR REPLACE INTO " + tableName + " (";
        StringBuilder columns = new StringBuilder();
        StringBuilder placeholders = new StringBuilder();

        Field[] fields = getAllFields(clazz);
        for (Field field : fields) {
            DaoColumn daoColumn = field.getAnnotation(DaoColumn.class);
            if (daoColumn != null) {
                columns.append(daoColumn.name().isEmpty() ? field.getName() : daoColumn.name()).append(", ");
                placeholders.append("?, ");
            }
        }

        // Remove trailing comma and space
        if (columns.length() > 0) {
            columns.setLength(columns.length() - 2);
            placeholders.setLength(placeholders.length() - 2);
        }

        query += columns + ") VALUES (" + placeholders + ");";

        try (Connection connection = dataSource.getConnection()) {
            var preparedStatement = connection.prepareStatement(query);
            int index = 1;
            for (Field field : fields) {
                DaoColumn daoColumn = field.getAnnotation(DaoColumn.class);
                if (daoColumn != null) {
                    if (field.getType() == boolean.class || field.getType() == Boolean.class) {
                        Boolean boolValue = (Boolean) field.get(t);
                        preparedStatement.setObject(index++, boolValue != null && boolValue ? 1 : 0);
                        continue;
                    }
                    Object value = field.get(t);
                    preparedStatement.setObject(index++, value);
                }
            }
            ILog.d(TAG, "Executing query: ", preparedStatement.toString());
            return preparedStatement.executeUpdate() > 0;
        } catch (Exception e) {
            e.printStackTrace();
            return false;
        }
    }

    @Override
    public <T> boolean insertOrUpdate(Class<T> clazz, T t) {
        if (t == null) {
            throw new IllegalArgumentException("Cannot insert null object.");
        }
        String tableName = getTableName(clazz);

        String query = "INSERT OR REPLACE INTO " + tableName + " (";
        StringBuilder columns = new StringBuilder();
        StringBuilder placeholders = new StringBuilder();

        Field[] fields = getAllFields(clazz);
        for (Field field : fields) {
            DaoColumn daoColumn = field.getAnnotation(DaoColumn.class);
            if (daoColumn != null) {
                columns.append(daoColumn.name().isEmpty() ? field.getName() : daoColumn.name()).append(", ");
                placeholders.append("?, ");
            }
        }

        // Remove trailing comma and space
        if (columns.length() > 0) {
            columns.setLength(columns.length() - 2);
            placeholders.setLength(placeholders.length() - 2);
        }

        query += columns + ") VALUES (" + placeholders + ");";

        try (Connection connection = dataSource.getConnection()) {
            var preparedStatement = connection.prepareStatement(query);
            int index = 1;
            for (Field field : fields) {
                DaoColumn daoColumn = field.getAnnotation(DaoColumn.class);
                if (daoColumn != null) {
                    Object value = field.get(t);
                    preparedStatement.setObject(index++, value);
                }
            }
            ILog.d(TAG, "Executing query: ", preparedStatement.toString());
            return preparedStatement.executeUpdate() > 0;
        } catch (Exception e) {
            e.printStackTrace();
            return false;
        }
    }

    @Override
    public <T> boolean insertBatch(T[] t) {
        for (T item : t) {
            if (!insertOrUpdate(item)) return false;
        }
        return true;
    }

    @Override
    public <T> T[] readAll(Class<T> clazz) {
        String tableName = getTableName(clazz);

        String query = "SELECT * FROM " + tableName + ";";
        ILog.d(TAG, "Executing query: " + query);
        List<T> results = new ArrayList<>();
        try (Connection connection = dataSource.getConnection()) {
            var preparedStatement = connection.prepareStatement(query);
            var resultSet = preparedStatement.executeQuery();
            while (resultSet.next()) {
                T instance = clazz.getDeclaredConstructor().newInstance();
                Field[] fields = getAllFields(clazz);
                for (Field field : fields) {
                    DaoColumn daoColumn = field.getAnnotation(DaoColumn.class);
                    if (daoColumn != null) {
                        if (field.getType() == boolean.class || field.getType() == Boolean.class) {
                            int intValue = resultSet.getInt(daoColumn.name().isEmpty() ? field.getName() : daoColumn.name());
                            field.set(instance, intValue != 0);
                            continue;
                        }
                        field.set(instance, resultSet.getObject(daoColumn.name().isEmpty() ? field.getName() : daoColumn.name()));
                    }
                }
                results.add(instance);
            }

            T[] array = (T[]) Array.newInstance(clazz, results.size());
            return results.toArray(array);
        } catch (Exception e) {
            e.printStackTrace();
            throw new RuntimeException("Failed to read all records.");
        }
    }

    @Override
    public <T, K> boolean delete(Class<T> clazz, K id) {
        if (id == null) {
            throw new IllegalArgumentException("Cannot delete with null id.");
        }
        String tableName = getTableName(clazz);

        String query = "DELETE FROM " + tableName + " WHERE id = ?;";
        try (Connection connection = dataSource.getConnection()) {
            var preparedStatement = connection.prepareStatement(query);
            preparedStatement.setObject(1, id);
            return preparedStatement.executeUpdate() > 0;
        } catch (Exception e) {
            e.printStackTrace();
            return false;
        }
    }

    @Override
    public <T> boolean delete(T t) {
        String tableName = getTableName(t.getClass());

        String query = "DELETE FROM " + tableName;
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
                    e.printStackTrace();
                }
            }
        }
        // Remove trailing " AND "
        if (whereClause.endsWith(" AND ")) {
            whereClause = whereClause.substring(0, whereClause.length() - 5);
        }
        query += whereClause + ";";
        try (Connection connection = dataSource.getConnection()) {
            var preparedStatement = connection.prepareStatement(query);
            for (int i = 0; i < values.size(); i++) {
                preparedStatement.setObject(i + 1, values.get(i));
            }
            return preparedStatement.executeUpdate() > 0;
        } catch (Exception e) {
            e.printStackTrace();
            return false;
        }
    }

    @Override
    public <T> boolean deleteByColumn(Class<T> clazz, String column, String value) {
        String tableName = getTableName(clazz);

        String query = "DELETE FROM " + tableName + " WHERE " + column + " = ?;";
        try (Connection connection = dataSource.getConnection()) {
            var preparedStatement = connection.prepareStatement(query);
            preparedStatement.setObject(1, value);
            return preparedStatement.executeUpdate() > 0;
        } catch (Exception e) {
            e.printStackTrace();
            return false;
        }
    }

    @Override
    public <T> boolean deleteAll(Class<T> clazz) {
        String tableName = getTableName(clazz);

        String query = "DELETE FROM " + tableName + ";";
        try (Connection connection = dataSource.getConnection()) {
            var preparedStatement = connection.prepareStatement(query);
            preparedStatement.executeUpdate();
            return true;
        } catch (Exception e) {
            e.printStackTrace();
            return false;
        }
    }

    @Override
    public <T> T[] query(Class<T> clazz, String column, String value) {
        if (column == null || value == null) {
            throw new IllegalArgumentException("Cannot read with null column or value.");
        }

        String tableName = getTableName(clazz);

        String query = "SELECT * FROM " + tableName + " WHERE " + column + " = ?;";
        List<T> results = new ArrayList<>();
        try (Connection connection = dataSource.getConnection()) {
            var preparedStatement = connection.prepareStatement(query);
            preparedStatement.setObject(1, value);
            var resultSet = preparedStatement.executeQuery();
            while (resultSet.next()) {
                T instance = fromResultSet(clazz, resultSet);
                results.add(instance);
            }

            T[] array = (T[]) Array.newInstance(clazz, results.size());
            return results.toArray(array);
        } catch (Exception e) {
            e.printStackTrace();
            return (T[]) Array.newInstance(clazz, 0);
        }
    }

    @Override
    public <T> T[] query(Class<T> clazz, String[] column, String[] value) {
        if (column == null || value == null) {
            throw new IllegalArgumentException("Cannot read with null column or value.");
        }

        String tableName = getTableName(clazz);

        String query = "SELECT * FROM " + tableName + " WHERE ";
        StringBuilder whereClause = new StringBuilder();
        for (int i = 0; i < column.length; i++) {
            whereClause.append(column[i]).append(" = ?");
            if (i < column.length - 1) {
                whereClause.append(" AND ");
            }
        }
        query += whereClause + ";";

        List<T> results = new ArrayList<>();
        try (Connection connection = dataSource.getConnection()) {
            var preparedStatement = connection.prepareStatement(query);
            for (int i = 0; i < value.length; i++) {
                preparedStatement.setObject(i + 1, value[i]);
            }
            var resultSet = preparedStatement.executeQuery();
            while (resultSet.next()) {
                T instance = fromResultSet(clazz, resultSet);
                results.add(instance);
            }

            T[] array = (T[]) Array.newInstance(clazz, results.size());
            return results.toArray(array);
        } catch (Exception e) {
            e.printStackTrace();
            return (T[]) Array.newInstance(clazz, 0);
        }
    }

    @Override
    public <T> T[] query(Class<T> clazz, String query) {
        try (Connection connection = dataSource.getConnection()) {
            var preparedStatement = connection.prepareStatement(query);
            var resultSet = preparedStatement.executeQuery();

            List<T> results = new ArrayList<>();
            while (resultSet.next()) {
                T instance = fromResultSet(clazz, resultSet);
                results.add(instance);
            }
            T[] array = (T[]) Array.newInstance(clazz, results.size());
            return results.toArray(array);
        } catch (Exception e) {
            e.printStackTrace();
        }
        return (T[]) Array.newInstance(clazz, 0);
    }

    @Override
    public Map[] queryRaw(String query) {
        try (Connection connection = dataSource.getConnection()) {
            var preparedStatement = connection.prepareStatement(query);
            var resultSet = preparedStatement.executeQuery();

            List<Map<String, Object>> results = new ArrayList<>();
            var metaData = resultSet.getMetaData();
            int columnCount = metaData.getColumnCount();
            while (resultSet.next()) {
                Map<String, Object> row = new HashMap<>();
                for (int i = 1; i <= columnCount; i++) {
                    String columnName = metaData.getColumnName(i);
                    Object value = resultSet.getObject(i);
                    row.put(columnName, value);
                }
                results.add(row);
            }
            return results.toArray(new Map[0]);
        } catch (Exception e) {
            e.printStackTrace();
        }
        return new Map[0];
    }

    private <T> T fromResultSet(Class<T> clazz, ResultSet resultSet) throws Exception {
        T instance = clazz.getDeclaredConstructor().newInstance();
        Field[] fields = getAllFields(clazz);
        for (Field field : fields) {
            DaoColumn daoColumn = field.getAnnotation(DaoColumn.class);
            if (daoColumn != null) {
                if (field.getType() == boolean.class || field.getType() == Boolean.class) {
                    int intValue = resultSet.getInt(daoColumn.name().isEmpty() ? field.getName() : daoColumn.name());
                    field.set(instance, intValue != 0);
                    continue;
                }
                field.set(instance, resultSet.getObject(daoColumn.name().isEmpty() ? field.getName() : daoColumn.name()));
            }
        }
        return instance;
    }
}


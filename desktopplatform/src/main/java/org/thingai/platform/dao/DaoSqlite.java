package org.thingai.platform.dao;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.thingai.base.dao.Dao;
import org.thingai.base.dao.annotations.DaoColumn;
import org.thingai.base.dao.annotations.DaoTable;
import org.thingai.base.dao.exceptions.DaoException;
import org.thingai.base.dao.exceptions.DaoQueryException;
import org.thingai.base.dao.exceptions.DaoTransactionException;
import org.thingai.base.log.ILog;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;

public class DaoSqlite implements Dao {
    private static final String TAG = "DaoSqlite";
    private final HikariDataSource dataSource;
    private final String dbPath;
    private final ThreadLocal<Connection> transactionConnection = new ThreadLocal<>();

    public DaoSqlite(String dbPath) {
        this.dbPath = dbPath;
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl("jdbc:sqlite:" + dbPath);
        config.setDriverClassName("org.sqlite.JDBC");
        config.setMaximumPoolSize(10);
        config.setConnectionTimeout(30000);
        config.setIdleTimeout(600000);
        config.setMaxLifetime(1800000);
        this.dataSource = new HikariDataSource(config);
    }

    public void close() {
        if (dataSource != null && !dataSource.isClosed()) {
            dataSource.close();
        }
    }

    /**
     * Get a connection for the current thread. If a transaction is active, returns the transaction connection.
     * Otherwise, gets a new connection from the pool.
     */
    private Connection getConnection() throws SQLException {
        Connection conn = transactionConnection.get();
        if (conn != null && !conn.isClosed()) {
            return conn;
        }
        return dataSource.getConnection();
    }

    /**
     * Close the connection only if not in a transaction.
     */
    private void closeConnection(Connection conn) {
        if (transactionConnection.get() == null && conn != null) {
            try {
                if (!conn.isClosed()) {
                    conn.close();
                }
            } catch (SQLException e) {
                ILog.e(TAG, "Failed to close connection: ", e.getMessage());
            }
        }
    }

    /**
     * Helper method to safely close a PreparedStatement.
     */
    private void closeStatement(PreparedStatement stmt) {
        if (stmt != null) {
            try {
                stmt.close();
            } catch (SQLException e) {
                ILog.e(TAG, "Failed to close statement: ", e.getMessage());
            }
        }
    }

    /**
     * Helper method to safely close a ResultSet.
     */
    private void closeResultSet(ResultSet rs) {
        if (rs != null) {
            try {
                rs.close();
            } catch (SQLException e) {
                ILog.e(TAG, "Failed to close result set: ", e.getMessage());
            }
        }
    }

    private static Field[] getAllFields(Class clazz) {
        List<Field> fields = new ArrayList<>();
        while (clazz != null) {
            fields.addAll(Arrays.asList(clazz.getDeclaredFields()));
            clazz = clazz.getSuperclass();
        }

        // Filter out fields that are not annotated with DaoColumn
        fields.removeIf(field -> !field.isAnnotationPresent(DaoColumn.class));

        return fields.toArray(new Field[0]);
    }

    private <T> T fromResultSet(Class<T> clazz, ResultSet resultSet) throws Exception {
        T instance = clazz.getDeclaredConstructor().newInstance();
        Field[] fields = getAllFields(clazz);
        for (Field field : fields) {
            DaoColumn daoColumn = field.getAnnotation(DaoColumn.class);
            if (daoColumn != null) {
                field.setAccessible(true);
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

    @Override
    public void executeTransaction(DaoTransaction transaction) throws DaoException {
        if (transactionConnection.get() != null) {
            throw new DaoTransactionException("Nested transactions are not supported");
        }

        Connection conn = null;
        try {
            conn = dataSource.getConnection();
            conn.setAutoCommit(false);
            transactionConnection.set(conn);

            ILog.d(TAG, "Transaction started");
            transaction.execute(this);

            conn.commit();
            ILog.d(TAG, "Transaction committed successfully");
        } catch (Exception e) {
            ILog.e(TAG, "Transaction failed, rolling back: ", e.getMessage());
            if (conn != null) {
                try {
                    conn.rollback();
                    ILog.d(TAG, "Transaction rolled back successfully");
                } catch (SQLException rollbackEx) {
                    ILog.e(TAG, "Failed to rollback transaction: ", rollbackEx.getMessage());
                    throw new DaoTransactionException("Transaction rollback failed", rollbackEx);
                }
            }
            throw new DaoTransactionException("Transaction execution failed: " + e.getMessage(), e);
        } finally {
            transactionConnection.remove();
            if (conn != null) {
                try {
                    conn.setAutoCommit(true);
                    conn.close();
                } catch (SQLException e) {
                    ILog.e(TAG, "Failed to close transaction connection: ", e.getMessage());
                }
            }
        }
    }

    @Override
    public void initDao(Class[] classes) {
        ILog.d(TAG, "Initializing SQLite DAO with database at: ", dbPath);
        for (Class clazz : classes) {
            DaoTable daoTable = (DaoTable) clazz.getAnnotation(DaoTable.class);
            StringBuilder query = new StringBuilder("CREATE TABLE IF NOT EXISTS ");
            if (daoTable != null) {
                query.append(daoTable.name());
            } else {
                query.append(clazz.getSimpleName());
            }
            query.append(" (");

            Field[] fields = getAllFields(clazz);
            for (Field field : fields) {
                DaoColumn daoColumn = field.getAnnotation(DaoColumn.class);
                if (daoColumn != null) {
                    if (daoColumn.name().isEmpty()) {
                        query.append(field.getName()).append(" ");
                    } else {
                        query.append(daoColumn.name()).append(" ");
                    }

                    // column type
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

                    // constrains
                    if (daoColumn.primaryKey()) {
                        query.append(" PRIMARY KEY");
                    }
                    if (!daoColumn.nullable()) {
                        query.append(" NOT NULL");
                    }
                    if (daoColumn.unique()) {
                        query.append(" UNIQUE");
                    }
                    if (daoColumn.autoIncrement()) {
                        query.append(" AUTOINCREMENT");
                    }
                    if (!daoColumn.defaultValue().isEmpty()) {
                        query.append(" DEFAULT ").append(daoColumn.defaultValue()).append(" ");
                    }
                }
                query.append(", ");
            }

            // Remove trailing comma and space
            if (query.toString().endsWith(", ")) {
                query = new StringBuilder(query.substring(0, query.length() - 2));
            }
            query.append(");");
            ILog.d(TAG, "Executing query: ", query.toString());

            // execute query
            try (Connection connection = dataSource.getConnection()) {
                if (connection != null && !connection.isClosed()) {
                    var statement = connection.createStatement();
                    statement.executeUpdate(query.toString());
                } else {
                    throw new IllegalStateException("Database connection is not established.");
                }
            } catch (Exception e) {
                ILog.e(TAG, "Failed to initialize table for class ", clazz.getName(), " with error: ", e.getMessage());
            }
        }

    }

    @Override
    public <T> void insertOrUpdate(T t) throws DaoException {
        Class<?> clazz = t.getClass();
        if (t == null) {
            throw new IllegalArgumentException("Cannot insert null object.");
        }
        String query = "INSERT OR REPLACE INTO " + clazz.getAnnotation(DaoTable.class).name() + " (";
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

        Connection connection = null;
        PreparedStatement preparedStatement = null;
        try {
            connection = getConnection();
            preparedStatement = connection.prepareStatement(query);
            int index = 1;
            for (Field field : fields) {
                DaoColumn daoColumn = field.getAnnotation(DaoColumn.class);
                if (daoColumn != null) {
                    field.setAccessible(true);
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

            preparedStatement.executeUpdate();
        } catch (SQLException e) {
            ILog.e(TAG, "Failed to insert or update record for object of class ", clazz.getName(), " with error: ", e.getMessage());
            throw new DaoQueryException("Failed to insert or update record: " + e.getMessage(), e);
        } catch (Exception e) {
            ILog.e(TAG, "Failed to insert or update record for object of class ", clazz.getName(), " with error: ", e.getMessage());
            throw new DaoException("Failed to insert or update record: " + e.getMessage(), e);
        } finally {
            closeStatement(preparedStatement);
            closeConnection(connection);
        }
    }

    @Override
    public <T> void insertOrUpdate(Class<T> clazz, T t) throws DaoException {
        if (t == null) {
            throw new IllegalArgumentException("Cannot insert null object.");
        }
        String query = "INSERT OR REPLACE INTO " + clazz.getAnnotation(DaoTable.class).name() + " (";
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

        Connection connection = null;
        PreparedStatement preparedStatement = null;
        try {
            connection = getConnection();
            preparedStatement = connection.prepareStatement(query);
            int index = 1;
            for (Field field : fields) {
                DaoColumn daoColumn = field.getAnnotation(DaoColumn.class);
                if (daoColumn != null) {
                    field.setAccessible(true);
                    Object value = field.get(t);
                    preparedStatement.setObject(index++, value);
                }
            }
            ILog.d(TAG, "Executing query: ", preparedStatement.toString());

            preparedStatement.executeUpdate();
        } catch (SQLException e) {
            ILog.e(TAG, "Failed to insert or update record for object of class ", clazz.getName(), " with error: ", e.getMessage());
            throw new DaoQueryException("Failed to insert or update record: " + e.getMessage(), e);
        } catch (Exception e) {
            ILog.e(TAG, "Failed to insert or update record for object of class ", clazz.getName(), " with error: ", e.getMessage());
            throw new DaoException("Failed to insert or update record: " + e.getMessage(), e);
        } finally {
            closeStatement(preparedStatement);
            closeConnection(connection);
        }
    }

    @Override
    public <T> void insertBatch(T[] t) throws DaoException {
        if (t == null || t.length == 0) {
            return;
        }

        // Use transaction for batch insert to ensure atomicity
        executeTransaction(dao -> {
            for (T item : t) {
                insertOrUpdate(item);
            }
        });
    }

    @Override
    public <T> T[] readAll(Class<T> clazz) throws DaoException {
        String query = "SELECT * FROM " + clazz.getAnnotation(DaoTable.class).name() + ";";
        ILog.d(TAG, "Executing query: " + query);
        List<T> results = new ArrayList<>();
        
        Connection connection = null;
        PreparedStatement preparedStatement = null;
        ResultSet resultSet = null;
        try {
            connection = getConnection();
            preparedStatement = connection.prepareStatement(query);
            resultSet = preparedStatement.executeQuery();
            while (resultSet.next()) {
                T instance = clazz.getDeclaredConstructor().newInstance();
                Field[] fields = getAllFields(clazz);
                for (Field field : fields) {
                    DaoColumn daoColumn = field.getAnnotation(DaoColumn.class);
                    if (daoColumn != null) {
                        field.setAccessible(true);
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
        } catch (SQLException e) {
            ILog.e(TAG, "Failed to read all records for class ", clazz.getName(), " with error: ", e.getMessage());
            throw new DaoQueryException("Failed to read all records: " + e.getMessage(), e);
        } catch (Exception e) {
            ILog.e(TAG, "Failed to read all records for class ", clazz.getName(), " with error: ", e.getMessage());
            throw new DaoException("Failed to read all records: " + e.getMessage(), e);
        } finally {
            closeResultSet(resultSet);
            closeStatement(preparedStatement);
            closeConnection(connection);
        }
    }

    @Override
    public <T> void insert(T t) throws DaoException {
        if (t == null) {
            throw new IllegalArgumentException("Cannot insert null object.");
        }
        String query = "INSERT INTO " + t.getClass().getAnnotation(DaoTable.class).name() + " (";
        StringBuilder columns = new StringBuilder();
        StringBuilder placeholders = new StringBuilder();

        Field[] fields = getAllFields(t.getClass());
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

        Connection connection = null;
        PreparedStatement preparedStatement = null;
        try {
            connection = getConnection();
            preparedStatement = connection.prepareStatement(query);
            int index = 1;
            for (Field field : fields) {
                DaoColumn daoColumn = field.getAnnotation(DaoColumn.class);
                if (daoColumn != null) {
                    field.setAccessible(true);
                    Object value = field.get(t);
                    preparedStatement.setObject(index++, value);
                }
            }
            ILog.d(TAG, "Executing query: ", preparedStatement.toString());

            preparedStatement.executeUpdate();
        } catch (SQLException e) {
            ILog.e(TAG, "Failed to insert record for object of class ", t.getClass().getName(), " with error: ", e.getMessage());
            throw new DaoQueryException("Failed to insert record: " + e.getMessage(), e);
        } catch (Exception e) {
            ILog.e(TAG, "Failed to insert record for object of class ", t.getClass().getName(), " with error: ", e.getMessage());
            throw new DaoException("Failed to insert record: " + e.getMessage(), e);
        } finally {
            closeStatement(preparedStatement);
            closeConnection(connection);
        }
    }

    @Override
    public <T> void insert(Class<T> aClass, T t) throws DaoException {
        if (t == null) {
            throw new IllegalArgumentException("Cannot insert null object.");
        }
        String query = "INSERT INTO " + aClass.getAnnotation(DaoTable.class).name() + " (";
        StringBuilder columns = new StringBuilder();
        StringBuilder placeholders = new StringBuilder();

        Field[] fields = getAllFields(aClass);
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

        Connection connection = null;
        PreparedStatement preparedStatement = null;
        try {
            connection = getConnection();
            preparedStatement = connection.prepareStatement(query);
            int index = 1;
            for (Field field : fields) {
                DaoColumn daoColumn = field.getAnnotation(DaoColumn.class);
                if (daoColumn != null) {
                    field.setAccessible(true);
                    Object value = field.get(t);
                    preparedStatement.setObject(index++, value);
                }
            }
            ILog.d(TAG, "Executing query: ", preparedStatement.toString());

            preparedStatement.executeUpdate();
        } catch (SQLException e) {
            ILog.e(TAG, "Failed to insert record for object of class ", aClass.getName(), " with error: ", e.getMessage());
            throw new DaoQueryException("Failed to insert record: " + e.getMessage(), e);
        } catch (Exception e) {
            ILog.e(TAG, "Failed to insert record for object of class ", aClass.getName(), " with error: ", e.getMessage());
            throw new DaoException("Failed to insert record: " + e.getMessage(), e);
        } finally {
            closeStatement(preparedStatement);
            closeConnection(connection);
        }
    }

    @Override
    public <T, K> void delete(Class<T> clazz, K id) throws DaoException {
        if (id == null) {
            throw new IllegalArgumentException("Cannot delete with null id.");
        }

        String query = "DELETE FROM " + clazz.getAnnotation(DaoTable.class).name() + " WHERE id = ?;";
        Connection connection = null;
        PreparedStatement preparedStatement = null;
        try {
            connection = getConnection();
            preparedStatement = connection.prepareStatement(query);
            preparedStatement.setObject(1, id);
            preparedStatement.executeUpdate();
        } catch (SQLException e) {
            ILog.e(TAG, "Failed to delete record with id ", id.toString(), " for class ", clazz.getName(), " with error: ", e.getMessage());
            throw new DaoQueryException("Failed to delete record: " + e.getMessage(), e);
        } finally {
            closeStatement(preparedStatement);
            closeConnection(connection);
        }
    }

    @Override
    public <T> void delete(T t) throws DaoException {
        String query = "DELETE FROM " + t.getClass().getAnnotation(DaoTable.class).name();
        String whereClause = " WHERE ";
        Field[] fields = getAllFields(t.getClass());
        List<Object> values = new ArrayList<>();
        for (Field field : fields) {
            DaoColumn daoColumn = field.getAnnotation(DaoColumn.class);
            if (daoColumn != null && daoColumn.primaryKey()) {
                whereClause += (daoColumn.name().isEmpty() ? field.getName() : daoColumn.name()) + " = ? AND ";
                field.setAccessible(true);
                try {
                    values.add(field.get(t));
                } catch (IllegalAccessException e) {
                    ILog.e(TAG, "Failed to access primary key field ", field.getName(), " of class ", t.getClass().getName(), " with error: ", e.getMessage());
                    throw new DaoException("Failed to access primary key field: " + e.getMessage(), e);
                }
            }

        }
        // Remove trailing " AND "
        if (whereClause.endsWith(" AND ")) {
            whereClause = whereClause.substring(0, whereClause.length() - 5);
        }
        query += whereClause + ";";
        
        Connection connection = null;
        PreparedStatement preparedStatement = null;
        try {
            connection = getConnection();
            preparedStatement = connection.prepareStatement(query);
            for (int i = 0; i < values.size(); i++) {
                preparedStatement.setObject(i + 1, values.get(i));
            }
            preparedStatement.executeUpdate();
        } catch (SQLException e) {
            ILog.e(TAG, "Failed to delete record for object of class ", t.getClass().getName(), " with error: ", e.getMessage());
            throw new DaoQueryException("Failed to delete record: " + e.getMessage(), e);
        } finally {
            closeStatement(preparedStatement);
            closeConnection(connection);
        }
    }

    @Override
    public <T> void deleteByColumn(Class<T> clazz, String column, String value) throws DaoException {
        String query = "DELETE FROM " + clazz.getAnnotation(DaoTable.class).name() + " WHERE " + column + " = ?;";
        Connection connection = null;
        PreparedStatement preparedStatement = null;
        try {
            connection = getConnection();
            preparedStatement = connection.prepareStatement(query);
            preparedStatement.setObject(1, value);
            preparedStatement.executeUpdate();
        } catch (SQLException e) {
            ILog.e(TAG, "Failed to delete records by column ", column, " with value ", value, " for class ", clazz.getName(), " with error: ", e.getMessage());
            throw new DaoQueryException("Failed to delete records by column: " + e.getMessage(), e);
        } finally {
            closeStatement(preparedStatement);
            closeConnection(connection);
        }
    }

    @Override
    public <T> void deleteAll(Class<T> clazz) throws DaoException {
        String query = "DELETE FROM " + clazz.getAnnotation(DaoTable.class).name() + ";";
        Connection connection = null;
        PreparedStatement preparedStatement = null;
        try {
            connection = getConnection();
            preparedStatement = connection.prepareStatement(query);
            preparedStatement.executeUpdate();
        } catch (SQLException e) {
            ILog.e(TAG, "Failed to delete all records for class ", clazz.getName(), " with error: ", e.getMessage());
            throw new DaoQueryException("Failed to delete all records: " + e.getMessage(), e);
        } finally {
            closeStatement(preparedStatement);
            closeConnection(connection);
        }
    }

    @Override
    public <T> T[] query(Class<T> clazz, String column, String value) throws DaoException {
        if (column == null || value == null) {
            throw new IllegalArgumentException("Cannot read with null column or value.");
        }

        String query = "SELECT * FROM " + clazz.getAnnotation(DaoTable.class).name() + " WHERE " + column + " = ?;";
        List<T> results = new ArrayList<>();
        
        Connection connection = null;
        PreparedStatement preparedStatement = null;
        ResultSet resultSet = null;
        try {
            connection = getConnection();
            preparedStatement = connection.prepareStatement(query);
            preparedStatement.setObject(1, value);
            resultSet = preparedStatement.executeQuery();
            while (resultSet.next()) {
                T instance = fromResultSet(clazz, resultSet);
                results.add(instance);
            }

            T[] array = (T[]) Array.newInstance(clazz, results.size());
            return results.toArray(array);
        } catch (SQLException e) {
            ILog.e(TAG, "Failed to query records by column with error: " + e.getMessage());
            throw new DaoQueryException("Failed to query records by column: " + e.getMessage(), e);
        } catch (Exception e) {
            ILog.e(TAG, "Failed to query records by column with error: " + e.getMessage());
            throw new DaoException("Failed to query records by column: " + e.getMessage(), e);
        } finally {
            closeResultSet(resultSet);
            closeStatement(preparedStatement);
            closeConnection(connection);
        }
    }

    @Override
    public <T> T[] query(Class<T> clazz, String[] column, String[] value) throws DaoException {
        if (column == null || value == null) {
            throw new IllegalArgumentException("Cannot read with null column or value.");
        }

        String query = "SELECT * FROM " + clazz.getAnnotation(DaoTable.class).name() + " WHERE ";
        StringBuilder whereClause = new StringBuilder();
        for (int i = 0; i < column.length; i++) {
            whereClause.append(column[i]).append(" = ?");
            if (i < column.length - 1) {
                whereClause.append(" AND ");
            }
        }
        query += whereClause + ";";

        List<T> results = new ArrayList<>();
        Connection connection = null;
        PreparedStatement preparedStatement = null;
        ResultSet resultSet = null;
        try {
            connection = getConnection();
            preparedStatement = connection.prepareStatement(query);
            for (int i = 0; i < value.length; i++) {
                preparedStatement.setObject(i + 1, value[i]);
            }
            resultSet = preparedStatement.executeQuery();
            while (resultSet.next()) {
                T instance = fromResultSet(clazz, resultSet);
                results.add(instance);
            }

            T[] array = (T[]) Array.newInstance(clazz, results.size());
            return results.toArray(array);
        } catch (SQLException e) {
            ILog.e(TAG, "Failed to query records with error: " + e.getMessage());
            throw new DaoQueryException("Failed to query records: " + e.getMessage(), e);
        } catch (Exception e) {
            ILog.e(TAG, "Failed to query records with error: " + e.getMessage());
            throw new DaoException("Failed to query records: " + e.getMessage(), e);
        } finally {
            closeResultSet(resultSet);
            closeStatement(preparedStatement);
            closeConnection(connection);
        }
    }

    @Override
    public <T> T[] query(Class<T> clazz, String query) throws DaoException {
        Connection connection = null;
        PreparedStatement preparedStatement = null;
        ResultSet resultSet = null;
        try {
            connection = getConnection();
            preparedStatement = connection.prepareStatement(query);
            resultSet = preparedStatement.executeQuery();

            List<T> results = new ArrayList<>();
            while (resultSet.next()) {
                T instance = fromResultSet(clazz, resultSet);
                results.add(instance);
            }
            T[] array = (T[]) Array.newInstance(clazz, results.size());
            return results.toArray(array);
        } catch (SQLException e) {
            ILog.e(TAG, "Failed to execute raw query with error: " + e.getMessage());
            throw new DaoQueryException("Failed to execute raw query: " + e.getMessage(), e);
        } catch (Exception e) {
            ILog.e(TAG, "Failed to execute raw query with error: " + e.getMessage());
            throw new DaoException("Failed to execute raw query: " + e.getMessage(), e);
        } finally {
            closeResultSet(resultSet);
            closeStatement(preparedStatement);
            closeConnection(connection);
        }
    }

    @Override
    public Map[] queryRaw(String query) throws DaoException {
        Connection connection = null;
        PreparedStatement preparedStatement = null;
        ResultSet resultSet = null;
        try {
            connection = getConnection();
            preparedStatement = connection.prepareStatement(query);
            resultSet = preparedStatement.executeQuery();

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
        } catch (SQLException e) {
            ILog.e(TAG, "Failed to execute raw query with error: " + e.getMessage());
            throw new DaoQueryException("Failed to execute raw query: " + e.getMessage(), e);
        } finally {
            closeResultSet(resultSet);
            closeStatement(preparedStatement);
            closeConnection(connection);
        }
    }
}


package org.thingai.sdk.ai.vector.dao;

import org.thingai.base.dao.annotations.DaoColumn;
import org.thingai.base.dao.annotations.DaoTable;
import org.thingai.base.dao.exceptions.DaoQueryException;
import org.thingai.base.log.ILog;
import org.thingai.platform.dao.DaoSqlite;
import org.thingai.sdk.ai.vector.NativeVectorExtension;
import org.thingai.sdk.ai.vector.define.DistanceMetric;
import org.thingai.sdk.ai.vector.define.VectorSearchResult;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;

/**
 * SQLite DAO with a loadable vector extension wired into the connection pool.
 *
 * <p>All pooled connections are initialized with {@code SELECT load_extension(...)} by the
 * parent {@link DaoSqlite} — callers do not need to re-load the extension per query.
 */
public class DaoVectorSqlite extends DaoSqlite {
    private static final String TAG = "DaoVectorSqlite";

    /**
     * Use the native vector extension bundled inside {@code aisdk.jar}. Extracts the
     * correct binary for the current OS/arch on first call and reuses it thereafter.
     */
    public DaoVectorSqlite(String dbPath) {
        super(dbPath, NativeVectorExtension.extract());
    }

    /**
     * Use a caller-supplied extension base path (no platform suffix — SQLite appends
     * {@code .so} / {@code .dll} / {@code .dylib}). Use this when shipping your own
     * native build or running air-gapped.
     */
    public DaoVectorSqlite(String dbPath, String extPath) {
        super(dbPath, extPath);
    }

    // -------------------------------------------------------------------------
    // Override — embedding-aware field binding
    // -------------------------------------------------------------------------

    /**
     * Extends the parent's field binding to serialize {@code @DaoEmbedding float[]} fields
     * as little-endian IEEE 754 byte arrays (BLOB) instead of relying on generic
     * {@code setObject}.
     */
    @Override
    protected <T> void bindFields(PreparedStatement ps, Field[] fields, T t) throws Exception {
        int index = 1;
        for (Field field : fields) {
            DaoColumn daoColumn = field.getAnnotation(DaoColumn.class);
            if (daoColumn == null) continue;

            DaoEmbedding daoEmbedding = field.getAnnotation(DaoEmbedding.class);
            if (daoEmbedding != null) {
                float[] vector = (float[]) field.get(t);
                if (vector != null) {
                    ps.setBytes(index++, convertFloatsToBytes(vector));
                } else {
                    ps.setNull(index++, Types.BLOB);
                }
            } else if (field.getType() == boolean.class || field.getType() == Boolean.class) {
                Boolean boolValue = (Boolean) field.get(t);
                ps.setObject(index++, boolValue != null && boolValue ? 1 : 0);
            } else {
                ps.setObject(index++, field.get(t));
            }
        }
    }

    // -------------------------------------------------------------------------
    // Override — embedding-aware result set mapping
    // -------------------------------------------------------------------------

    /**
     * Extends the parent's result set mapping to deserialize BLOB columns annotated with
     * {@code @DaoEmbedding} back into {@code float[]} arrays.
     */
    @Override
    protected <T> T fromResultSet(Class<T> clazz, ResultSet resultSet) throws DaoQueryException {
        try {
            T instance = clazz.getDeclaredConstructor().newInstance();
            for (Field field : getAllFields(clazz)) {
                DaoColumn daoColumn = field.getAnnotation(DaoColumn.class);
                if (daoColumn != null) {
                    String colName = daoColumn.name().isEmpty() ? field.getName() : daoColumn.name();
                    DaoEmbedding daoEmbedding = field.getAnnotation(DaoEmbedding.class);
                    if (daoEmbedding != null) {
                        byte[] bytes = resultSet.getBytes(colName);
                        field.set(instance, bytes != null ? convertBytesToFloats(bytes) : null);
                    } else if (field.getType() == boolean.class || field.getType() == Boolean.class) {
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

    // -------------------------------------------------------------------------
    // Public — vector search initialization
    // -------------------------------------------------------------------------

    /**
     * Register a vector column with the extension (creates the virtual index).
     * Must be called once per vector column after {@code initDao}.
     *
     * @throws IllegalArgumentException if {@code columnName} does not match any
     *         {@code @DaoColumn} on the entity, or if {@code @DaoTable} is missing
     */
    public <T> void initVectorSearch(Class<T> clazz, String columnName, int dimension, DistanceMetric distanceMetric) {
        String tableName = resolveTableName(clazz);
        validateColumnName(clazz, columnName);

        DistanceMetric metric = (distanceMetric == null || distanceMetric == DistanceMetric.DEFAULT)
                ? DistanceMetric.L2
                : distanceMetric;

        String type = "type=FLOAT32, dimension=" + dimension + ",distance=" + metric.name();
        String initQuery     = "SELECT vector_init('" + tableName + "', '" + columnName + "', '" + type + "');";
        String quantizeQuery = "SELECT vector_quantize('" + tableName + "', '" + columnName + "');";

        try (Connection connection = this.dataSource.getConnection();
             Statement stmt = connection.createStatement()) {
            ILog.d(TAG, "vector_init: ", initQuery);
            stmt.execute(initQuery);
            // vector_quantize must be called after vector_init and after data has been inserted.
            // It builds the quantization table required by vector_quantize_scan.
            ILog.d(TAG, "vector_quantize: ", quantizeQuery);
            stmt.execute(quantizeQuery);
        } catch (Exception e) {
            throw new DaoQueryException("vector_init failed for: " + tableName + "." + columnName, e);
        }
    }

    // -------------------------------------------------------------------------
    // Public — vector similarity search
    // -------------------------------------------------------------------------

    /**
     * KNN search using the quantized index built by {@link #initVectorSearch}.
     *
     * <p>Issues:
     * <pre>
     *   SELECT e.*, v.distance
     *   FROM &lt;table&gt; AS e
     *   JOIN vector_quantize_scan('&lt;table&gt;', '&lt;col&gt;', ?, &lt;topK&gt;) AS v ON e.&lt;pk&gt; = v.rowid
     * </pre>
     *
     * @param clazz       entity class annotated with {@code @DaoTable}
     * @param columnName  the vector column name registered via {@link #initVectorSearch}
     * @param queryVector query embedding; must have the same dimension as the index
     * @param topK        maximum number of nearest neighbors to return
     * @return array of {@link VectorSearchResult} ordered by ascending distance
     * @throws IllegalArgumentException if {@code columnName} is not a valid {@code @DaoColumn}
     * @throws DaoQueryException        on SQL or deserialization failure
     */
    @SuppressWarnings("unchecked")
    public <T> VectorSearchResult<T>[] searchVectors(Class<T> clazz, String columnName, float[] queryVector, int topK) {
        String tableName = resolveTableName(clazz);
        validateColumnName(clazz, columnName);

        // vector_quantize_scan always returns the SQLite internal rowid — join on rowid directly
        // rather than the logical PK so it works for any column type.
        String sql = "SELECT e.*, v.distance FROM " + tableName + " AS e"
                + " JOIN vector_quantize_scan('" + tableName + "', '" + columnName + "', ?, " + topK + ") AS v"
                + " ON e.rowid = v.rowid;";

        ILog.d(TAG, "searchVectors: ", sql);
        return executeVectorScan(clazz, sql, queryVector);
    }

    /**
     * Streaming KNN search — omits {@code k} from {@code vector_quantize_scan} and delegates
     * filtering and limit to SQL. This lets you apply arbitrary {@code WHERE} predicates before
     * cutting off results, which avoids post-filtering a fixed-size candidate list.
     *
     * <p>Issues:
     * <pre>
     *   SELECT e.*, v.distance
     *   FROM &lt;table&gt; AS e
     *   JOIN vector_quantize_scan('&lt;table&gt;', '&lt;col&gt;', ?) AS v ON e.&lt;pk&gt; = v.rowid
     *   &lt;whereClause&gt;
     *   LIMIT &lt;limit&gt;
     * </pre>
     *
     * @param clazz       entity class annotated with {@code @DaoTable}
     * @param columnName  the vector column name registered via {@link #initVectorSearch}
     * @param queryVector query embedding; must have the same dimension as the index
     * @param whereClause optional SQL {@code WHERE} clause (e.g. {@code "WHERE e.label = 'cat'"}),
     *                    or {@code null} / empty string to apply no filter
     * @param limit       maximum rows to return (maps to SQL {@code LIMIT})
     * @return array of {@link VectorSearchResult} ordered by ascending distance
     * @throws IllegalArgumentException if {@code columnName} is not a valid {@code @DaoColumn}
     * @throws DaoQueryException        on SQL or deserialization failure
     */
    @SuppressWarnings("unchecked")
    public <T> VectorSearchResult<T>[] searchVectorsStreaming(Class<T> clazz, String columnName, float[] queryVector, String whereClause, int limit) {
        String tableName = resolveTableName(clazz);
        validateColumnName(clazz, columnName);

        StringBuilder sql = new StringBuilder();
        sql.append("SELECT e.*, v.distance FROM ").append(tableName).append(" AS e")
           .append(" JOIN vector_quantize_scan('")
           .append(tableName).append("', '").append(columnName).append("', ?) AS v")
           .append(" ON e.rowid = v.rowid");
        if (whereClause != null && !whereClause.trim().isEmpty()) {
            sql.append(' ').append(whereClause.trim());
        }
        sql.append(" LIMIT ").append(limit).append(';');

        ILog.d(TAG, "searchVectorsStreaming: ", sql.toString());
        return executeVectorScan(clazz, sql.toString(), queryVector);
    }

    // -------------------------------------------------------------------------
    // Private — shared scan executor
    // -------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    private <T> VectorSearchResult<T>[] executeVectorScan(Class<T> clazz, String sql, float[] queryVector) {
        List<VectorSearchResult<T>> results = new ArrayList<>();
        try (Connection connection = this.dataSource.getConnection();
             PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setBytes(1, convertFloatsToBytes(queryVector));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    T entity = fromResultSet(clazz, rs);
                    double distance = rs.getDouble("distance");
                    results.add(new VectorSearchResult<>(entity, distance));
                }
            }
        } catch (Exception e) {
            throw new DaoQueryException("vector scan failed for: " + clazz.getSimpleName(), e);
        }
        VectorSearchResult<T>[] array =
                (VectorSearchResult<T>[]) Array.newInstance(VectorSearchResult.class, results.size());
        return results.toArray(array);
    }

    // -------------------------------------------------------------------------
    // Private — reflection helpers
    // -------------------------------------------------------------------------

    private static String resolveTableName(Class<?> clazz) {
        DaoTable daoTable = clazz.getAnnotation(DaoTable.class);
        if (daoTable == null) {
            throw new IllegalArgumentException("Class " + clazz.getSimpleName() + " is missing @DaoTable annotation.");
        }
        return daoTable.name();
    }

    private static void validateColumnName(Class<?> clazz, String columnName) {
        for (Field f : getAllFields(clazz)) {
            DaoColumn col = f.getAnnotation(DaoColumn.class);
            if (col != null) {
                String name = col.name().isEmpty() ? f.getName() : col.name();
                if (name.equals(columnName)) return;
            }
        }
        throw new IllegalArgumentException(
                "No @DaoColumn named '" + columnName + "' on " + clazz.getSimpleName());
    }

    /**
     * Returns the column name of the field marked {@code primaryKey = true}.
     * Falls back to {@code "id"} if the entity has no explicit primary key annotation
     * (sqlite-vector always uses the SQLite rowid, so the PK join column must match).
     */
    private static String resolvePrimaryKeyColumn(Class<?> clazz) {
        for (Field f : getAllFields(clazz)) {
            DaoColumn col = f.getAnnotation(DaoColumn.class);
            if (col != null && col.primaryKey()) {
                return col.name().isEmpty() ? f.getName() : col.name();
            }
        }
        ILog.w("DaoVectorSqlite", "No @DaoColumn(primaryKey=true) on ", clazz.getSimpleName(), "; falling back to 'id'");
        return "id";
    }

    // -------------------------------------------------------------------------
    // Private — float ↔ byte conversion (little-endian IEEE 754)
    // -------------------------------------------------------------------------

    private static byte[] convertFloatsToBytes(float[] values) {
        byte[] bytes = new byte[values.length * 4];
        for (int i = 0; i < values.length; i++) {
            int intBits = Float.floatToIntBits(values[i]);
            bytes[i * 4]     = (byte) (intBits       & 0xFF);
            bytes[i * 4 + 1] = (byte) ((intBits >> 8)  & 0xFF);
            bytes[i * 4 + 2] = (byte) ((intBits >> 16) & 0xFF);
            bytes[i * 4 + 3] = (byte) ((intBits >> 24) & 0xFF);
        }
        return bytes;
    }

    private static float[] convertBytesToFloats(byte[] bytes) {
        float[] values = new float[bytes.length / 4];
        for (int i = 0; i < values.length; i++) {
            int intBits = (bytes[i * 4]     & 0xFF)
                        | ((bytes[i * 4 + 1] & 0xFF) << 8)
                        | ((bytes[i * 4 + 2] & 0xFF) << 16)
                        | ((bytes[i * 4 + 3] & 0xFF) << 24);
            values[i] = Float.intBitsToFloat(intBits);
        }
        return values;
    }
}

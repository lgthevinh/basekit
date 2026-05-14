package org.thingai.sdk.ai.vector.dao;

import org.thingai.base.dao.annotations.DaoColumn;
import org.thingai.base.dao.annotations.DaoTable;
import org.thingai.base.dao.exceptions.DaoQueryException;
import org.thingai.base.log.ILog;
import org.thingai.platform.dao.DaoSqlite;
import org.thingai.sdk.ai.vector.NativeVectorExtension;
import org.thingai.sdk.ai.vector.define.DistanceMetric;

import java.lang.reflect.Field;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Types;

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
        DaoTable daoTable = clazz.getAnnotation(DaoTable.class);
        if (daoTable == null) {
            throw new IllegalArgumentException("Class " + clazz.getSimpleName() + " is missing @DaoTable annotation.");
        }

        // Validate columnName against entity's declared @DaoColumn fields
        Field[] fields = getAllFields(clazz);
        boolean valid = false;
        for (Field f : fields) {
            DaoColumn col = f.getAnnotation(DaoColumn.class);
            if (col != null) {
                String name = col.name().isEmpty() ? f.getName() : col.name();
                if (name.equals(columnName)) {
                    valid = true;
                    break;
                }
            }
        }
        if (!valid) {
            throw new IllegalArgumentException(
                    "No @DaoColumn named '" + columnName + "' on " + clazz.getSimpleName());
        }

        String tableName = daoTable.name();

        DistanceMetric metric = (distanceMetric == null || distanceMetric == DistanceMetric.DEFAULT)
                ? DistanceMetric.L2
                : distanceMetric;

        String type = "type=FLOAT32, dimension=" + dimension + ",distance=" + metric.name();
        String query = "SELECT vector_init('" + tableName + "', '" + columnName + "', '" + type + "');";

        try (Connection connection = this.dataSource.getConnection();
             Statement stmt = connection.createStatement()) {
            ILog.d(TAG, "vector_init: ", query);
            stmt.execute(query);
        } catch (Exception e) {
            throw new DaoQueryException("vector_init failed for: " + tableName + "." + columnName, e);
        }
    }

    /**
     * KNN search over a registered vector column. Not yet implemented.
     */
    public <T> T[] searchVectors(Class<T> clazz, float[] queryVector, int topK) {
        throw new UnsupportedOperationException("searchVectors not yet implemented");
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

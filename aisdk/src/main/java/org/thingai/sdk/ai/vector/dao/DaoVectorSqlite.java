package org.thingai.sdk.ai.vector.dao;

import org.thingai.base.dao.annotations.DaoColumn;
import org.thingai.base.dao.annotations.DaoTable;
import org.thingai.base.dao.exceptions.DaoQueryException;
import org.thingai.base.dao.exceptions.DaoTransactionException;
import org.thingai.base.log.ILog;
import org.thingai.platform.dao.DaoSqlite;
import org.thingai.sdk.ai.vector.NativeVectorExtension;
import org.thingai.sdk.ai.vector.define.DistanceMetric;

import java.lang.reflect.Field;
import java.sql.Connection;
import java.sql.PreparedStatement;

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

    @Override
    public <T> void insertOrUpdate(T t) {
        if (t == null) {
            return;
        }
        Class<?> clazz = t.getClass();

        DaoTable daoTable = clazz.getAnnotation(DaoTable.class);
        if (daoTable == null) {
            throw new IllegalArgumentException("Class " + clazz.getSimpleName() + " is missing @DaoTable annotation.");
        }

        Field[] fields = getAllFields(clazz);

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

        String query = "INSERT OR REPLACE INTO " + daoTable.name() + " (" + columns + ") VALUES (" + placeholders + ");";

        try (Connection connection = this.dataSource.getConnection();
             PreparedStatement ps = connection.prepareStatement(query)) {
            int index = 1;
            for (Field field : fields) {
                DaoColumn daoColumn = field.getAnnotation(DaoColumn.class);
                if (daoColumn == null) continue;

                field.setAccessible(true);
                DaoEmbedding daoEmbedding = field.getAnnotation(DaoEmbedding.class);
                if (daoEmbedding != null) {
                    float[] vector = (float[]) field.get(t);
                    ps.setBytes(index++, convertFloatsToBytes(vector));
                } else {
                    ps.setObject(index++, field.get(t));
                }
            }

            ILog.d(TAG, "insertOrUpdate: ", ps.toString());
            ps.executeUpdate();
        } catch (Exception e) {
            throw new DaoTransactionException("insertOrUpdate failed for: " + clazz.getSimpleName(), e);
        }
    }

    /**
     * Register a vector column with the extension (creates the virtual index).
     * Must be called once per vector column after {@code initDao}.
     */
    public <T> void initVectorSearch(Class<T> clazz, String columnName, int dimension, DistanceMetric distanceMetric) {
        DaoTable daoTable = clazz.getAnnotation(DaoTable.class);
        if (daoTable == null) {
            throw new IllegalArgumentException("Class " + clazz.getSimpleName() + " is missing @DaoTable annotation.");
        }
        String tableName = daoTable.name();

        DistanceMetric metric = (distanceMetric == null || distanceMetric == DistanceMetric.DEFAULT)
                ? DistanceMetric.L2
                : distanceMetric;

        String type = "type=FLOAT32, dimension=" + dimension + ",distance=" + metric.name();
        String query = "SELECT vector_init('" + tableName + "', '" + columnName + "', '" + type + "');";

        try (Connection connection = this.dataSource.getConnection()) {
            ILog.d(TAG, "vector_init: ", query);
            connection.createStatement().execute(query);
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
}

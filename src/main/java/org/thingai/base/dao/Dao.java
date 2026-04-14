package org.thingai.base.dao;

import java.util.Map;

public interface Dao {
    /** Initialize tables with no migrations (assumes version 1 for all entities). */
    void initDao(Class[] classes);

    /** Initialize tables with explicit migrations for versioned entities. */
    void initDao(Class[] classes, Migration... migrations);

    <T> T[] readAll(Class<T> clazz);
    <T> void insertOrUpdate(T t);
    <T> void insertOrUpdate(Class<T> clazz, T t);
    <T> void insertBatch(T[] t);
    <T, K> void delete(Class<T> clazz, K id);
    <T> void delete(T t);
    <T> void deleteByColumn(Class<T> clazz, String column, String value);
    <T> void deleteAll(Class<T> clazz);
    <T> T[] query(Class<T> clazz, String column, String value);
    <T> T[] query(Class<T> clazz, String[] column, String[] value);
    <T> T[] query(Class<T> clazz, String query);

    Map<String, Object>[] queryRaw(String query);
}

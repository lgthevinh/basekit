package org.thingai.base.dao;

import java.util.Map;

public interface Dao {
    /** Initialize tables with no migrations (assumes version 1 for all entities). */
    void initDao(Class[] classes);

    /** Initialize tables with explicit migrations for versioned entities. */
    void initDao(Class[] classes, Migration... migrations);

    <T> T[] readAll(Class<T> clazz);
    <T> boolean insertOrUpdate(T t);
    <T> boolean insertOrUpdate(Class<T> clazz, T t);
    <T> boolean insertBatch(T[] t);
    <T, K> boolean delete(Class<T> clazz, K id);
    <T> boolean delete(T t);
    <T> boolean deleteByColumn(Class<T> clazz, String column, String value);
    <T> boolean deleteAll(Class<T> clazz);
    <T> T[] query(Class<T> clazz, String column, String value);
    <T> T[] query(Class<T> clazz, String[] column, String[] value);
    <T> T[] query(Class<T> clazz, String query);

    Map<String, Object>[] queryRaw(String query);
}

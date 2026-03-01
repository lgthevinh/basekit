package org.thingai.base.dao;

import org.thingai.base.dao.exceptions.DaoException;

import java.util.Map;

public interface Dao {
    String SQLITE = "sqlite";
    String MYSQL = "mysql";
    String POSTGRESQL = "postgresql";
    String MONGODB = "mongodb";
    String IN_MEMORY = "in_memory";
    String FILE = "file";

    void initDao(Class[] classes);
    <T> T[] readAll(Class<T> clazz) throws DaoException;
    <T> void insert(T t) throws DaoException;
    <T> void insert(Class<T> clazz, T t) throws DaoException;
    <T> void insertOrUpdate(T t) throws DaoException;
    <T> void insertOrUpdate(Class<T> clazz, T t) throws DaoException;
    <T> void insertBatch(T[] t) throws DaoException;
    <T, K> void delete(Class<T> clazz, K id) throws DaoException;
    <T> void delete(T t) throws DaoException;
    <T> void deleteByColumn(Class<T> clazz, String column, String value) throws DaoException;
    <T> void deleteAll(Class<T> clazz) throws DaoException;
    <T> T[] query(Class<T> clazz, String column, String value) throws DaoException;
    <T> T[] query(Class<T> clazz, String[] column, String[] value) throws DaoException;
    <T> T[] query(Class<T> clazz, String query) throws DaoException;

    Map<String, Object>[] queryRaw(String query) throws DaoException;

    /**
     * Execute a transaction with automatic commit/rollback.
     * @param transaction The transaction operation to execute
     * @throws DaoException if the transaction fails
     */
    void executeTransaction(DaoTransaction transaction) throws DaoException;

    /**
     * Functional interface for defining transaction operations.
     */
    @FunctionalInterface
    interface DaoTransaction {
        void execute(Dao dao) throws DaoException;
    }
}

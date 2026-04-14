package org.thingai.base.dao;

/**
 * Provides SQL execution capability within a migration step.
 * Wraps the underlying connection so migrations stay decoupled from JDBC.
 */
public interface MigrationContext {
    /**
     * Execute a DDL or DML statement inside the current migration transaction.
     *
     * @param sql raw SQL to execute
     */
    void execSQL(String sql);
}

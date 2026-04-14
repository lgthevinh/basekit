package org.thingai.base.dao.exceptions;

/**
 * Exception thrown when a database migration fails or the migration chain is invalid.
 */
public class DaoMigrationException extends DaoException {
    public DaoMigrationException(String message) {
        super(message);
    }

    public DaoMigrationException(String message, Throwable cause) {
        super(message, cause);
    }
}

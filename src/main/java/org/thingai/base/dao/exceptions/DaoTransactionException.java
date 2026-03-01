package org.thingai.base.dao.exceptions;

/**
 * Exception thrown when a database transaction fails.
 */
public class DaoTransactionException extends DaoException {
    public DaoTransactionException(String message) {
        super(message);
    }

    public DaoTransactionException(String message, Throwable cause) {
        super(message, cause);
    }

    public DaoTransactionException(Throwable cause) {
        super(cause);
    }
}

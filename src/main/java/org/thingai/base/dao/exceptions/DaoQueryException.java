package org.thingai.base.dao.exceptions;

/**
 * Exception thrown when a database query fails.
 */
public class DaoQueryException extends DaoException {
    public DaoQueryException(String message) {
        super(message);
    }

    public DaoQueryException(String message, Throwable cause) {
        super(message, cause);
    }

    public DaoQueryException(Throwable cause) {
        super(cause);
    }
}

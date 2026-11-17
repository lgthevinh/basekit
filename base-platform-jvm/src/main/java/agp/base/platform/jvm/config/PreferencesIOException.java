package agp.base.platform.jvm.config;

/** Thrown when a preferences file I/O operation fails. Unchecked to keep the API clean. */
public class PreferencesIOException extends RuntimeException {
    public PreferencesIOException(String message)            { super(message); }
    public PreferencesIOException(String message, Throwable cause) { super(message, cause); }
}

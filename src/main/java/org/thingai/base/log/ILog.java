package org.thingai.base.log;

public abstract class ILog {
    public static final int DEBUG = 1;
    public static final int INFO = 2;
    public static final int WARN = 3;
    public static final int ERROR = 4;

    public static int logLevel = DEBUG; // Default log level
    public static boolean ENABLE_LOGGING = false; // Flag to enable or disable logging

    protected static ILog instance;

    public static void d(String tag, String... object) {
        if (instance != null) {
            instance.debug(tag, object);
        } else if (ENABLE_LOGGING && logLevel <= DEBUG) {
            String message = String.join(" ", object);
            System.out.println("DEBUG: " + tag + ": " + message);
        }
    }

    public static void i(String tag, String... object) {
        if (instance != null) {
            instance.info(tag, object);
        } else if (ENABLE_LOGGING && logLevel <= INFO) {
            String message = String.join(" ", object);
            System.out.println("INFO: " + tag + ": " + message);
        }
    }

    public static void w(String tag, String... object) {
        if (instance != null) {
            instance.warn(tag, object);
        } else if (ENABLE_LOGGING && logLevel <= WARN) {
            String message = String.join(" ", object);
            System.out.println("WARN: " + tag + ": " + message);
        }
    }

    public static void e(String tag, String... object) {
        if (instance != null) {
            instance.error(tag, object);
        } else if (ENABLE_LOGGING && logLevel <= ERROR) {
            String message = String.join(" ", object);
            System.err.println("ERROR: " + tag + ": " + message);
        }
    }

    // Abstract methods to be implemented by subclasses
    protected abstract void debug(String tag, String... messages);
    protected abstract void info(String tag, String... messages);
    protected abstract void warn(String tag, String... messages);
    protected abstract void error(String tag, String... messages);
}

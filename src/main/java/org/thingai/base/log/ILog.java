package org.thingai.base.log;

import java.io.PrintWriter;
import java.io.StringWriter;

public abstract class ILog {
    public static final int DEBUG = 1;
    public static final int INFO  = 2;
    public static final int WARN  = 3;
    public static final int ERROR = 4;

    public static int LOG_LEVEL = DEBUG;
    public static boolean ENABLE_LOGGING = false;

    protected static volatile ILog instance;

    // ── String... API (kept for binary/source compatibility) ─────────────

    public static void d(String tag, String... parts) {
        if (instance != null) { instance.debug(tag, parts); }
        else if (ENABLE_LOGGING && LOG_LEVEL <= DEBUG) { System.out.println("DEBUG: " + tag + ": " + join(parts)); }
    }

    public static void i(String tag, String... parts) {
        if (instance != null) { instance.info(tag, parts); }
        else if (ENABLE_LOGGING && LOG_LEVEL <= INFO)  { System.out.println("INFO: "  + tag + ": " + join(parts)); }
    }

    public static void w(String tag, String... parts) {
        if (instance != null) { instance.warn(tag, parts); }
        else if (ENABLE_LOGGING && LOG_LEVEL <= WARN)  { System.out.println("WARN: "  + tag + ": " + join(parts)); }
    }

    public static void e(String tag, String... parts) {
        if (instance != null) { instance.error(tag, parts); }
        else if (ENABLE_LOGGING && LOG_LEVEL <= ERROR) { System.err.println("ERROR: " + tag + ": " + join(parts)); }
    }

    // ── Throwable overload ───────────────────────────────────────────────

    public static void e(String tag, String message, Throwable t) {
        if (instance != null) {
            instance.error(tag, message, t);
        } else if (ENABLE_LOGGING && LOG_LEVEL <= ERROR) {
            System.err.println("ERROR: " + tag + ": " + message + "\n" + stackTrace(t));
        }
    }

    // ── Object... overloads (call-site convenience; toString() lazily) ──

    public static void d(String tag, Object... parts) { d(tag, stringify(parts)); }
    public static void i(String tag, Object... parts) { i(tag, stringify(parts)); }
    public static void w(String tag, Object... parts) { w(tag, stringify(parts)); }
    public static void e(String tag, Object... parts) { e(tag, stringify(parts)); }

    // ── Abstract contract ────────────────────────────────────────────────

    protected abstract void debug(String tag, String... messages);
    protected abstract void info (String tag, String... messages);
    protected abstract void warn (String tag, String... messages);
    protected abstract void error(String tag, String... messages);

    /** Default impl: append stack trace to the message and route to {@link #error}. */
    protected void error(String tag, String message, Throwable t) {
        error(tag, message + "\n" + stackTrace(t));
    }

    // ── helpers ──────────────────────────────────────────────────────────

    private static String join(String[] parts) {
        return parts == null ? "" : String.join(" ", parts);
    }

    private static String[] stringify(Object[] parts) {
        if (parts == null) return new String[0];
        String[] out = new String[parts.length];
        for (int i = 0; i < parts.length; i++) {
            out[i] = parts[i] == null ? "null" : parts[i].toString();
        }
        return out;
    }

    private static String stackTrace(Throwable t) {
        if (t == null) return "";
        StringWriter sw = new StringWriter();
        t.printStackTrace(new PrintWriter(sw));
        return sw.toString();
    }
}

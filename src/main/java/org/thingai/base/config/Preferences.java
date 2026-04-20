package org.thingai.base.config;

import java.util.Optional;
import java.util.Set;

/**
 * Write-through key/value preferences backed by a platform-specific store.
 *
 * <p><b>Durability.</b> Every {@link #put} / {@link #remove} / {@link #clear} is on disk
 * before the call returns, atomically. Survives {@code kill -9} and JVM crashes.
 * Power-loss survival depends on the underlying filesystem (best-effort {@code fsync}).
 *
 * <p><b>Cost per write.</b> A full-file rewrite; cheap for human-driven settings
 * (a few ms on SSD), not intended for hot-path or high-frequency writes.
 *
 * <p><b>Never reuse a key for a new meaning.</b> App upgrades override values on the
 * next write; if the semantics of a value change, pick a new key name.
 *
 * <p><b>Do not store secrets here.</b> The backing file is plain text and
 * world-readable.
 */
public interface Preferences {

    // ── reads ────────────────────────────────────────────────────────────

    String  getString (String key, String  defaultValue);
    int     getInt    (String key, int     defaultValue);
    long    getLong   (String key, long    defaultValue);
    boolean getBoolean(String key, boolean defaultValue);
    double  getDouble (String key, double  defaultValue);

    /** Returns the raw string value if present, otherwise {@link Optional#empty()}. */
    Optional<String> get(String key);

    // ── writes (each call is durable before returning) ──────────────────

    Preferences put(String key, String  value);
    Preferences put(String key, int     value);
    Preferences put(String key, long    value);
    Preferences put(String key, boolean value);
    Preferences put(String key, double  value);

    /** Remove a key. No-op if the key does not exist. */
    Preferences remove(String key);

    /** Remove all user keys (framework-reserved keys are preserved). */
    Preferences clear();

    // ── introspection ───────────────────────────────────────────────────

    boolean contains(String key);

    /** User-visible keys (excludes framework-reserved {@code __thingai.*}). */
    Set<String> keys();

    // ── lifecycle ───────────────────────────────────────────────────────

    /** Discard in-memory state and re-read from disk. */
    void reload();

    // ── change notifications ────────────────────────────────────────────

    /**
     * Subscribe to change events. Fires once per successful write, on the calling
     * thread, outside the internal write lock. The returned handle deregisters
     * the listener on {@code close()}.
     */
    AutoCloseable addListener(PreferenceListener listener);

    @FunctionalInterface
    interface PreferenceListener {
        /**
         * @param key      the key that changed
         * @param oldValue previous value, or {@code null} if the key did not exist
         * @param newValue new value, or {@code null} if the key was removed
         */
        void onChanged(String key, String oldValue, String newValue);
    }
}

package org.thingai.platform.config;

import org.thingai.base.config.Preferences;
import org.thingai.base.log.ILog;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * {@link Preferences} backed by a UTF-8 {@code .properties} file.
 *
 * <p>Write-through: every {@code put}/{@code remove}/{@code clear} atomically rewrites
 * the file before returning. See {@link Preferences} for the full contract.
 */
public class PropertiesPreferences implements Preferences {
    private static final String TAG = "PropertiesPreferences";

    /** Prefix for framework-managed keys. Keys with this prefix are filtered out of {@link #keys()}. */
    public static final String RESERVED_PREFIX       = "__thingai.";
    public static final String KEY_LAST_WRITTEN_AT   = RESERVED_PREFIX + "preferences.lastWrittenAt";
    public static final String KEY_LAST_WRITTEN_BY   = RESERVED_PREFIX + "preferences.lastWrittenBy";

    private final Path file;
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
    private final CopyOnWriteArrayList<PreferenceListener> listeners = new CopyOnWriteArrayList<>();

    /** Source of truth for in-memory reads. Mutated only under the write lock. */
    private final Properties store = new Properties();

    private volatile String appVersionTag; // optional; stamped into KEY_LAST_WRITTEN_BY

    public PropertiesPreferences(Path file) {
        this.file = Objects.requireNonNull(file, "file");
        cleanupOrphanTempFiles();
        reloadFromDisk();
    }

    /** Optional: set the value stamped into {@code __thingai.preferences.lastWrittenBy}. */
    public void setAppVersion(String versionTag) {
        this.appVersionTag = versionTag;
    }

    // ── reads ────────────────────────────────────────────────────────────

    @Override
    public String getString(String key, String defaultValue) {
        lock.readLock().lock();
        try {
            String v = store.getProperty(key);
            return v == null ? defaultValue : v;
        } finally {
            lock.readLock().unlock();
        }
    }

    @Override
    public int getInt(String key, int defaultValue) {
        String v = getString(key, null);
        if (v == null) return defaultValue;
        try { return Integer.parseInt(v.trim()); }
        catch (NumberFormatException e) {
            ILog.w(TAG, "getInt parse failed for ", key, "=", v);
            return defaultValue;
        }
    }

    @Override
    public long getLong(String key, long defaultValue) {
        String v = getString(key, null);
        if (v == null) return defaultValue;
        try { return Long.parseLong(v.trim()); }
        catch (NumberFormatException e) {
            ILog.w(TAG, "getLong parse failed for ", key, "=", v);
            return defaultValue;
        }
    }

    @Override
    public boolean getBoolean(String key, boolean defaultValue) {
        String v = getString(key, null);
        if (v == null) return defaultValue;
        String t = v.trim().toLowerCase(Locale.ROOT);
        if ("true".equals(t))  return true;
        if ("false".equals(t)) return false;
        ILog.w(TAG, "getBoolean parse failed for ", key, "=", v);
        return defaultValue;
    }

    @Override
    public double getDouble(String key, double defaultValue) {
        String v = getString(key, null);
        if (v == null) return defaultValue;
        try { return Double.parseDouble(v.trim()); }
        catch (NumberFormatException e) {
            ILog.w(TAG, "getDouble parse failed for ", key, "=", v);
            return defaultValue;
        }
    }

    @Override
    public Optional<String> get(String key) {
        return Optional.ofNullable(getString(key, null));
    }

    // ── writes ──────────────────────────────────────────────────────────

    @Override
    public Preferences put(String key, String value) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        rejectReserved(key);
        applySingle(key, value);
        return this;
    }

    @Override public Preferences put(String key, int     value) { return put(key, Integer.toString(value)); }
    @Override public Preferences put(String key, long    value) { return put(key, Long.toString(value)); }
    @Override public Preferences put(String key, boolean value) { return put(key, Boolean.toString(value)); }
    @Override public Preferences put(String key, double  value) { return put(key, Double.toString(value)); }

    @Override
    public Preferences remove(String key) {
        Objects.requireNonNull(key, "key");
        rejectReserved(key);
        applySingle(key, null);
        return this;
    }

    @Override
    public Preferences clear() {
        List<Change> changes = new ArrayList<>();
        Properties rollback;
        lock.writeLock().lock();
        try {
            rollback = cloneProps(store);

            // Collect user keys (skip reserved)
            List<String> userKeys = new ArrayList<>();
            for (Object k : store.keySet()) {
                String s = (String) k;
                if (!s.startsWith(RESERVED_PREFIX)) userKeys.add(s);
            }
            if (userKeys.isEmpty()) {
                return this;
            }
            for (String k : userKeys) {
                String old = store.getProperty(k);
                store.remove(k);
                changes.add(new Change(k, old, null));
            }

            stampLastWritten();
            try {
                writeAtomic();
            } catch (IOException e) {
                // Roll back in-memory state and surface
                restore(rollback);
                throw new PreferencesIOException("clear failed", e);
            }
        } finally {
            lock.writeLock().unlock();
        }
        fireChanges(changes);
        return this;
    }

    // ── introspection ───────────────────────────────────────────────────

    @Override
    public boolean contains(String key) {
        lock.readLock().lock();
        try {
            return store.containsKey(key);
        } finally {
            lock.readLock().unlock();
        }
    }

    @Override
    public Set<String> keys() {
        lock.readLock().lock();
        try {
            Set<String> out = new TreeSet<>();
            for (Object k : store.keySet()) {
                String s = (String) k;
                if (!s.startsWith(RESERVED_PREFIX)) out.add(s);
            }
            return Collections.unmodifiableSet(out);
        } finally {
            lock.readLock().unlock();
        }
    }

    // ── lifecycle ───────────────────────────────────────────────────────

    @Override
    public void reload() {
        lock.writeLock().lock();
        try {
            reloadFromDisk();
        } finally {
            lock.writeLock().unlock();
        }
    }

    // ── listeners ───────────────────────────────────────────────────────

    @Override
    public AutoCloseable addListener(PreferenceListener listener) {
        Objects.requireNonNull(listener, "listener");
        listeners.add(listener);
        return new ListenerHandle(listener);
    }

    private final class ListenerHandle implements AutoCloseable {
        private final PreferenceListener listener;
        private volatile boolean closed;
        ListenerHandle(PreferenceListener l) { this.listener = l; }
        @Override public void close() {
            if (closed) return;
            closed = true;
            listeners.remove(listener);
        }
    }

    // ── internals ───────────────────────────────────────────────────────

    private void applySingle(String key, String newValue) {
        Change change;
        Properties rollback;
        lock.writeLock().lock();
        try {
            String oldValue = store.getProperty(key);

            // No-op: same value (put) or absent (remove)
            if (newValue == null) {
                if (oldValue == null) return;
            } else {
                if (newValue.equals(oldValue)) return;
            }

            rollback = cloneProps(store);
            if (newValue == null) {
                store.remove(key);
            } else {
                store.setProperty(key, newValue);
            }
            stampLastWritten();

            try {
                writeAtomic();
            } catch (IOException e) {
                restore(rollback);
                throw new PreferencesIOException(
                        (newValue == null ? "remove" : "put") + " failed for key: " + key, e);
            }
            change = new Change(key, oldValue, newValue);
        } finally {
            lock.writeLock().unlock();
        }
        fireChange(change);
    }

    private void stampLastWritten() {
        store.setProperty(KEY_LAST_WRITTEN_AT, Instant.now().toString());
        if (appVersionTag != null) {
            store.setProperty(KEY_LAST_WRITTEN_BY, appVersionTag);
        }
    }

    /**
     * Write the current {@link #store} to disk atomically. Caller holds the write lock.
     *
     * <p>On success, the file is replaced in a single filesystem operation. On failure,
     * any temp file is cleaned up and the original file is untouched.
     */
    private void writeAtomic() throws IOException {
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        String tempName = file.getFileName().toString() + ".tmp-" + UUID.randomUUID();
        Path tmp = (parent == null ? file.resolveSibling(tempName) : parent.resolve(tempName));

        boolean moved = false;
        try {
            try (FileOutputStream fos = new FileOutputStream(tmp.toFile());
                 OutputStreamWriter osw = new OutputStreamWriter(fos, StandardCharsets.UTF_8);
                 BufferedWriter bw = new BufferedWriter(osw)) {
                // Deterministic order = stable diffs for humans editing the file
                Properties sorted = new SortedProperties(store);
                sorted.store(bw, "thingai preferences");
                bw.flush();
                try {
                    fos.getFD().sync(); // best-effort fsync
                } catch (IOException fsyncFailed) {
                    ILog.w(TAG, "fsync unavailable: ", fsyncFailed.getMessage());
                }
            }
            try {
                Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                ILog.w(TAG, "atomic move unsupported, falling back: ", e.getMessage());
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
            moved = true;
        } finally {
            if (!moved) {
                try { Files.deleteIfExists(tmp); } catch (IOException ignore) { /* best effort */ }
            }
        }
    }

    private void reloadFromDisk() {
        Properties loaded = new Properties();
        if (Files.exists(file)) {
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(Files.newInputStream(file), StandardCharsets.UTF_8))) {
                loaded.load(br);
            } catch (IOException e) {
                throw new PreferencesIOException("Failed to read preferences: " + file, e);
            }
        }
        store.clear();
        for (String name : loaded.stringPropertyNames()) {
            store.setProperty(name, loaded.getProperty(name));
        }
    }

    private void cleanupOrphanTempFiles() {
        Path parent = file.toAbsolutePath().getParent();
        if (parent == null || !Files.isDirectory(parent)) return;
        String prefix = file.getFileName().toString() + ".tmp-";
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(parent, prefix + "*")) {
            for (Path orphan : stream) {
                try {
                    Files.deleteIfExists(orphan);
                    ILog.d(TAG, "cleaned orphan temp: ", orphan.toString());
                } catch (IOException e) {
                    ILog.w(TAG, "failed to delete orphan temp: ", orphan.toString(), e.getMessage());
                }
            }
        } catch (IOException e) {
            ILog.w(TAG, "orphan scan failed: ", e.getMessage());
        }
    }

    private static Properties cloneProps(Properties src) {
        Properties copy = new Properties();
        for (String name : src.stringPropertyNames()) {
            copy.setProperty(name, src.getProperty(name));
        }
        return copy;
    }

    private void restore(Properties snapshot) {
        store.clear();
        for (String name : snapshot.stringPropertyNames()) {
            store.setProperty(name, snapshot.getProperty(name));
        }
    }

    private static void rejectReserved(String key) {
        if (key.startsWith(RESERVED_PREFIX)) {
            throw new IllegalArgumentException(
                    "Keys starting with '" + RESERVED_PREFIX + "' are reserved for the framework.");
        }
    }

    private void fireChange(Change c) {
        for (PreferenceListener l : listeners) {
            try {
                l.onChanged(c.key, c.oldValue, c.newValue);
            } catch (Exception e) {
                ILog.e(TAG, "listener threw for key: " + c.key, e);
            }
        }
    }

    private void fireChanges(List<Change> changes) {
        for (Change c : changes) fireChange(c);
    }

    private static final class Change {
        final String key;
        final String oldValue;
        final String newValue;
        Change(String key, String oldValue, String newValue) {
            this.key = key; this.oldValue = oldValue; this.newValue = newValue;
        }
    }

    /**
     * {@link Properties} subclass that iterates keys in sorted order, so the
     * on-disk file is deterministic and human-diff-friendly.
     */
    private static final class SortedProperties extends Properties {
        SortedProperties(Properties src) {
            for (String name : src.stringPropertyNames()) {
                setProperty(name, src.getProperty(name));
            }
        }
        @Override
        public synchronized java.util.Enumeration<Object> keys() {
            Set<String> names = new TreeSet<>();
            for (Object k : super.keySet()) names.add((String) k);
            return Collections.enumeration(new ArrayList<>(sortedToObjectList(names)));
        }
        @Override
        public Set<Map.Entry<Object, Object>> entrySet() {
            // Needed so Properties.store iterates deterministically on JDK 9+.
            Set<String> names = new TreeSet<>();
            for (Object k : super.keySet()) names.add((String) k);
            Map<Object, Object> ordered = new LinkedHashMap<>();
            for (String name : names) ordered.put(name, super.get(name));
            return ordered.entrySet();
        }
        private static List<Object> sortedToObjectList(Set<String> names) {
            List<Object> out = new ArrayList<>(names.size());
            out.addAll(names);
            return out;
        }
    }
}

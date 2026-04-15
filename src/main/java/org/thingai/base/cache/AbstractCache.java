package org.thingai.base.cache;

import java.util.List;

public abstract class AbstractCache<K, V> implements Cache<K, V> {

    protected final int maxCacheSize;
    protected final EvictionListener<K, V> evictionListener;

    protected AbstractCache(int maxCacheSize) {
        this(maxCacheSize, null);
    }

    protected AbstractCache(int maxCacheSize, EvictionListener<K, V> evictionListener) {
        if (maxCacheSize <= 0) {
            throw new IllegalArgumentException(
                    "maxCacheSize must be positive, got: " + maxCacheSize);
        }
        this.maxCacheSize = maxCacheSize;
        this.evictionListener = evictionListener;
    }

    // ── Template methods (synchronized, delegate to subclass) ────────────

    @Override
    public synchronized V get(K key) {
        return doGet(key);
    }

    @Override
    public synchronized V getOrDefault(K key, V defaultValue) {
        V value = doGet(key);
        return value != null ? value : defaultValue;
    }

    @Override
    public synchronized void put(K key, V value) {
        doPut(key, value, 0);
    }

    @Override
    public synchronized void put(K key, V value, long ttlMs) {
        if (ttlMs < 0) {
            throw new IllegalArgumentException(
                    "ttlMs must be non-negative, got: " + ttlMs);
        }
        long expiresAt = (ttlMs == 0) ? 0 : System.currentTimeMillis() + ttlMs;
        doPut(key, value, expiresAt);
    }

    @Override
    public synchronized V putIfAbsent(K key, V value) {
        return putIfAbsent(key, value, 0);
    }

    @Override
    public synchronized V putIfAbsent(K key, V value, long ttlMs) {
        V existing = doGet(key);
        if (existing != null) {
            return existing;
        }
        if (ttlMs < 0) {
            throw new IllegalArgumentException(
                    "ttlMs must be non-negative, got: " + ttlMs);
        }
        long expiresAt = (ttlMs == 0) ? 0 : System.currentTimeMillis() + ttlMs;
        doPut(key, value, expiresAt);
        return null;
    }

    @Override
    public synchronized V remove(K key) {
        return doRemove(key);
    }

    @Override
    public synchronized void clear() {
        doClear();
    }

    @Override
    public synchronized boolean containsKey(K key) {
        return doContainsKey(key);
    }

    @Override
    public synchronized int size() {
        return doSize();
    }

    @Override
    public synchronized boolean isEmpty() {
        return doSize() == 0;
    }

    @Override
    public int getMaxSize() {
        return maxCacheSize;
    }

    @Override
    public synchronized List<K> keys() {
        return doKeys();
    }

    @Override
    public synchronized List<V> values() {
        return doValues();
    }

    // ── Helpers for subclasses ───────────────────────────────────────────

    protected boolean isExpired(long expiresAt) {
        return expiresAt != 0 && System.currentTimeMillis() > expiresAt;
    }

    protected void notifyEviction(K key, V value, EvictionCause cause) {
        if (evictionListener != null) {
            evictionListener.onEvict(key, value, cause);
        }
    }

    // ── Abstract hooks (called under lock) ───────────────────────────────

    protected abstract V doGet(K key);

    protected abstract void doPut(K key, V value, long expiresAt);

    protected abstract V doRemove(K key);

    protected abstract void doClear();

    protected abstract boolean doContainsKey(K key);

    protected abstract int doSize();

    protected abstract List<K> doKeys();

    protected abstract List<V> doValues();
}

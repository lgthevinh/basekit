package org.thingai.platform.cache;

import org.thingai.base.cache.AbstractCache;
import org.thingai.base.cache.EvictionCause;
import org.thingai.base.cache.EvictionListener;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class LRUCache<K, V> extends AbstractCache<K, V> {

    private static class LruNode<K, V> {
        K key;
        V value;
        long expiresAt;
        LruNode<K, V> prev;
        LruNode<K, V> next;
    }

    private final Map<K, LruNode<K, V>> map;
    private final LruNode<K, V> head;
    private final LruNode<K, V> tail;

    public LRUCache(int maxCacheSize) {
        this(maxCacheSize, null);
    }

    public LRUCache(int maxCacheSize, EvictionListener<K, V> evictionListener) {
        super(maxCacheSize, evictionListener);
        this.map = new HashMap<>();
        this.head = new LruNode<>();
        this.tail = new LruNode<>();
        this.head.next = tail;
        this.tail.prev = head;
    }

    @Override
    protected V doGet(K key) {
        LruNode<K, V> node = map.get(key);
        if (node == null) {
            return null;
        }
        if (isExpired(node.expiresAt)) {
            removeNode(node);
            map.remove(key);
            notifyEviction(key, node.value, EvictionCause.EXPIRED);
            return null;
        }
        moveToHead(node);
        return node.value;
    }

    @Override
    protected void doPut(K key, V value, long expiresAt) {
        LruNode<K, V> existing = map.get(key);
        if (existing != null) {
            existing.value = value;
            existing.expiresAt = expiresAt;
            moveToHead(existing);
        } else {
            if (map.size() >= maxCacheSize) {
                evictLru();
            }
            LruNode<K, V> node = new LruNode<>();
            node.key = key;
            node.value = value;
            node.expiresAt = expiresAt;
            map.put(key, node);
            addToHead(node);
        }
    }

    @Override
    protected V doRemove(K key) {
        LruNode<K, V> node = map.get(key);
        if (node == null) {
            return null;
        }
        removeNode(node);
        map.remove(key);
        notifyEviction(key, node.value, EvictionCause.EXPLICIT);
        return node.value;
    }

    @Override
    protected void doClear() {
        LruNode<K, V> current = head.next;
        while (current != tail) {
            notifyEviction(current.key, current.value, EvictionCause.EXPLICIT);
            current = current.next;
        }
        map.clear();
        head.next = tail;
        tail.prev = head;
    }

    @Override
    protected boolean doContainsKey(K key) {
        LruNode<K, V> node = map.get(key);
        if (node == null) {
            return false;
        }
        if (isExpired(node.expiresAt)) {
            removeNode(node);
            map.remove(key);
            notifyEviction(key, node.value, EvictionCause.EXPIRED);
            return false;
        }
        return true;
    }

    @Override
    protected int doSize() {
        return map.size();
    }

    @Override
    protected List<K> doKeys() {
        List<K> result = new ArrayList<>(map.size());
        LruNode<K, V> current = head.next;
        while (current != tail) {
            result.add(current.key);
            current = current.next;
        }
        return result;
    }

    @Override
    protected List<V> doValues() {
        List<V> result = new ArrayList<>(map.size());
        LruNode<K, V> current = head.next;
        while (current != tail) {
            result.add(current.value);
            current = current.next;
        }
        return result;
    }

    // ── Internal list operations ─────────────────────────────────────────

    private void evictLru() {
        LruNode<K, V> lru = tail.prev;
        if (lru == head) {
            return;
        }
        removeNode(lru);
        map.remove(lru.key);
        notifyEviction(lru.key, lru.value, EvictionCause.CAPACITY);
    }

    private void moveToHead(LruNode<K, V> node) {
        removeNode(node);
        addToHead(node);
    }

    private void addToHead(LruNode<K, V> node) {
        node.prev = head;
        node.next = head.next;
        head.next.prev = node;
        head.next = node;
    }

    private void removeNode(LruNode<K, V> node) {
        node.prev.next = node.next;
        node.next.prev = node.prev;
    }
}

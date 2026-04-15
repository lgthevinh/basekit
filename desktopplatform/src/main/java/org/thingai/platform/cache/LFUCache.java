package org.thingai.platform.cache;

import org.thingai.base.cache.AbstractCache;
import org.thingai.base.cache.EvictionCause;
import org.thingai.base.cache.EvictionListener;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class LFUCache<K, V> extends AbstractCache<K, V> {

    private static class LfuNode<K, V> {
        K key;
        V value;
        long expiresAt;
        int frequency;
        LfuNode<K, V> prev;
        LfuNode<K, V> next;
    }

    // Doubly-linked list for one frequency bucket
    private static class FreqList<K, V> {
        final LfuNode<K, V> head;
        final LfuNode<K, V> tail;
        int size;

        FreqList() {
            head = new LfuNode<>();
            tail = new LfuNode<>();
            head.next = tail;
            tail.prev = head;
            size = 0;
        }

        void addToHead(LfuNode<K, V> node) {
            node.prev = head;
            node.next = head.next;
            head.next.prev = node;
            head.next = node;
            size++;
        }

        void removeNode(LfuNode<K, V> node) {
            node.prev.next = node.next;
            node.next.prev = node.prev;
            size--;
        }

        LfuNode<K, V> removeTail() {
            if (size == 0) {
                return null;
            }
            LfuNode<K, V> lru = tail.prev;
            removeNode(lru);
            return lru;
        }

        boolean isEmpty() {
            return size == 0;
        }
    }

    private final Map<K, LfuNode<K, V>> map;
    private final Map<Integer, FreqList<K, V>> freqMap;
    private int minFrequency;

    public LFUCache(int maxCacheSize) {
        this(maxCacheSize, null);
    }

    public LFUCache(int maxCacheSize, EvictionListener<K, V> evictionListener) {
        super(maxCacheSize, evictionListener);
        this.map = new HashMap<>();
        this.freqMap = new HashMap<>();
        this.minFrequency = 0;
    }

    @Override
    protected V doGet(K key) {
        LfuNode<K, V> node = map.get(key);
        if (node == null) {
            return null;
        }
        if (isExpired(node.expiresAt)) {
            removeFromFreqList(node);
            map.remove(key);
            notifyEviction(key, node.value, EvictionCause.EXPIRED);
            return null;
        }
        promoteNode(node);
        return node.value;
    }

    @Override
    protected void doPut(K key, V value, long expiresAt) {
        LfuNode<K, V> existing = map.get(key);
        if (existing != null) {
            existing.value = value;
            existing.expiresAt = expiresAt;
            promoteNode(existing);
        } else {
            if (map.size() >= maxCacheSize) {
                evictLfu();
            }
            LfuNode<K, V> node = new LfuNode<>();
            node.key = key;
            node.value = value;
            node.expiresAt = expiresAt;
            node.frequency = 1;

            map.put(key, node);
            getOrCreateFreqList(1).addToHead(node);
            minFrequency = 1;
        }
    }

    @Override
    protected V doRemove(K key) {
        LfuNode<K, V> node = map.get(key);
        if (node == null) {
            return null;
        }
        removeFromFreqList(node);
        map.remove(key);
        notifyEviction(key, node.value, EvictionCause.EXPLICIT);
        return node.value;
    }

    @Override
    protected void doClear() {
        for (LfuNode<K, V> node : map.values()) {
            notifyEviction(node.key, node.value, EvictionCause.EXPLICIT);
        }
        map.clear();
        freqMap.clear();
        minFrequency = 0;
    }

    @Override
    protected boolean doContainsKey(K key) {
        LfuNode<K, V> node = map.get(key);
        if (node == null) {
            return false;
        }
        if (isExpired(node.expiresAt)) {
            removeFromFreqList(node);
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
        // Return keys ordered by frequency (lowest first), LRU within each bucket
        List<K> result = new ArrayList<>(map.size());
        // Walk from minFrequency upward
        for (int freq = minFrequency; result.size() < map.size(); freq++) {
            FreqList<K, V> list = freqMap.get(freq);
            if (list == null || list.isEmpty()) {
                continue;
            }
            LfuNode<K, V> current = list.head.next;
            while (current != list.tail) {
                result.add(current.key);
                current = current.next;
            }
        }
        return result;
    }

    @Override
    protected List<V> doValues() {
        List<V> result = new ArrayList<>(map.size());
        for (int freq = minFrequency; result.size() < map.size(); freq++) {
            FreqList<K, V> list = freqMap.get(freq);
            if (list == null || list.isEmpty()) {
                continue;
            }
            LfuNode<K, V> current = list.head.next;
            while (current != list.tail) {
                result.add(current.value);
                current = current.next;
            }
        }
        return result;
    }

    // ── Internal helpers ─────────────────────────────────────────────────

    private void promoteNode(LfuNode<K, V> node) {
        int oldFreq = node.frequency;
        FreqList<K, V> oldList = freqMap.get(oldFreq);
        oldList.removeNode(node);

        if (oldFreq == minFrequency && oldList.isEmpty()) {
            minFrequency++;
        }

        node.frequency++;
        getOrCreateFreqList(node.frequency).addToHead(node);
    }

    private void evictLfu() {
        FreqList<K, V> minList = freqMap.get(minFrequency);
        if (minList == null) {
            return;
        }
        // Remove tail of min-frequency list (LRU among least-frequent)
        LfuNode<K, V> victim = minList.removeTail();
        if (victim == null) {
            return;
        }
        map.remove(victim.key);
        notifyEviction(victim.key, victim.value, EvictionCause.CAPACITY);
    }

    private void removeFromFreqList(LfuNode<K, V> node) {
        FreqList<K, V> list = freqMap.get(node.frequency);
        if (list != null) {
            list.removeNode(node);
            if (node.frequency == minFrequency && list.isEmpty()) {
                minFrequency++;
            }
        }
    }

    private FreqList<K, V> getOrCreateFreqList(int frequency) {
        return freqMap.computeIfAbsent(frequency, k -> new FreqList<>());
    }
}

package org.thingai.base.cache;

import java.util.List;

public interface Cache<K, V> {

    V get(K key);

    V getOrDefault(K key, V defaultValue);

    void put(K key, V value);

    void put(K key, V value, long ttlMs);

    V putIfAbsent(K key, V value);

    V putIfAbsent(K key, V value, long ttlMs);

    V remove(K key);

    void clear();

    boolean containsKey(K key);

    int size();

    boolean isEmpty();

    int getMaxSize();

    List<K> keys();

    List<V> values();
}

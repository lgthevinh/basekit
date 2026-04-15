package org.thingai.base.cache;

@FunctionalInterface
public interface EvictionListener<K, V> {
    void onEvict(K key, V value, EvictionCause cause);
}

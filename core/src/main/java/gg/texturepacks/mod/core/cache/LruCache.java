package gg.texturepacks.mod.core.cache;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A thread-safe in-memory LRU bounded by entry count and by total weight. Lookups are a
 * synchronized map access, cheap enough for the render thread.
 */
public final class LruCache<K, V> {
    /** Weight of one value, for example its size in bytes. */
    public interface Weigher<V> {
        long weigh(V value);
    }

    /** Told about evicted values (to free textures). Called while holding the cache lock: keep it cheap. */
    public interface EvictionListener<K, V> {
        void onEvict(K key, V value);
    }

    private final LinkedHashMap<K, V> map = new LinkedHashMap<K, V>(64, 0.75f, true);
    private final int maxEntries;
    private final long maxWeight;
    private final Weigher<V> weigher;
    private EvictionListener<K, V> listener;
    private long weight;

    public LruCache(int maxEntries, long maxWeight, Weigher<V> weigher) {
        this.maxEntries = maxEntries;
        this.maxWeight = maxWeight;
        this.weigher = weigher;
    }

    public synchronized void setEvictionListener(EvictionListener<K, V> listener) {
        this.listener = listener;
    }

    public synchronized V get(K key) {
        return map.get(key);
    }

    public synchronized boolean containsKey(K key) {
        return map.containsKey(key);
    }

    public synchronized void put(K key, V value) {
        V old = map.put(key, value);
        if (old != null) {
            weight -= weigh(old);
            if (old != value && listener != null) listener.onEvict(key, old);
        }
        weight += weigh(value);
        trim(maxEntries, maxWeight);
    }

    public synchronized V remove(K key) {
        V old = map.remove(key);
        if (old != null) weight -= weigh(old);
        return old;
    }

    /** Evicts least recently used entries until at most {@code entries} remain. */
    public synchronized void trimToCount(int entries) {
        trim(entries, maxWeight);
    }

    public synchronized void clear() {
        trim(0, 0);
    }

    public synchronized int size() {
        return map.size();
    }

    public synchronized long weight() {
        return weight;
    }

    /** Keys from least to most recently used. */
    public synchronized List<K> keys() {
        return new ArrayList<K>(map.keySet());
    }

    private void trim(int entries, long maxW) {
        Iterator<Map.Entry<K, V>> it = map.entrySet().iterator();
        while ((map.size() > entries || weight > maxW) && it.hasNext()) {
            Map.Entry<K, V> eldest = it.next();
            it.remove();
            weight -= weigh(eldest.getValue());
            if (listener != null) listener.onEvict(eldest.getKey(), eldest.getValue());
        }
    }

    private long weigh(V value) {
        return weigher == null ? 1 : weigher.weigh(value);
    }
}

package com.hongguo.drama.service;

import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** 进程内 TTL 缓存，降低签名后端与网关压力（与 hongguo.py safeguards 策略一致）。 */
@Component
public class CacheService {

    private final Map<String, Entry> cache = new ConcurrentHashMap<>();

    public Object get(String key) {
        Entry e = cache.get(key);
        if (e == null) {
            return null;
        }
        if (System.currentTimeMillis() > e.expireAt) {
            cache.remove(key, e);
            return null;
        }
        return e.value;
    }

    public void put(String key, Object value, long ttlMs) {
        cache.put(key, new Entry(value, System.currentTimeMillis() + ttlMs));
    }

    public void clear() {
        cache.clear();
    }

    public int size() {
        return cache.size();
    }

    private static final class Entry {
        final Object value;
        final long expireAt;

        Entry(Object value, long expireAt) {
            this.value = value;
            this.expireAt = expireAt;
        }
    }
}

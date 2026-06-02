package com.art.examples.readwritelock;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

public class ReadWriteCache {

    private final ReadWriteLock lock = new ReentrantReadWriteLock();
    private final Map<String, String> cache = new HashMap<>();
    private final long readLatency;
    private final long writeLatency;

    public ReadWriteCache(long readLatency, long writeLatency) {
        this.readLatency = readLatency;
        this.writeLatency = writeLatency;
    }

    public String get(String key) {
        lock.readLock().lock();
        try {
            sleep(readLatency);
            return cache.get(key);
        } finally {
            lock.readLock().unlock();
        }
    }

    public void put(String key, String value) {
        lock.writeLock().lock();
        try {
            sleep(writeLatency);
            cache.put(key, value);
        } finally {
            lock.writeLock().unlock();
        }
    }

    private void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}

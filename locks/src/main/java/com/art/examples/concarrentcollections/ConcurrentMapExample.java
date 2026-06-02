package com.art.examples.concarrentcollections;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

public class ConcurrentMapExample {

    //Is NOT atomic even with ConcurrentHashMap
    public void unsafeIncrement(ConcurrentHashMap<String, Integer> map, String key) {
        if (map.containsKey(key)) {         // Thread A: checks - present
            map.put(key, map.get(key) + 1); // Thread B: also checks - present, both overwrite
        } else {
            map.put(key, 1);
        }
        // Result: one increment lost
    }

    // RIGHT: computeIfAbsent + AtomicInteger - single atomic operation
    public void safeIncrement(ConcurrentHashMap<String, AtomicInteger> map, String key) {
        map.computeIfAbsent(key, k -> new AtomicInteger(0)).incrementAndGet();
        // computeIfAbsent is atomic - exactly one AtomicInteger created per key
        // incrementAndGet is atomic - no lost updates
    }

    // RIGHT: merge - atomic read-modify-write
    public void mergeIncrement(ConcurrentHashMap<String, Integer> map, String key) {
        map.merge(key, 1, Integer::sum);
        // If key exists: new value = old value + 1
        // If key absent: value = 1
        // Entire operation is atomic
    }

}

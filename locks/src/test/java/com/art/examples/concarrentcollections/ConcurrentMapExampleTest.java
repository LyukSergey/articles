package com.art.examples.concarrentcollections;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Collections;
import java.util.HashMap;
import java.util.Hashtable;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;

class ConcurrentMapExampleTest {

    @Test
    void hashMapLosesEntries() throws InterruptedException {
        //Given
        Map<String, Integer> unsafeMap = new HashMap<>();
        int threads = 10;
        int entriesPerThread = 1000;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch latch = new CountDownLatch(threads);

        //When
        for (int i = 0; i < threads; i++) {
            final int id = i;
            executor.submit(() -> {
                try {
                    for (int j = 0; j < entriesPerThread; j++) {
                        unsafeMap.put("t_" + id + "_k_" + j, j);
                    }
                } finally {
                    latch.countDown();
                }
            });
        }

        latch.await();
        executor.shutdown();

        //Then
        System.out.println("HashMap: " + unsafeMap.size() + " entries (expected 10000)");
    }

    @Test
    void concurrentHashMapNeverLosesEntries() throws InterruptedException {
        //Given
        ConcurrentHashMap<String, Integer> safeMap = new ConcurrentHashMap<>();
        int threads = 10;
        int entriesPerThread = 1000;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch latch = new CountDownLatch(threads);

        //When
        for (int i = 0; i < threads; i++) {
            final int id = i;
            executor.submit(() -> {
                try {
                    for (int j = 0; j < entriesPerThread; j++) {
                        safeMap.put("t_" + id + "_k_" + j, j);
                    }
                } finally {
                    latch.countDown();
                }
            });
        }

        //Then
        latch.await();
        executor.shutdown();

        assertThat(safeMap.size())
                .as("ConcurrentHashMap: all 10000 entries present")
                .isEqualTo(10000);
    }

    @Test
    void mergeIsAtomicIncrement() throws InterruptedException {
        //Given
        ConcurrentHashMap<String, Integer> map = new ConcurrentHashMap<>();
        int threads = 100;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch latch = new CountDownLatch(threads);
        ConcurrentMapExample example = new ConcurrentMapExample();

        //When
        for (int i = 0; i < threads; i++) {
            executor.submit(() -> {
                try {
                    for (int j = 0; j < 1000; j++) {
                        example.mergeIncrement(map, "counter");
                    }
                } finally {
                    latch.countDown();
                }
            });
        }

        //Then
        latch.await();
        executor.shutdown();

        assertThat(map.get("counter"))
                .as("merge() is atomic - all 100000 increments counted")
                .isEqualTo(100000);
    }

    @Test
    void concurrentMapVsSynchronizedMapPerformance() throws InterruptedException {
        //Given
        int threads = 10;
        int operations = 100000;

        //When
        Map<String, Integer> syncMap = Collections.synchronizedMap(new HashMap<>());
        long syncTime = benchmark(syncMap, threads, operations);

        ConcurrentHashMap<String, Integer> concMap = new ConcurrentHashMap<>();
        long concTime = benchmark(concMap, threads, operations);

        Hashtable<String, Integer> ht = new Hashtable<>();
        long htTime = benchmark(ht, threads, operations);

        System.out.println("synchronizedMap:   " + syncTime + "ms");
        System.out.println("Hashtable:         " + htTime + "ms");
        System.out.println("ConcurrentHashMap: " + concTime + "ms");

        //Then
        assertThat(concTime)
                .as("ConcurrentHashMap is faster than synchronizedMap")
                .isLessThan(syncTime);
    }


    private long benchmark(Map<String, Integer> map, int threads, int ops) throws InterruptedException {
        ExecutorService exec = Executors.newFixedThreadPool(threads);
        CountDownLatch latch = new CountDownLatch(threads);
        long start = System.currentTimeMillis();

        for (int i = 0; i < threads; i++) {
            final int id = i;
            exec.submit(() -> {
                try {
                    for (int j = 0; j < ops; j++) {
                        map.put("k_" + id + "_" + j, j);
                        map.get("k_" + id + "_" + j);
                    }
                } finally {
                    latch.countDown();
                }
            });
        }

        latch.await();
        exec.shutdown();
        return System.currentTimeMillis() - start;
    }
}
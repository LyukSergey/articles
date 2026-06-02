package com.art.examples.concarrentcollections;

import static org.assertj.core.api.AssertionsForInterfaceTypes.assertThat;

import java.util.Hashtable;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import jdk.jfr.Description;
import org.junit.jupiter.api.Test;

public class CompareHashTableAndConcurrentHashMapPerformance {

    @Test
    @Description("HashTable could be faster all keys are unique. In my case ConcurrentHashMap wins always, faster in 2 times")
    void uniqueKeys_lowContention() throws InterruptedException {
        //Given
        int threads = 10;
        int operations = 100000;

        //When
        Hashtable<String, Integer> ht = new Hashtable<>();
        long htTime = benchmark(ht, threads, operations, (map, threadId, j) -> {
            String key = "k-" + threadId + "-" + j;
            map.put(key, j);
            map.get(key);
        });

        ConcurrentHashMap<String, Integer> chm = new ConcurrentHashMap<>();
        long chmTime = benchmark(chm, threads, operations, (map, threadId, j) -> {
            String key = "k-" + threadId + "-" + j;
            map.put(key, j);
            map.get(key);
        });

        //Then
        System.out.println("Unique keys, low contention:");
        System.out.println("Hashtable:         " + htTime + "ms");
        System.out.println("ConcurrentHashMap: " + chmTime + "ms");
        System.out.println("Winner: " + (htTime < chmTime ? "Hashtable" : "ConcurrentHashMap"));
    }

    @Test
    @Description("ConcurrentHashMap faster in 4 times")
    void sharedKeys_highContention() throws InterruptedException {
        //Given
        int threads = 30;
        int operations = 100000;

        //When
        Hashtable<String, Integer> ht = new Hashtable<>();
        long htTime = benchmark(ht, threads, operations, (map, threadId, j) -> {
            String key = "shared-" + (j % 100);
            map.put(key, j);
            map.get(key);
        });

        ConcurrentHashMap<String, Integer> chm = new ConcurrentHashMap<>();
        long chmTime = benchmark(chm, threads, operations, (map, threadId, j) -> {
            String key = "shared-" + (j % 100);
            map.put(key, j);
            map.get(key);
        });

        //Then
        System.out.println("Shared keys, high contention");
        System.out.println("Hashtable:         " + htTime + "ms");
        System.out.println("ConcurrentHashMap: " + chmTime + "ms");
        System.out.println("Winner: " + (htTime < chmTime ? "Hashtable" : "ConcurrentHashMap"));

        assertThat(chmTime)
                .as("ConcurrentHashMap should be faster under high contention")
                .isLessThan(htTime);
    }

    @Test
    @Description("ConcurrentHashMap faster in 4 times approximately")
    void readHeavy_fewWrites() throws InterruptedException {
        //Given
        int threads = 30;
        int operations = 100000;

        //When
        Hashtable<String, Integer> ht = new Hashtable<>();
        ConcurrentHashMap<String, Integer> chm = new ConcurrentHashMap<>();
        for (int i = 0; i < 10000; i++) {
            ht.put("key-" + i, i);
            chm.put("key-" + i, i);
        }

        long htTime = benchmark(ht, threads, operations, (map, threadId, j) -> {
            if (j % 20 == 0) {
                map.put("key-" + (j % 10000), j);
            } else {
                map.get("key-" + (j % 10000));
            }
        });

        long chmTime = benchmark(chm, threads, operations, (map, threadId, j) -> {
            if (j % 20 == 0) {
                map.put("key-" + (j % 10000), j);
            } else {
                map.get("key-" + (j % 10000));
            }
        });

        //Then
        System.out.println("lots reads / few writes");
        System.out.println("Hashtable:         " + htTime + "ms");
        System.out.println("ConcurrentHashMap: " + chmTime + "ms");
        System.out.println("Winner: " + (htTime < chmTime ? "Hashtable" : "ConcurrentHashMap"));

        assertThat(chmTime)
                .as("ConcurrentHashMap should be faster - get() is lock-free")
                .isLessThan(htTime);
    }

    @Test
    @Description("ConcurrentHashMap faster in 4 times approximately")
    void readOnly_noWrites() throws InterruptedException {
        int threads = 20;
        int operations = 200000;

        Hashtable<String, Integer> ht = new Hashtable<>();
        ConcurrentHashMap<String, Integer> chm = new ConcurrentHashMap<>();
        for (int i = 0; i < 10000; i++) {
            ht.put("key-" + i, i);
            chm.put("key-" + i, i);
        }

        long htTime = benchmark(ht, threads, operations, (map, threadId, j) -> {
            map.get("key-" + (j % 10000));
        });

        long chmTime = benchmark(chm, threads, operations, (map, threadId, j) -> {
            map.get("key-" + (j % 10_000));
        });

        System.out.println("Only reads operations");
        System.out.println("Hashtable:         " + htTime + "ms");
        System.out.println("ConcurrentHashMap: " + chmTime + "ms");
        System.out.println("Winner: " + (htTime < chmTime ? "Hashtable" : "ConcurrentHashMap"));

        assertThat(chmTime)
                .as("ConcurrentHashMap should be faster - all reads are lock-free")
                .isLessThan(htTime);
    }

    private <K, V> long benchmark(Map<K, V> map, int threads, int ops, MapOperation<K, V> operation)
            throws InterruptedException {
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch latch = new CountDownLatch(threads);
        long start = System.currentTimeMillis();

        for (int i = 0; i < threads; i++) {
            final int threadId = i;
            executor.submit(() -> {
                try {
                    for (int j = 0; j < ops; j++) {
                        operation.execute(map, threadId, j);
                    }
                } finally {
                    latch.countDown();
                }
            });
        }

        latch.await();
        executor.shutdown();
        return System.currentTimeMillis() - start;
    }

    @FunctionalInterface
    interface MapOperation<K, V> {

        void execute(Map<K, V> map, int threadId, int iteration);
    }


}

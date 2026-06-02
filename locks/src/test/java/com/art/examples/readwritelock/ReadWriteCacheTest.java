package com.art.examples.readwritelock;

import static org.assertj.core.api.AssertionsForInterfaceTypes.assertThat;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ReadWriteCacheTest {

    private final int readerCount = 5;
    private ExecutorService executor;

    @BeforeEach
    void setUp() {
        executor = Executors.newFixedThreadPool(readerCount);
    }

    @AfterEach
    void tearDown() {
        executor.shutdown();
    }

    @Test
    void readersDoNotBlockEachOther() throws InterruptedException {
        //Given
        ReadWriteCache cache = new ReadWriteCache(200, 200);
        cache.put("key", "value");

        CountDownLatch latch = new CountDownLatch(readerCount);
        long start = System.currentTimeMillis();
        //When
        for (int i = 0; i < readerCount; i++) {
            executor.submit(() -> {
                try {
                    cache.get("key");
                } finally {
                    latch.countDown();
                }
            });
        }
        latch.await();
        executor.shutdown();
        long totalTime = System.currentTimeMillis() - start;
        System.out.printf("5 parallel reads completed in: %s ms%n", totalTime);
        //Then
        //In case of locking 5 * 200 ms = 1000 ms
        //Without locking approximately 200 ms
        assertThat(totalTime)
                .as("5 readers ran concurrently, not sequentially")
                .isLessThan(500);
    }

    @Test
    void writerBlocksReaders() throws InterruptedException {
        //Given
        ReadWriteCache cache = new ReadWriteCache(50, 500);
        cache.put("key", "value");

        CountDownLatch writeStarted = new CountDownLatch(1);
        CountDownLatch readDone = new CountDownLatch(1);
        long[] readWait = new long[1];

        //When
        new Thread(() -> {
            writeStarted.countDown();
            cache.put("key", "updated"); // holds write lock for 500ms
        }).start();

        writeStarted.await();
        Thread.sleep(50);

        long start = System.currentTimeMillis();
        new Thread(() -> {
            cache.get("key"); // blocked until writer finishes
            readWait[0] = System.currentTimeMillis() - start;
            readDone.countDown();
        }).start();
        readDone.await();

        //Then
        System.out.printf("Reader waited: %s ms for writer to finish%n", readWait[0]);
        assertThat(readWait[0])
                .as("Reader was blocked by writer")
                .isGreaterThan(200);
    }

    @Test
    void readersBlockWriter() throws InterruptedException {
        //Given
        ReadWriteCache cache = new ReadWriteCache(500, 50);
        cache.put("key", "value");

        CountDownLatch readersStarted = new CountDownLatch(3);
        CountDownLatch writeDone = new CountDownLatch(1);
        long[] writeWait = new long[1];

        //When
        for (int i = 0; i < 3; i++) {
            new Thread(() -> {
                readersStarted.countDown();
                cache.get("key"); // 3 readers hold read lock for 500ms
            }).start();
        }

        readersStarted.await();
        Thread.sleep(50);

        long start = System.currentTimeMillis();
        new Thread(() -> {
            cache.put("key", "updated"); // must wait for all readers
            writeWait[0] = System.currentTimeMillis() - start;
            writeDone.countDown();
        }).start();

        writeDone.await();

        //Then
        System.out.printf("Writer waited: %s ms for readers to finish%n", writeWait[0]);
        assertThat(writeWait[0])
                .as("Writer waited for all readers to release")
                .isGreaterThan(200);
    }


}
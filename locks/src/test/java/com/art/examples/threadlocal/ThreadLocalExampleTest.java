package com.art.examples.threadlocal;

import static org.assertj.core.api.AssertionsForInterfaceTypes.assertThat;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;

class ThreadLocalExampleTest {

    @Test
    void eachThreadHasItsOwnContext() throws InterruptedException {
        //Given
        int threadCount = 5;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch latch = new CountDownLatch(threadCount);
        String[] results = new String[threadCount];

        //When
        for (int i = 0; i < threadCount; i++) {
            final int id = i;
            executor.submit(() -> {
                try {
                    ThreadLocalExample.setContext("request-" + id);
                    Thread.sleep(100); // other threads run during this time
                    results[id] = ThreadLocalExample.getContext(); // still MY value
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    ThreadLocalExample.clearContext();
                    latch.countDown();
                }
            });
        }

        latch.await();
        executor.shutdown();

        //Then
        for (int i = 0; i < threadCount; i++) {
            assertThat(results[i])
                    .as("Thread " + i + " got its own context")
                    .isEqualTo("request-" + i);
        }
    }

    @Test
    void threadPoolLeakWithoutCleanup() throws InterruptedException {
        //Given
        ExecutorService pool = Executors.newFixedThreadPool(1); // 1 thread, reused

        //When
        // Request 1: sets context, FORGETS to clean up
        CountDownLatch req1 = new CountDownLatch(1);
        pool.submit(() -> {
            ThreadLocalExample.setContext("secret-token-12345");
            req1.countDown();
            // forgot clearContext()
        });
        req1.await();

        // Request 2: runs on the SAME thread — sees Request 1's data
        CountDownLatch req2 = new CountDownLatch(1);
        String[] leaked = new String[1];
        pool.submit(() -> {
            leaked[0] = ThreadLocalExample.getContext(); // should be null
            ThreadLocalExample.clearContext();
            req2.countDown();
        });
        req2.await();
        pool.shutdown();

        //Then
        assertThat(leaked[0])
                .as("Request 2 sees Request 1's data — ThreadLocal leak!")
                .isEqualTo("secret-token-12345");
    }

}
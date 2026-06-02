package com.art.examples.cas;

import static org.assertj.core.api.AssertionsForInterfaceTypes.assertThat;
import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;

class AtomicExamplesTest {

    @Test
    void atomicNeverLosesUpdates() throws InterruptedException {
        //Given
        AtomicExamples examples = new AtomicExamples();
        int threads = 100;
        int incrementsPerThread = 1000;
        ExecutorService executor = Executors.newFixedThreadPool(10);
        CountDownLatch latch = new CountDownLatch(threads);

        //When
        for (int i = 0; i < threads; i++) {
            executor.submit(() -> {
                try {
                    for (int j = 0; j < incrementsPerThread; j++) {
                        examples.increment();
                    }
                } finally {
                    latch.countDown();
                }
            });
        }
        latch.await();
        executor.shutdown();

        //Then
        assertThat(examples.getCount())
                .as("All 100000 increments counted - zero lost updates, no lock")
                .isEqualTo(100000);
    }

    @Test
    void nonAtomicCounterLosesUpdates() throws InterruptedException {
        //Given
        int[] unsafeCounter = {0};
        int threads = 100;
        int incrementsPerThread = 1000;
        ExecutorService executor = Executors.newFixedThreadPool(10);
        CountDownLatch latch = new CountDownLatch(threads);

        //When
        for (int i = 0; i < threads; i++) {
            executor.submit(() -> {
                try {
                    for (int j = 0; j < incrementsPerThread; j++) {
                        unsafeCounter[0]++; // NOT atomic: read → modify → write = 3 steps
                    }
                } finally {
                    latch.countDown();
                }
            });
        }

        latch.await();
        executor.shutdown();

        //Then
        assertThat(unsafeCounter[0]).isNotZero();
        System.out.printf("Non-atomic result: %s. Expected 100000%n", unsafeCounter[0]);
    }

    @Test
    void compareAndSetElectsExactlyOneLeader() throws InterruptedException {
        //Given
        AtomicExamples examples = new AtomicExamples();
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch done = new CountDownLatch(2);
        boolean[] results = new boolean[2];

        //When
        new Thread(() -> {
            ready.countDown();
            try {
                ready.await();
            } catch (InterruptedException e) {
                return;
            }
            results[0] = examples.tryBecomeLeader("none", "Thread-A");
            done.countDown();
        }).start();

        new Thread(() -> {
            ready.countDown();
            try {
                ready.await();
            } catch (InterruptedException e) {
                return;
            }
            results[1] = examples.tryBecomeLeader("none", "Thread-B");
            done.countDown();
        }).start();

        done.await();

        //Then
        assertThat(results[0] ^ results[1])
                .as("Exactly one thread became leader: A=" + results[0] + ", B=" + results[1])
                .isTrue();
    }

}
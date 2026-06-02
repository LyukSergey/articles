package com.art.examples.semaphore;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ThrottledApiClientTest {

    int threadCount = 6;
    long latency = 100;
    private ExecutorService syncExec;

    @BeforeEach
    void setUp() {
        syncExec = Executors.newFixedThreadPool(threadCount);
    }

    @AfterEach
    void tearDown() {
        syncExec.shutdown();
    }

    @Test
    void semaphoreIsFasterThanSynchronized() throws InterruptedException {
        //Given
        Object syncLock = new Object();
        CountDownLatch syncLatch = new CountDownLatch(threadCount);
        long syncStart = System.currentTimeMillis();

        //When
        //Synchronized part
        for (int i = 0; i < threadCount; i++) {
            syncExec.submit(() -> {
                try {
                    synchronized (syncLock) {
                        Thread.sleep(latency);
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    syncLatch.countDown();
                }
            });
        }
        syncLatch.await();
        long syncTime = System.currentTimeMillis() - syncStart;

        //Semaphore part
        ThrottledApiClient semClient = new ThrottledApiClient(3, latency, 50);
        CountDownLatch semLatch = new CountDownLatch(threadCount);
        long semStart = System.currentTimeMillis();
        for (int i = 0; i < threadCount; i++) {
            final int id = i;
            syncExec.submit(() -> {
                try {
                    System.out.println(semClient.call("req-" + id));
                } catch (Exception e) {
                    System.out.println("Error calling API: " + e.getMessage());
                } finally {
                    semLatch.countDown();
                }
            });
        }
        semLatch.await();
        long semTime = System.currentTimeMillis() - semStart;

        //Then
        System.out.printf("Synchronized: %s ms vs Semaphore(3): %s%n", syncTime, semTime);
        assertThat(semTime)
                .as("Semaphore is a bit faster — 3 threads run in parallel")
                .isLessThan(syncTime);
    }

    @Test
    void rejectsWhenAllPermitsExhausted() throws InterruptedException {
        //Given
        ThrottledApiClient client = new ThrottledApiClient(1, 500, 100); // 1 permit
        CountDownLatch firstStarted = new CountDownLatch(1);
        CountDownLatch secondDone = new CountDownLatch(1);
        boolean[] rejected = {false};

        //When
        new Thread(() -> {
            firstStarted.countDown();
            try {
                client.call("holds-permit");
            } catch (Exception e) {
                System.out.println("Rejected: " + e.getMessage());
            }
        }).start();
        firstStarted.await();

        Thread.sleep(50);

        new Thread(() -> {
            try {
                client.call("should-be-rejected");
            } catch (RuntimeException e) {
                rejected[0] = true;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                secondDone.countDown();
            }
        }).start();
        secondDone.await();

        //Then
        assertThat(rejected[0])
                .as("Request rejected - semaphore exhausted")
                .isTrue();
    }
}
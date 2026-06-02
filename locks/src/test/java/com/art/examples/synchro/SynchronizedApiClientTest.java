package com.art.examples.synchro;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class SynchronizedApiClientTest {

    @Test
    void onlyOneThreadExecutesAtATime() throws InterruptedException {
        //Given
        SynchronizedApiClient client = new SynchronizedApiClient(200);
        int threadCount = 5;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        AtomicInteger maxConcurrent = new AtomicInteger(0);
        CountDownLatch latch = new CountDownLatch(threadCount);

        //When
        for (int i = 0; i < threadCount; i++) {
            final int id = i;
            executor.submit(() -> {
                try {
                    client.callApi("request-" + id);
                    int current = client.getActiveRequests();
                    maxConcurrent.updateAndGet(max -> Math.max(max, current + 1));
                } finally {
                    latch.countDown();
                }
            });
        }

        latch.await();
        executor.shutdown();

        //Then
        assertThat(maxConcurrent.get()).isEqualTo(1);
    }

}
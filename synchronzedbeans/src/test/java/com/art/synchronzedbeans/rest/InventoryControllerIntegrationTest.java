package com.art.synchronzedbeans.rest;

import static org.assertj.core.api.AssertionsForInterfaceTypes.assertThat;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLongArray;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.web.client.RestTemplate;

@Slf4j
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class InventoryControllerIntegrationTest {

    @LocalServerPort
    private int port;

    private final RestTemplate restTemplate = new RestTemplate();

    @Test
    void getStockBlockedByAddStock() throws InterruptedException {
        //Given
        CountDownLatch postStarted = new CountDownLatch(1);
        CountDownLatch getDone = new CountDownLatch(1);
        long[] getTime = new long[1];

        //When
        // thread 1 POST holds lock for 500ms
        new Thread(() -> {
            postStarted.countDown();
            restTemplate.postForObject(
                    url("/inventory/stock/SKU-1?quantity=50"),
                    null, String.class);
        }, "test-poster").start();

        postStarted.await();
        Thread.sleep(300); // ensure POST has the lock

        // thread 2 GET different SKU, should be instant
        long start = System.currentTimeMillis();
        new Thread(() -> {
            restTemplate.getForObject(
                    url("/inventory/stock/SKU-2"),
                    Integer.class);
            getTime[0] = System.currentTimeMillis() - start;
            getDone.countDown();
        }, "test-getter").start();

        getDone.await();

        //Then
        assertThat(getTime[0])
                .as("GET blocked by POST, same synchronized lock on singleton")
                .isGreaterThan(200);

    }

    @Test
    void mixedWorkload_writesBlockReads() throws InterruptedException {
        log.info("Mixed workload — 2 writers + 8 readers");
        int writers = 2;
        int readers = 8;
        int total = writers + readers;

        ExecutorService executor = Executors.newFixedThreadPool(total);
        CountDownLatch allDone = new CountDownLatch(total);
        AtomicLongArray responseTimes = new AtomicLongArray(total);
        String[] requestTypes = new String[total];

        long testStart = System.currentTimeMillis();

        // Submit writers
        for (int i = 0; i < writers; i++) {
            final int id = i;
            requestTypes[id] = "WRITE";
            executor.submit(() -> {
                restTemplate.postForObject(
                        url("/inventory/stock/SKU-1?quantity=10"),
                        null, String.class);
                responseTimes.set(id, System.currentTimeMillis() - testStart);
                allDone.countDown();
            });
        }
        //Needed to be sure that writers acquire lock
        Thread.sleep(300);

        // Submit readers
        for (int i = 0; i < readers; i++) {
            final int id = writers + i;
            requestTypes[id] = "READ ";
            executor.submit(() -> {
                restTemplate.getForObject(
                        url("/inventory/stock/SKU-2"),
                        Integer.class);
                responseTimes.set(id, System.currentTimeMillis() - testStart); // від початку тесту
                allDone.countDown();
            });
        }

        allDone.await();
        executor.shutdown();

        log.info("Completion time from test start (lower = faster)");
        for (int i = 0; i < total; i++) {
            long time = responseTimes.get(i);
            String bar = "|".repeat((int) (time / 20));
            log.info(String.format("  %s #%2d: completed at %5dms  %s", requestTypes[i], i + 1, time, bar));
        }
    }

    private String url(String path) {
        return "http://localhost:" + port + path;
    }

}
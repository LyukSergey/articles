package com.art.examples.semaphore;

import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

public class ThrottledApiClient {

    private final Semaphore semaphore;
    private final long callDuration;
    private final long acquireTimeout;

    public ThrottledApiClient(int maxConcurrent, long callDuration, long acquireTimeout) {
        this.semaphore = new Semaphore(maxConcurrent, true); // fair = FIFO order
        this.callDuration = callDuration;
        this.acquireTimeout = acquireTimeout;
    }

    public String call(String request) throws InterruptedException {
        if (semaphore.tryAcquire(acquireTimeout, TimeUnit.MILLISECONDS)) {
            try {
                Thread.sleep(callDuration);
                System.out.println(Thread.currentThread().getName());
                return String.format("Response: %s", request);
            } finally {
                semaphore.release(); //dont forget!
            }
        }
        throw new RuntimeException("Too many concurrent requests — rejected");
    }

    public int getAvailablePermits() {
        return semaphore.availablePermits();
    }

}

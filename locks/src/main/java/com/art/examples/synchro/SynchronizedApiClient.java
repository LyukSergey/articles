package com.art.examples.synchro;

import java.util.concurrent.atomic.AtomicInteger;

public class SynchronizedApiClient {

    private final AtomicInteger activeRequests = new AtomicInteger(0);
    private final long simulatedLatency;

    public SynchronizedApiClient(long simulatedLatency) {
        this.simulatedLatency = simulatedLatency;
    }

    public synchronized String callApi(String request) {
        activeRequests.incrementAndGet();
        try {
            Thread.sleep(simulatedLatency);
            return "Response for: " + request;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException(e);
        } finally {
            activeRequests.decrementAndGet();
        }
    }

    public synchronized String getStatus() {
        return "Active requests: " + activeRequests.get();
    }

    public int getActiveRequests() {
        return activeRequests.get();
    }
}

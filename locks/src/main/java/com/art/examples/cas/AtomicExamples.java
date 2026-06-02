package com.art.examples.cas;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.LongAdder;

public class AtomicExamples {

    private final AtomicInteger counter = new AtomicInteger(0);
    private final AtomicReference<String> leader = new AtomicReference<>("none");
    private final LongAdder eventCounter = new LongAdder();

    public int increment() {
        return counter.incrementAndGet();
    }

    public int getCount() {
        return counter.get();
    }

    public boolean tryBecomeLeader(String expected, String name) {
        return leader.compareAndSet(expected, name);
    }

    public String getLeader() {
        return leader.get();
    }

    public void recordEvent() {
        eventCounter.increment();
    }

    public long getEventCount() {
        return eventCounter.sum();
    }
}

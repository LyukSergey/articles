# Java Locks: Deadlocks, How They Happen, and Every Way to Fix Them

## The Problem: What Is a Deadlock?

A deadlock is when two or more threads are **permanently blocked**, each waiting for a resource the other holds. No thread can proceed. No error is thrown. No timeout. The application silently freezes — the worst kind of production incident.

### The Classic Scenario

```
Thread 1: locks Resource A → tries to lock Resource B → waits...
Thread 2: locks Resource B → tries to lock Resource A → waits...

Both threads wait forever. Neither will ever release their lock.
```

### Real-World Example: Money Transfer

Two users transfer money simultaneously. User A sends money to User B, and User B sends money to User A — at the exact same moment.

```java
package com.art.examples.deadlock;

public class DeadlockTransfer {

    private final Object lockA = new Object();
    private final Object lockB = new Object();
    private int accountA = 1000;
    private int accountB = 1000;

    // Thread 1 calls this: locks A first, then tries to lock B
    public void transferAtoB(int amount) {
        synchronized (lockA) {
            sleep(50); // simulate validation, gives Thread 2 time to lock B
            synchronized (lockB) {
                accountA -= amount;
                accountB += amount;
            }
        }
    }

    // Thread 2 calls this: locks B first, then tries to lock A
    public void transferBtoA(int amount) {
        synchronized (lockB) { // OPPOSITE ORDER — this causes the deadlock
            sleep(50);
            synchronized (lockA) {
                accountB -= amount;
                accountA += amount;
            }
        }
    }

    public int getAccountA() { return accountA; }
    public int getAccountB() { return accountB; }

    private void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
}
```

### Test That Proves the Deadlock

```java
package com.art.examples.deadlock;

import org.junit.jupiter.api.Test;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import static org.assertj.core.api.Assertions.assertThat;

class DeadlockTransferTest {

    @Test
    void oppositeOrderCausesDeadlock() throws InterruptedException {
        DeadlockTransfer transfer = new DeadlockTransfer();

        CountDownLatch bothStarted = new CountDownLatch(2);
        CountDownLatch done = new CountDownLatch(2);

        Thread t1 = new Thread(() -> {
            bothStarted.countDown();
            try { bothStarted.await(); } catch (InterruptedException e) { return; }
            transfer.transferAtoB(100);
            done.countDown();
        });

        Thread t2 = new Thread(() -> {
            bothStarted.countDown();
            try { bothStarted.await(); } catch (InterruptedException e) { return; }
            transfer.transferBtoA(100);
            done.countDown();
        });

        t1.start();
        t2.start();

        // Wait max 3 seconds — if deadlocked, they'll never finish
        boolean finished = done.await(3, TimeUnit.SECONDS);

        if (!finished) {
            t1.interrupt();
            t2.interrupt();
        }

        assertThat(finished)
                .as("Threads deadlocked — neither completed within 3 seconds")
                .isFalse();
    }
}
```

Output:
```
Threads deadlocked — neither completed within 3 seconds
```

Neither thread threw an exception. Neither thread crashed. They simply **stopped forever**.

---

## Four Conditions for Deadlock (Coffman Conditions)

A deadlock requires **ALL FOUR** conditions to be true simultaneously. Break any one — deadlock becomes impossible.

| # | Condition | Meaning |
|---|---|---|
| 1 | **Mutual exclusion** | Only one thread can hold the resource |
| 2 | **Hold and wait** | Thread holds one lock while waiting for another |
| 3 | **No preemption** | Lock can't be forcibly taken from a thread |
| 4 | **Circular wait** | Thread A waits for B, Thread B waits for A |

Each solution below breaks one or more of these conditions.

---

## Solution 1: Consistent Lock Ordering (breaks Circular Wait)

The simplest fix: **always acquire locks in the same order**, regardless of which method calls them.

```java
package com.art.examples.deadlock;

public class ConsistentOrderTransfer {

    private final Object lockA = new Object();
    private final Object lockB = new Object();
    private int accountA = 1000;
    private int accountB = 1000;

    public void transferAtoB(int amount) {
        synchronized (lockA) { // always A first
            synchronized (lockB) { // then B
                accountA -= amount;
                accountB += amount;
            }
        }
    }

    public void transferBtoA(int amount) {
        synchronized (lockA) { // SAME ORDER: A first, then B
            synchronized (lockB) {
                accountB -= amount;
                accountA += amount;
            }
        }
    }

    public int getAccountA() { return accountA; }
    public int getAccountB() { return accountB; }
}
```

```java
package com.art.examples.deadlock;

import org.junit.jupiter.api.Test;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import static org.assertj.core.api.Assertions.assertThat;

class ConsistentOrderTransferTest {

    @Test
    void sameOrderPreventsDeadlock() throws InterruptedException {
        ConsistentOrderTransfer transfer = new ConsistentOrderTransfer();

        CountDownLatch bothStarted = new CountDownLatch(2);
        CountDownLatch done = new CountDownLatch(2);

        Thread t1 = new Thread(() -> {
            bothStarted.countDown();
            try { bothStarted.await(); } catch (InterruptedException e) { return; }
            transfer.transferAtoB(100);
            done.countDown();
        });

        Thread t2 = new Thread(() -> {
            bothStarted.countDown();
            try { bothStarted.await(); } catch (InterruptedException e) { return; }
            transfer.transferBtoA(100);
            done.countDown();
        });

        t1.start();
        t2.start();

        boolean finished = done.await(3, TimeUnit.SECONDS);

        assertThat(finished)
                .as("Both threads completed — consistent lock order prevents deadlock")
                .isTrue();

        // Transfers cancel out: A-100+100=1000, B+100-100=1000
        assertThat(transfer.getAccountA()).isEqualTo(1000);
        assertThat(transfer.getAccountB()).isEqualTo(1000);
    }
}
```

**When to use:** When you control all lock acquisitions and can enforce a global order.

**Limitation:** In large systems with dozens of locks, maintaining a consistent order becomes hard. One developer breaks the order — deadlock is back.

---

## Solution 2: ReentrantLock + tryLock (breaks No Preemption)

With `synchronized`, a thread waits forever if it can't get the lock. There is no way to give up, no timeout, no escape. `ReentrantLock.tryLock()` lets the thread **give up after a timeout** instead of waiting forever.

```java
package com.art.examples.deadlock;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

public class TryLockTransfer {

    private final ReentrantLock lockA = new ReentrantLock();
    private final ReentrantLock lockB = new ReentrantLock();
    private int accountA = 1000;
    private int accountB = 1000;

    // Even with OPPOSITE lock order — no deadlock!
    // tryLock gives up after timeout instead of waiting forever.
    public boolean transferAtoB(int amount) throws InterruptedException {
        if (lockA.tryLock(200, TimeUnit.MILLISECONDS)) {
            try {
                Thread.sleep(50);
                if (lockB.tryLock(200, TimeUnit.MILLISECONDS)) {
                    try {
                        accountA -= amount;
                        accountB += amount;
                        return true;
                    } finally {
                        lockB.unlock();
                    }
                }
            } finally {
                lockA.unlock();
            }
        }
        return false; // could not acquire both locks — caller can retry
    }

    public boolean transferBtoA(int amount) throws InterruptedException {
        if (lockB.tryLock(200, TimeUnit.MILLISECONDS)) { // opposite order — but safe!
            try {
                Thread.sleep(50);
                if (lockA.tryLock(200, TimeUnit.MILLISECONDS)) {
                    try {
                        accountB -= amount;
                        accountA += amount;
                        return true;
                    } finally {
                        lockA.unlock();
                    }
                }
            } finally {
                lockB.unlock();
            }
        }
        return false;
    }

    public int getAccountA() { return accountA; }
    public int getAccountB() { return accountB; }
}
```

```java
package com.art.examples.deadlock;

import org.junit.jupiter.api.Test;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import static org.assertj.core.api.Assertions.assertThat;

class TryLockTransferTest {

    @Test
    void tryLockPreventsDeadlockEvenWithOppositeOrder() throws InterruptedException {
        TryLockTransfer transfer = new TryLockTransfer();

        CountDownLatch bothStarted = new CountDownLatch(2);
        CountDownLatch done = new CountDownLatch(2);
        boolean[] results = new boolean[2];

        Thread t1 = new Thread(() -> {
            bothStarted.countDown();
            try {
                bothStarted.await();
                results[0] = transfer.transferAtoB(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                done.countDown();
            }
        });

        Thread t2 = new Thread(() -> {
            bothStarted.countDown();
            try {
                bothStarted.await();
                results[1] = transfer.transferBtoA(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                done.countDown();
            }
        });

        t1.start();
        t2.start();

        boolean finished = done.await(3, TimeUnit.SECONDS);

        assertThat(finished)
                .as("Both threads completed — tryLock prevents deadlock")
                .isTrue();

        System.out.println("Transfer A→B: " + results[0] + ", Transfer B→A: " + results[1]);
        // At least one succeeded. The other may have timed out — but no deadlock.
    }
}
```

**When to use:** When you can't guarantee lock ordering (e.g., dynamic lock selection based on runtime data).

**Limitation:** Failed thread must handle the rejection — retry logic adds complexity.

---

## Solution 3: Reduce Lock Scope with Separate Lock Objects (breaks Hold and Wait)

The problem with `synchronized` on methods: ALL synchronized methods in a class share **one lock** — the object instance. Unrelated operations block each other.

### The Problem

```java
package com.art.examples.scope;

public class SharedLockProblem {

    private int balance = 100;
    private int transactionCount = 0;

    // Locks THIS object for 300ms
    public synchronized void withdraw(int amount) {
        sleep(300);
        balance -= amount;
    }

    // Also locks THIS object — blocked while withdraw() is running
    // Even though it touches DIFFERENT data
    public synchronized int getTransactionCount() {
        return transactionCount;
    }

    // Also blocked — shares the same lock
    public synchronized int getBalance() {
        return balance;
    }

    private void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
}
```

```java
package com.art.examples.scope;

import org.junit.jupiter.api.Test;
import java.util.concurrent.CountDownLatch;
import static org.assertj.core.api.Assertions.assertThat;

class SharedLockProblemTest {

    @Test
    void unrelatedMethodsBlockEachOther() throws InterruptedException {
        SharedLockProblem service = new SharedLockProblem();

        // Step 1: getTransactionCount() without contention — instant
        long start1 = System.currentTimeMillis();
        service.getTransactionCount();
        long withoutLock = System.currentTimeMillis() - start1;
        System.out.println("getTransactionCount() without lock: " + withoutLock + "ms");

        // Step 2: getTransactionCount() WHILE withdraw() holds the lock — blocked
        CountDownLatch withdrawStarted = new CountDownLatch(1);
        CountDownLatch countDone = new CountDownLatch(1);
        long[] withLock = new long[1];

        new Thread(() -> {
            withdrawStarted.countDown();
            service.withdraw(10); // holds lock for 300ms
        }).start();

        withdrawStarted.await();
        Thread.sleep(50);

        long start2 = System.currentTimeMillis();
        new Thread(() -> {
            service.getTransactionCount(); // blocked by withdraw()!
            withLock[0] = System.currentTimeMillis() - start2;
            countDone.countDown();
        }).start();

        countDone.await();

        System.out.println("getTransactionCount() with lock:  " + withLock[0] + "ms");
        System.out.println("Difference: " + (withLock[0] - withoutLock) + "ms — this is the blocking time");

        assertThat(withLock[0])
                .as("getTransactionCount() was blocked by unrelated withdraw()")
                .isGreaterThan(withoutLock + 100);
    }
}
```

### The Fix: Separate Lock Objects

```java
package com.art.examples.scope;

public class SeparateLocksSolution {

    private final Object balanceLock = new Object();
    private final Object transactionLock = new Object();

    private int balance = 100;
    private int transactionCount = 0;

    public void withdraw(int amount) {
        synchronized (balanceLock) { // only locks balance operations
            sleep(300);
            balance -= amount;
        }
    }

    // Uses a DIFFERENT lock — NOT blocked by withdraw()
    public int getTransactionCount() {
        synchronized (transactionLock) {
            return transactionCount;
        }
    }

    public int getBalance() {
        synchronized (balanceLock) {
            return balance;
        }
    }

    // No lock at all — stateless operation
    public String getAccountType() {
        return "SAVINGS";
    }

    private void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
}
```

```java
package com.art.examples.scope;

import org.junit.jupiter.api.Test;
import java.util.concurrent.CountDownLatch;
import static org.assertj.core.api.Assertions.assertThat;

class SeparateLocksSolutionTest {

    @Test
    void separateLocksAllowParallelExecution() throws InterruptedException {
        SeparateLocksSolution service = new SeparateLocksSolution();

        CountDownLatch withdrawStarted = new CountDownLatch(1);
        CountDownLatch countDone = new CountDownLatch(1);
        long[] countTime = new long[1];

        new Thread(() -> {
            withdrawStarted.countDown();
            service.withdraw(10); // holds balanceLock for 300ms
        }).start();

        withdrawStarted.await();
        Thread.sleep(50);

        long start = System.currentTimeMillis();
        new Thread(() -> {
            service.getTransactionCount(); // uses transactionLock — NOT blocked!
            countTime[0] = System.currentTimeMillis() - start;
            countDone.countDown();
        }).start();

        countDone.await();

        System.out.println("getTransactionCount() with separate lock: " + countTime[0] + "ms");

        assertThat(countTime[0])
                .as("getTransactionCount() was NOT blocked — separate lock objects")
                .isLessThan(50);
    }
}
```

---

## Solution 4: ReadWriteLock (breaks Mutual Exclusion for Reads)

With `synchronized`, readers block other readers. If 95% of operations are reads — you're wasting 95% of throughput.

`ReadWriteLock` allows **multiple readers simultaneously**, but writers get exclusive access.

```java
package com.art.examples.readwrite;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

public class ReadWriteCache {

    private final ReadWriteLock lock = new ReentrantReadWriteLock();
    private final Map<String, String> cache = new HashMap<>();
    private final long readLatency;
    private final long writeLatency;

    public ReadWriteCache(long readLatency, long writeLatency) {
        this.readLatency = readLatency;
        this.writeLatency = writeLatency;
    }

    // READ lock: multiple threads can hold this simultaneously
    public String get(String key) {
        lock.readLock().lock();
        try {
            sleep(readLatency);
            return cache.get(key);
        } finally {
            lock.readLock().unlock();
        }
    }

    // WRITE lock: exclusive — blocks all readers and other writers
    public void put(String key, String value) {
        lock.writeLock().lock();
        try {
            sleep(writeLatency);
            cache.put(key, value);
        } finally {
            lock.writeLock().unlock();
        }
    }

    private void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
}
```

```java
package com.art.examples.readwrite;

import org.junit.jupiter.api.Test;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import static org.assertj.core.api.Assertions.assertThat;

class ReadWriteCacheTest {

    // 5 readers run at the same time — ~200ms total, not 1000ms
    @Test
    void readersDoNotBlockEachOther() throws InterruptedException {
        ReadWriteCache cache = new ReadWriteCache(200, 200);
        cache.put("key", "value");

        int readerCount = 5;
        ExecutorService executor = Executors.newFixedThreadPool(readerCount);
        CountDownLatch latch = new CountDownLatch(readerCount);

        long start = System.currentTimeMillis();

        for (int i = 0; i < readerCount; i++) {
            executor.submit(() -> {
                try { cache.get("key"); }
                finally { latch.countDown(); }
            });
        }

        latch.await();
        executor.shutdown();
        long totalTime = System.currentTimeMillis() - start;

        System.out.println("5 parallel reads completed in: " + totalTime + "ms");
        // If readers blocked each other: 5 × 200ms = ~1000ms
        // With ReadWriteLock: all in parallel = ~200ms
        assertThat(totalTime)
                .as("5 readers ran concurrently, not sequentially")
                .isLessThan(500);
    }

    // Writer blocks all readers
    @Test
    void writerBlocksReaders() throws InterruptedException {
        ReadWriteCache cache = new ReadWriteCache(50, 500);
        cache.put("key", "value");

        CountDownLatch writeStarted = new CountDownLatch(1);
        CountDownLatch readDone = new CountDownLatch(1);
        long[] readWait = new long[1];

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

        System.out.println("Reader waited: " + readWait[0] + "ms for writer to finish");
        assertThat(readWait[0])
                .as("Reader was blocked by writer")
                .isGreaterThan(200);
    }

    // Readers block writer (writer must wait for all readers to finish)
    @Test
    void readersBlockWriter() throws InterruptedException {
        ReadWriteCache cache = new ReadWriteCache(500, 50);
        cache.put("key", "value");

        CountDownLatch readersStarted = new CountDownLatch(3);
        CountDownLatch writeDone = new CountDownLatch(1);
        long[] writeWait = new long[1];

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

        System.out.println("Writer waited: " + writeWait[0] + "ms for readers to finish");
        assertThat(writeWait[0])
                .as("Writer waited for all readers to release")
                .isGreaterThan(200);
    }
}
```

---

## Solution 5: Semaphore — Allow N Threads Instead of 1

All previous solutions allow at most **one** writer. But what if the resource can handle 3, 5, or 10 concurrent threads?

```java
package com.art.examples.semaphore;

import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

public class ThrottledApiClient {

    private final Semaphore semaphore;
    private final long callDuration;

    public ThrottledApiClient(int maxConcurrent, long callDuration) {
        this.semaphore = new Semaphore(maxConcurrent, true); // fair = FIFO order
        this.callDuration = callDuration;
    }

    public String call(String request) throws InterruptedException {
        if (semaphore.tryAcquire(3, TimeUnit.SECONDS)) {
            try {
                Thread.sleep(callDuration);
                return "Response: " + request;
            } finally {
                semaphore.release(); // ALWAYS in finally
            }
        }
        throw new RuntimeException("Too many concurrent requests — rejected");
    }

    public int getAvailablePermits() {
        return semaphore.availablePermits();
    }
}
```

```java
package com.art.examples.semaphore;

import org.junit.jupiter.api.Test;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.assertThat;

class ThrottledApiClientTest {

    @Test
    void semaphoreIsFasterThanSynchronized() throws InterruptedException {
        int threadCount = 6;
        long latency = 100;

        // synchronized: 1 at a time → 6 × 100ms = ~600ms
        Object syncLock = new Object();
        ExecutorService syncExec = Executors.newFixedThreadPool(threadCount);
        CountDownLatch syncLatch = new CountDownLatch(threadCount);
        long syncStart = System.currentTimeMillis();

        for (int i = 0; i < threadCount; i++) {
            syncExec.submit(() -> {
                try {
                    synchronized (syncLock) { Thread.sleep(latency); }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    syncLatch.countDown();
                }
            });
        }
        syncLatch.await();
        syncExec.shutdown();
        long syncTime = System.currentTimeMillis() - syncStart;

        // Semaphore(3): 3 at a time → 2 batches × 100ms = ~200ms
        ThrottledApiClient semClient = new ThrottledApiClient(3, latency);
        ExecutorService semExec = Executors.newFixedThreadPool(threadCount);
        CountDownLatch semLatch = new CountDownLatch(threadCount);
        long semStart = System.currentTimeMillis();

        for (int i = 0; i < threadCount; i++) {
            final int id = i;
            semExec.submit(() -> {
                try { semClient.call("req-" + id); }
                catch (Exception e) { /* rejected */ }
                finally { semLatch.countDown(); }
            });
        }
        semLatch.await();
        semExec.shutdown();
        long semTime = System.currentTimeMillis() - semStart;

        System.out.println("synchronized: " + syncTime + "ms | Semaphore(3): " + semTime + "ms");

        assertThat(semTime)
                .as("Semaphore is faster — 3 threads run in parallel")
                .isLessThan(syncTime);
    }

    @Test
    void rejectsWhenAllPermitsExhausted() throws InterruptedException {
        ThrottledApiClient client = new ThrottledApiClient(1, 500); // 1 permit
        CountDownLatch firstStarted = new CountDownLatch(1);
        CountDownLatch secondDone = new CountDownLatch(1);
        boolean[] rejected = {false};

        new Thread(() -> {
            firstStarted.countDown();
            try { client.call("holds-permit"); }
            catch (Exception e) { /* */ }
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

        assertThat(rejected[0])
                .as("Request rejected — semaphore exhausted")
                .isTrue();
    }
}
```

### Semaphore Pitfalls

```java
// Pitfall 1: Forgotten release — permits leak
semaphore.acquire();
processRequest(); // throws exception
semaphore.release(); // NEVER executes — permit lost forever
// Fix: ALWAYS use try/finally

// Pitfall 2: Release without acquire — permits grow beyond initial count
Semaphore sem = new Semaphore(3);
sem.release(); // permits = 4! No validation. No exception. Silently broken.

// Pitfall 3: Binary semaphore (permits=1) is NOT reentrant
Semaphore binary = new Semaphore(1);
binary.acquire();
binary.acquire(); // DEADLOCK — thread blocks itself forever
```

---

## Solution 6: Atomic Classes — No Lock at All (breaks Mutual Exclusion)

The fastest approach: eliminate locks entirely. Use CPU-level **Compare-And-Swap (CAS)** — a single atomic instruction.

### How CAS Works

```
Thread wants to change value from 5 to 6:
1. Read current value from memory: 5
2. CPU instruction: "If value is STILL 5, set it to 6"
   → Value is still 5? → SUCCESS: set to 6
   → Value changed to 7 (another thread)? → FAIL: retry from step 1

No thread ever blocks. Failed threads retry immediately.
```

```java
package com.art.examples.atomic;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.LongAdder;

public class AtomicExamples {

    // AtomicInteger: thread-safe counter, no lock
    private final AtomicInteger counter = new AtomicInteger(0);

    // AtomicReference: thread-safe object swap (e.g., leader election)
    private final AtomicReference<String> leader = new AtomicReference<>("none");

    // LongAdder: optimized for high-contention counters
    // Each thread updates its own internal cell, sum() merges them
    // AtomicLong: all threads CAS on ONE location → many retries → slow
    // LongAdder: threads spread across cells → fewer retries → fast
    private final LongAdder eventCounter = new LongAdder();

    public int increment() {
        return counter.incrementAndGet(); // single CAS instruction
    }

    public int getCount() {
        return counter.get();
    }

    // CAS: only update if current value matches expected
    // Exactly one thread wins — no duplicates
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
```

```java
package com.art.examples.atomic;

import org.junit.jupiter.api.Test;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import static org.assertj.core.api.Assertions.assertThat;

class AtomicExamplesTest {

    @Test
    void atomicNeverLosesUpdates() throws InterruptedException {
        AtomicExamples examples = new AtomicExamples();
        int threads = 100;
        int incrementsPerThread = 1000;
        ExecutorService executor = Executors.newFixedThreadPool(10);
        CountDownLatch latch = new CountDownLatch(threads);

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

        assertThat(examples.getCount())
                .as("All 100,000 increments counted — zero lost updates, no lock")
                .isEqualTo(100_000);
    }

    // Proves: regular int LOSES updates under concurrency
    @Test
    void nonAtomicCounterLosesUpdates() throws InterruptedException {
        int[] unsafeCounter = {0};
        int threads = 100;
        int incrementsPerThread = 1000;
        ExecutorService executor = Executors.newFixedThreadPool(10);
        CountDownLatch latch = new CountDownLatch(threads);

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

        System.out.println("Non-atomic result: " + unsafeCounter[0] + " (expected 100,000)");
        // Almost always less than 100,000 — updates lost silently
    }

    @Test
    void compareAndSetElectsExactlyOneLeader() throws InterruptedException {
        AtomicExamples examples = new AtomicExamples();
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch done = new CountDownLatch(2);
        boolean[] results = new boolean[2];

        new Thread(() -> {
            ready.countDown();
            try { ready.await(); } catch (InterruptedException e) { return; }
            results[0] = examples.tryBecomeLeader("none", "Thread-A");
            done.countDown();
        }).start();

        new Thread(() -> {
            ready.countDown();
            try { ready.await(); } catch (InterruptedException e) { return; }
            results[1] = examples.tryBecomeLeader("none", "Thread-B");
            done.countDown();
        }).start();

        done.await();

        // Exactly one wins — CAS is atomic at CPU level
        assertThat(results[0] ^ results[1])
                .as("Exactly one thread became leader: A=" + results[0] + ", B=" + results[1])
                .isTrue();
    }
}
```

### When to Use Which Atomic

| Class | Use case |
|---|---|
| `AtomicInteger` / `AtomicLong` | Counters, sequences (low-medium contention) |
| `LongAdder` | High-throughput counters — metrics, stats (high contention) |
| `AtomicReference<T>` | Thread-safe object swap — leader election, config reload |
| `AtomicStampedReference<T>` | ABA-safe updates — when value can cycle back |
| `AtomicBoolean` | Flags, one-time initialization |

---

## Solution 7: Concurrent Collections — No Manual Locking (breaks Mutual Exclusion)

Don't protect a `HashMap` with `synchronized`. Use collections designed for concurrency.

### Why HashMap / TreeMap / HashSet Are Dangerous

| Collection | Thread-safe? | What happens under concurrency |
|---|---|---|
| `HashMap` | No | Lost entries, infinite loops (Java 7), corrupted data |
| `TreeMap` | No | Corrupted Red-Black tree during rebalancing — NPE, wrong results |
| `HashSet` | No | Backed by HashMap — same problems |
| `TreeSet` | No | Backed by TreeMap — same problems |
| `Hashtable` | Yes, but slow | Every method `synchronized` — one reader blocks everyone |
| `Collections.synchronizedMap()` | Yes, but slow | Same — global lock on every operation |

### The Right Alternatives

| Need | Use | How it works |
|---|---|---|
| Map (unsorted) | `ConcurrentHashMap` | Per-bucket locking + lock-free reads |
| Map (sorted) | `ConcurrentSkipListMap` | Lock-free skip list, O(log n) |
| Set (unsorted) | `ConcurrentHashMap.newKeySet()` | Backed by ConcurrentHashMap |
| Set (sorted) | `ConcurrentSkipListSet` | Backed by ConcurrentSkipListMap |
| List (read-heavy) | `CopyOnWriteArrayList` | Copies entire array on write — reads are free |
| Queue | `ConcurrentLinkedQueue` | Lock-free non-blocking queue |
| Blocking queue | `LinkedBlockingQueue` / `ArrayBlockingQueue` | put() blocks if full, take() blocks if empty |

```java
package com.art.examples.collections;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

public class ConcurrentMapExample {

    // WRONG: check-then-act is NOT atomic even with ConcurrentHashMap
    public void unsafeIncrement(ConcurrentHashMap<String, Integer> map, String key) {
        if (map.containsKey(key)) {         // Thread A: checks — present
            map.put(key, map.get(key) + 1); // Thread B: also checks — present, both overwrite
        } else {
            map.put(key, 1);
        }
        // Result: one increment lost
    }

    // RIGHT: computeIfAbsent + AtomicInteger — single atomic operation
    public void safeIncrement(ConcurrentHashMap<String, AtomicInteger> map, String key) {
        map.computeIfAbsent(key, k -> new AtomicInteger(0)).incrementAndGet();
        // computeIfAbsent is atomic — exactly ONE AtomicInteger created per key
        // incrementAndGet is atomic — no lost updates
    }

    // RIGHT: merge — atomic read-modify-write
    public void mergeIncrement(ConcurrentHashMap<String, Integer> map, String key) {
        map.merge(key, 1, Integer::sum);
        // If key exists: new value = old value + 1
        // If key absent: value = 1
        // Entire operation is atomic
    }
}
```

```java
package com.art.examples.collections;

import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.assertThat;

class ConcurrentMapExampleTest {

    @Test
    void hashMapLosesEntries() throws InterruptedException {
        Map<String, Integer> unsafeMap = new HashMap<>();
        int threads = 10;
        int entriesPerThread = 1000;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch latch = new CountDownLatch(threads);

        for (int i = 0; i < threads; i++) {
            final int id = i;
            executor.submit(() -> {
                try {
                    for (int j = 0; j < entriesPerThread; j++) {
                        unsafeMap.put("t" + id + "-k" + j, j);
                    }
                } finally {
                    latch.countDown();
                }
            });
        }

        latch.await();
        executor.shutdown();

        System.out.println("HashMap: " + unsafeMap.size() + " entries (expected 10,000)");
    }

    @Test
    void concurrentHashMapNeverLosesEntries() throws InterruptedException {
        ConcurrentHashMap<String, Integer> safeMap = new ConcurrentHashMap<>();
        int threads = 10;
        int entriesPerThread = 1000;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch latch = new CountDownLatch(threads);

        for (int i = 0; i < threads; i++) {
            final int id = i;
            executor.submit(() -> {
                try {
                    for (int j = 0; j < entriesPerThread; j++) {
                        safeMap.put("t" + id + "-k" + j, j);
                    }
                } finally {
                    latch.countDown();
                }
            });
        }

        latch.await();
        executor.shutdown();

        assertThat(safeMap.size())
                .as("ConcurrentHashMap: all 10,000 entries present")
                .isEqualTo(10_000);
    }

    @Test
    void mergeIsAtomicIncrement() throws InterruptedException {
        ConcurrentHashMap<String, Integer> map = new ConcurrentHashMap<>();
        int threads = 100;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch latch = new CountDownLatch(threads);
        ConcurrentMapExample example = new ConcurrentMapExample();

        for (int i = 0; i < threads; i++) {
            executor.submit(() -> {
                try {
                    for (int j = 0; j < 1000; j++) {
                        example.mergeIncrement(map, "counter");
                    }
                } finally {
                    latch.countDown();
                }
            });
        }

        latch.await();
        executor.shutdown();

        assertThat(map.get("counter"))
                .as("merge() is atomic — all 100,000 increments counted")
                .isEqualTo(100_000);
    }

    @Test
    void concurrentMapVsSynchronizedMapPerformance() throws InterruptedException {
        int threads = 10;
        int operations = 100_000;

        Map<String, Integer> syncMap = Collections.synchronizedMap(new HashMap<>());
        long syncTime = benchmark(syncMap, threads, operations);

        ConcurrentHashMap<String, Integer> concMap = new ConcurrentHashMap<>();
        long concTime = benchmark(concMap, threads, operations);

        Hashtable<String, Integer> ht = new Hashtable<>();
        long htTime = benchmark(ht, threads, operations);

        System.out.println("synchronizedMap:   " + syncTime + "ms");
        System.out.println("Hashtable:         " + htTime + "ms");
        System.out.println("ConcurrentHashMap: " + concTime + "ms");

        assertThat(concTime)
                .as("ConcurrentHashMap is faster than synchronizedMap")
                .isLessThan(syncTime);
    }

    private long benchmark(Map<String, Integer> map, int threads, int ops) throws InterruptedException {
        ExecutorService exec = Executors.newFixedThreadPool(threads);
        CountDownLatch latch = new CountDownLatch(threads);
        long start = System.currentTimeMillis();

        for (int i = 0; i < threads; i++) {
            final int id = i;
            exec.submit(() -> {
                try {
                    for (int j = 0; j < ops; j++) {
                        map.put("k-" + id + "-" + j, j);
                        map.get("k-" + id + "-" + j);
                    }
                } finally {
                    latch.countDown();
                }
            });
        }

        latch.await();
        exec.shutdown();
        return System.currentTimeMillis() - start;
    }
}
```

---

## Solution 8: ThreadLocal — No Lock Because Nothing Is Shared

The most radical solution: instead of protecting shared data, **don't share it**. Each thread gets its own copy.

```java
package com.art.examples.threadlocal;

import java.text.SimpleDateFormat;
import java.util.Date;

public class ThreadLocalExample {

    // WRONG: SimpleDateFormat is NOT thread-safe
    // Sharing = corrupted output, NumberFormatException
    // private static final SimpleDateFormat SHARED = new SimpleDateFormat("yyyy-MM-dd");

    // RIGHT: each thread gets its own instance — no synchronization needed
    private static final ThreadLocal<SimpleDateFormat> DATE_FORMAT =
            ThreadLocal.withInitial(() -> new SimpleDateFormat("yyyy-MM-dd"));

    private static final ThreadLocal<String> REQUEST_CONTEXT = new ThreadLocal<>();

    public static String formatDate(Date date) {
        return DATE_FORMAT.get().format(date);
    }

    public static void setContext(String context) {
        REQUEST_CONTEXT.set(context);
    }

    public static String getContext() {
        return REQUEST_CONTEXT.get();
    }

    // CRITICAL: always call remove() in thread pools
    // Thread pool reuses threads — value survives across requests
    // → memory leak + data leak (next request sees previous request's data)
    public static void clearContext() {
        REQUEST_CONTEXT.remove();
    }
}
```

```java
package com.art.examples.threadlocal;

import org.junit.jupiter.api.Test;
import java.util.Date;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.assertThat;

class ThreadLocalExampleTest {

    @Test
    void eachThreadHasItsOwnContext() throws InterruptedException {
        int threadCount = 5;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch latch = new CountDownLatch(threadCount);
        String[] results = new String[threadCount];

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

        for (int i = 0; i < threadCount; i++) {
            assertThat(results[i])
                    .as("Thread " + i + " got its own context — no cross-contamination")
                    .isEqualTo("request-" + i);
        }
    }

    // Proves: without cleanup, data leaks between requests in thread pool
    @Test
    void threadPoolLeakWithoutCleanup() throws InterruptedException {
        ExecutorService pool = Executors.newFixedThreadPool(1); // 1 thread, reused

        // Request 1: sets context, FORGETS to clean up
        CountDownLatch req1 = new CountDownLatch(1);
        pool.submit(() -> {
            ThreadLocalExample.setContext("secret-token-12345");
            req1.countDown();
            // forgot clearContext()!
        });
        req1.await();

        // Request 2: runs on the SAME thread — sees Request 1's data
        CountDownLatch req2 = new CountDownLatch(1);
        String[] leaked = new String[1];
        pool.submit(() -> {
            leaked[0] = ThreadLocalExample.getContext(); // should be null...
            ThreadLocalExample.clearContext();
            req2.countDown();
        });
        req2.await();
        pool.shutdown();

        assertThat(leaked[0])
                .as("Request 2 sees Request 1's data — ThreadLocal leak!")
                .isEqualTo("secret-token-12345");
    }
}
```

---

## Solution 9: Parallel Streams — Hidden Concurrency Traps

```java
package com.art.examples.streams;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

public class StreamConcurrencyExample {

    // WRONG: parallel stream + non-thread-safe collection = data loss or crash
    public List<Integer> unsafeParallelCollect() {
        List<Integer> result = new ArrayList<>();
        IntStream.range(0, 10_000)
                .parallel()
                .forEach(result::add); // ArrayList.add() is NOT thread-safe
        return result;
    }

    // RIGHT: Collectors create thread-local accumulators and merge safely
    public List<Integer> safeParallelCollect() {
        return IntStream.range(0, 10_000)
                .parallel()
                .boxed()
                .collect(Collectors.toList());
    }

    // RIGHT: toList() — always safe, returns unmodifiable list
    public List<Integer> safeToList() {
        return IntStream.range(0, 10_000)
                .parallel()
                .boxed()
                .toList();
    }
}
```

```java
package com.art.examples.streams;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Objects;
import static org.assertj.core.api.Assertions.assertThat;

class StreamConcurrencyExampleTest {

    @Test
    void unsafeParallelStreamCorruptsData() {
        StreamConcurrencyExample example = new StreamConcurrencyExample();
        int failures = 0;

        for (int attempt = 0; attempt < 10; attempt++) {
            try {
                List<Integer> result = example.unsafeParallelCollect();
                if (result.size() != 10_000) failures++;
                if (result.stream().anyMatch(Objects::isNull)) failures++; // null gaps
            } catch (ArrayIndexOutOfBoundsException e) {
                failures++; // ArrayList internal array overflow
            }
        }

        System.out.println("Unsafe parallel collect: " + failures + "/10 runs corrupted");
    }

    @Test
    void safeCollectorsNeverCorruptData() {
        StreamConcurrencyExample example = new StreamConcurrencyExample();

        for (int attempt = 0; attempt < 10; attempt++) {
            List<Integer> result = example.safeParallelCollect();
            assertThat(result.size())
                    .as("Collectors.toList() handles parallel streams — always safe")
                    .isEqualTo(10_000);
        }
    }

    @Test
    void toListAlwaysSafe() {
        StreamConcurrencyExample example = new StreamConcurrencyExample();

        List<Integer> result = example.safeToList();
        assertThat(result.size()).isEqualTo(10_000);
    }
}
```

### Parallel Streams Cheat Sheet

| Operation | Safe? | Why |
|---|---|---|
| `.collect(Collectors.toList())` | Yes | Thread-local accumulators + combiner |
| `.toList()` | Yes | Unmodifiable, internally safe |
| `.forEach(arrayList::add)` | **NO** | ArrayList is not thread-safe |
| `.reduce()` | Yes | If accumulator is stateless |
| Modifying source during stream | **NO** | Even with concurrent collections |

---

## The Decision Tree

```
Thread competing for shared resource?
│
├── Can each thread have its own copy?
│   └── YES → ThreadLocal
│
├── Is it a simple counter or flag?
│   └── YES → AtomicInteger / AtomicLong / AtomicBoolean
│             High contention? → LongAdder
│
├── Is it a collection?
│   └── YES ─┬── Map (unsorted)  → ConcurrentHashMap
│            ├── Map (sorted)    → ConcurrentSkipListMap
│            ├── Set (unsorted)  → ConcurrentHashMap.newKeySet()
│            ├── Set (sorted)    → ConcurrentSkipListSet
│            └── Queue           → ConcurrentLinkedQueue / BlockingQueue
│
├── Many readers, few writers?
│   └── YES → ReadWriteLock
│
├── Need N concurrent threads (not just 1)?
│   └── YES → Semaphore
│
├── Need timeout / tryLock?
│   └── YES → ReentrantLock
│
└── Simple mutual exclusion?
    └── synchronized (+ consistent lock ordering if multiple locks)
```

### Rules

1. **The best lock is no lock.** Avoid shared mutable state entirely.
2. **Start from the top.** ThreadLocal and atomics solve more than you think.
3. **Lock data, not code.** Use `synchronized(specificObject)`, not `synchronized` methods.
4. **Always release in `finally`.** A forgotten unlock is a guaranteed production incident.
5. **Consistent lock ordering.** Multiple locks? Always same order. Document it.
6. **Prefer `tryLock` over `lock`.** Timeout > infinite wait.
7. **`ConcurrentHashMap` over `synchronizedMap`. Always.**
8. **Never use `Hashtable` or `Vector`.** They are legacy.

---

*Next article: taking locks beyond a single JVM — distributed locking with database semaphores for microservice architectures.*

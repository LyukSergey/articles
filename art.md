# Java Concurrency Series — LinkedIn Articles

---

# Article 1: That Time synchronized Took Down Our Payment Service

We had an incident at 2 AM. The payment service stopped responding. No errors in the logs. No exceptions. CPU at 3%. Memory fine. The service was alive — it just wasn't doing anything.

Thread dump showed 47 threads in BLOCKED state, all waiting on one object monitor.

The root cause? A developer (it was me) put `synchronized` on a method that had no business being synchronized.

---

Here's a simplified version of what happened.

We had a service processing payments. Two methods — one to charge the customer (slow, calls external API), one to check the processing status (fast, reads from memory).

```java
public class PaymentProcessor {

    private PaymentStatus lastStatus = PaymentStatus.IDLE;

    public synchronized PaymentResult charge(String orderId, BigDecimal amount) {
        lastStatus = PaymentStatus.PROCESSING;
        PaymentResult result = paymentGateway.charge(orderId, amount); // 200-500ms
        lastStatus = result.isSuccess() ? PaymentStatus.COMPLETED : PaymentStatus.FAILED;
        return result;
    }

    public synchronized PaymentStatus getStatus() {
        return lastStatus; // one line. should take 0ms.
    }
}
```

Both methods `synchronized`. Both lock on `this`. That's one lock for the entire instance.

When `charge()` takes 500ms calling the payment gateway — every call to `getStatus()` waits 500ms for a one-line return statement. Under load, with 50 threads calling `charge()` simultaneously, `getStatus()` was backed up behind 50 × 500ms of work. The health check endpoint called `getStatus()`. Load balancer saw timeouts. Killed the instance. Restarted it. Same thing happened again. 2 AM pager goes off.

**The fix took 4 lines:**

```java
public class PaymentProcessor {

    private volatile PaymentStatus lastStatus = PaymentStatus.IDLE;
    private final Object chargeLock = new Object();

    public PaymentResult charge(String orderId, BigDecimal amount) {
        synchronized (chargeLock) {
            lastStatus = PaymentStatus.PROCESSING;
            PaymentResult result = paymentGateway.charge(orderId, amount);
            lastStatus = result.isSuccess() ? PaymentStatus.COMPLETED : PaymentStatus.FAILED;
            return result;
        }
    }

    public PaymentStatus getStatus() {
        return lastStatus; // no lock. volatile guarantees visibility.
    }
}
```

Two changes:
1. `getStatus()` no longer synchronized — it doesn't need a lock, `volatile` guarantees the read sees the latest write
2. `charge()` uses a dedicated lock object — even if we add more synchronized methods later, they won't accidentally share this lock

**How I proved it before pushing the fix**

This is the test I wrote at 3 AM to make sure I wasn't hallucinating:

```java
@Test
void getStatusBlockedByCharge() throws InterruptedException {
    PaymentProcessor processor = new PaymentProcessor();

    // Step 1: getStatus() alone — baseline
    long start1 = System.currentTimeMillis();
    processor.getStatus();
    long baseline = System.currentTimeMillis() - start1;

    // Step 2: getStatus() while charge() holds the lock
    CountDownLatch chargeStarted = new CountDownLatch(1);
    CountDownLatch statusDone = new CountDownLatch(1);
    long[] blockedTime = new long[1];

    new Thread(() -> {
        chargeStarted.countDown();
        processor.charge("order-1", new BigDecimal("99.99"));
    }).start();

    chargeStarted.await();
    Thread.sleep(50);

    long start2 = System.currentTimeMillis();
    new Thread(() -> {
        processor.getStatus();
        blockedTime[0] = System.currentTimeMillis() - start2;
        statusDone.countDown();
    }).start();

    statusDone.await();

    System.out.println("Baseline:  " + baseline + "ms");
    System.out.println("Blocked:   " + blockedTime[0] + "ms");
    // Baseline: 0ms
    // Blocked:  247ms — a one-line method waited a quarter second
}
```

That 247ms on a one-line method was the entire incident.

**What I learned**

`synchronized` doesn't lock a method. It locks an **object**. Every `synchronized` instance method in the same class locks on `this` — the same object. They all block each other, even if they touch completely different data.

| What you write | What gets locked | Who's blocked |
|---|---|---|
| `synchronized void method()` | `this` | Every other `synchronized` method on this instance |
| `static synchronized void method()` | `ClassName.class` | Every static `synchronized` method, JVM-wide |
| `synchronized(lockObj)` | `lockObj` | Only code that locks on the same `lockObj` |

The third option is the only one that gives you control. The first two are convenience shortcuts that become traps in any non-trivial system.

**The rule I follow now:**

Never `synchronized` on a method. Always `synchronized(explicitLockObject)`. Name the lock after what it protects. If you can't name it — you probably don't know what you're locking, and that's a bug waiting to happen.

```java
private final Object balanceLock = new Object();      // protects balance
private final Object transactionLock = new Object();   // protects transaction log
// Reading the code, you KNOW what each lock does.
// You know they're independent. You know they don't block each other.
```

---

*This cost us a 2 AM incident, a postmortem, and a lot of coffee. Next week I'll write about the thing that scares me more than synchronized — the deadlock that doesn't crash, doesn't log, and doesn't show up in monitoring.*

---
---

# Article 2: The Deadlock That Doesn't Crash

The scariest production issues aren't the ones that throw exceptions. Those are easy — you see a stack trace, you fix the bug, you go home.

The scary ones are when nothing happens. No error. No crash. No log. The application is running, CPU is fine, memory is fine, and your users are staring at a loading spinner that will never stop.

That's a deadlock.

---

I've caused three deadlocks in production over my career. Not proud of it, but every Java developer who works with concurrency long enough will hit one. The difference between a junior and a senior is how fast you recognize it and how you make sure it never happens again.

**The simplest deadlock you'll ever see**

Two bank accounts. Two simultaneous transfers in opposite directions.

```java
public class TransferService {

    public void transfer(Account from, Account to, BigDecimal amount) {
        synchronized (from) {
            // validate, log, audit...
            Thread.sleep(50); // simulate work
            synchronized (to) {
                from.debit(amount);
                to.credit(amount);
            }
        }
    }
}
```

Looks reasonable. Lock the source account, then lock the destination, do the transfer. What could go wrong?

```
12:00:00.001  User A transfers $100 from Account 1 → Account 2
12:00:00.001  User B transfers $50  from Account 2 → Account 1

Thread A: lock Account 1 ✓ → sleep → lock Account 2? → Account 2 is locked by Thread B → WAIT
Thread B: lock Account 2 ✓ → sleep → lock Account 1? → Account 1 is locked by Thread A → WAIT

Both threads wait for each other. Forever. No timeout. No exception. No log line.
```

**How I proved it to the team**

Nobody believed me when I said "this code has a deadlock." It had been in production for months. "It works fine."

I wrote this test:

```java
@Test
void thisCodeHasADeadlock() throws InterruptedException {
    TransferService service = new TransferService();
    Account acc1 = new Account(1000);
    Account acc2 = new Account(1000);

    CountDownLatch bothReady = new CountDownLatch(2);
    CountDownLatch done = new CountDownLatch(2);

    Thread t1 = new Thread(() -> {
        bothReady.countDown();
        try { bothReady.await(); } catch (InterruptedException e) { return; }
        service.transfer(acc1, acc2, new BigDecimal("100")); // Account 1 → 2
        done.countDown();
    });

    Thread t2 = new Thread(() -> {
        bothReady.countDown();
        try { bothReady.await(); } catch (InterruptedException e) { return; }
        service.transfer(acc2, acc1, new BigDecimal("50")); // Account 2 → 1
        done.countDown();
    });

    t1.start();
    t2.start();

    // If no deadlock, both threads finish in < 1 second
    boolean finished = done.await(3, TimeUnit.SECONDS);

    if (!finished) {
        t1.interrupt();
        t2.interrupt();
    }

    assertThat(finished)
            .as("Both threads should complete, but they deadlocked")
            .isFalse();
}
```

The `CountDownLatch(2)` with `await()` is important — it's a "starting gun." Both threads prepare themselves, count down, then both `await()` until the count reaches zero. This guarantees they start at the exact same moment, which is what you need to reliably trigger a deadlock in a test.

The test fails every single time. Both threads freeze. `done.await(3, SECONDS)` times out. That's your proof — take it to the code review.

**The theory behind it**

Four conditions must ALL be true for a deadlock to occur. These are called the Coffman conditions, and they've been known since 1971:

1. **Mutual exclusion** — the resource can only be held by one thread
2. **Hold and wait** — a thread holds one resource while waiting for another
3. **No preemption** — you can't force a thread to give up its lock
4. **Circular wait** — Thread A waits for B, Thread B waits for A

Break ANY ONE of these and deadlock becomes physically impossible. That gives you multiple attack vectors.

**Fix 1: Break circular wait — consistent lock ordering**

The deadlock happened because Thread A locked accounts in order (1, 2) and Thread B locked them in order (2, 1). Different order = circular wait = deadlock.

The fix: always lock in the same order, regardless of transfer direction. Use the account ID as the ordering key:

```java
public void transfer(Account from, Account to, BigDecimal amount) {
    // Always lock lower ID first — CONSISTENT ORDER, no circular wait possible
    Account first = from.getId() < to.getId() ? from : to;
    Account second = from.getId() < to.getId() ? to : from;

    synchronized (first) {
        synchronized (second) {
            from.debit(amount);
            to.credit(amount);
        }
    }
}
```

Now Thread A and Thread B both lock Account 1 first, then Account 2. One gets it, the other waits. No cycle. No deadlock.

This is the fix I use 90% of the time. It's simple, it's deterministic, and it works.

**Fix 2: Break "no preemption" — tryLock with timeout**

Sometimes you can't enforce a global ordering. Maybe the locks come from different systems, or the ordering isn't natural. In that case, use `ReentrantLock.tryLock()` — the thread GIVES UP after a timeout instead of waiting forever.

```java
private final ReentrantLock lockA = new ReentrantLock();
private final ReentrantLock lockB = new ReentrantLock();

public boolean transfer(BigDecimal amount) throws InterruptedException {
    if (lockA.tryLock(200, TimeUnit.MILLISECONDS)) {
        try {
            if (lockB.tryLock(200, TimeUnit.MILLISECONDS)) {
                try {
                    // do the transfer
                    return true;
                } finally { lockB.unlock(); }
            }
        } finally { lockA.unlock(); }
    }
    return false; // couldn't get both locks — caller retries or reports failure
}
```

Even with opposite lock ordering — no deadlock. The losing thread releases and tries again. You trade a deadlock for a retry, which is a trade I'll make every time.

**Fix 3: Break mutual exclusion — don't lock at all**

The best lock is the one you don't need. If your "shared resource" is a counter — use `AtomicInteger`. If it's a map — use `ConcurrentHashMap`. If each thread can have its own copy — use `ThreadLocal`.

I'll write about each of these in the coming weeks. But the point is: before reaching for `synchronized`, ask yourself if you actually need mutual exclusion, or if there's a data structure that handles concurrency for you.

**How to detect deadlocks in production**

When you suspect a deadlock, take a thread dump:

```bash
jstack <pid>
```

If there's a deadlock, jstack will literally tell you:

```
Found one Java-level deadlock:
=============================
"Thread-1":
  waiting to lock monitor 0x00007f8b3c002a58 (locked by "Thread-2")
"Thread-2":
  waiting to lock monitor 0x00007f8b3c002b68 (locked by "Thread-1")
```

No ambiguity. The JVM tells you exactly which threads are deadlocked and which monitors they're waiting for.

**My checklist after every deadlock incident:**

1. Document the lock ordering in a comment — if it's not written down, someone will break it
2. Add a test like the one above — deadlocks are reproducible, the test should prove it
3. Consider if locks are necessary at all — half the deadlocks I've seen were on code that could have used ConcurrentHashMap or AtomicInteger
4. Set up thread dump monitoring — if any thread is BLOCKED for > 30 seconds, alert

---

*Deadlocks don't crash your app — that's what makes them dangerous. They look like "the service is slow" until someone takes a thread dump and realizes nothing is moving.*

*Next week: the day HashMap silently lost 653 customer records and how I proved it with a 20-line test.*

---
---

# Article 3: The Day HashMap Lost 653 Records

I once spent two days debugging why our report was showing incorrect numbers. The data in the database was fine. The SQL query was correct. The mapping logic was right.

The bug was a `HashMap` being populated by 10 threads simultaneously.

No exception was ever thrown. No error was ever logged. The HashMap just... didn't have all the data. Every time you ran the report, you got a slightly different number. 9,347 instead of 10,000. Then 9,891. Then 9,724.

The worst kind of bug — the one that looks like it's working.

---

**The 20-line test that proved it**

```java
@Test
void hashMapSilentlyLosesData() throws InterruptedException {
    Map<String, Integer> map = new HashMap<>();
    int threads = 10;
    int entriesPerThread = 1000;
    ExecutorService executor = Executors.newFixedThreadPool(threads);
    CountDownLatch latch = new CountDownLatch(threads);

    for (int i = 0; i < threads; i++) {
        final int id = i;
        executor.submit(() -> {
            try {
                for (int j = 0; j < entriesPerThread; j++) {
                    map.put("t" + id + "-k" + j, j);
                }
            } finally { latch.countDown(); }
        });
    }

    latch.await();
    executor.shutdown();

    System.out.println("Expected: " + (threads * entriesPerThread));
    System.out.println("Actual:   " + map.size());
}
```

Run it 10 times. You'll get 10 different numbers. Sometimes you'll get an `ArrayIndexOutOfBoundsException`. Sometimes you'll get the correct answer — and that's the most dangerous outcome, because it convinces you the code is fine.

**Why this happens**

HashMap's `put()` is not one operation. It's several:

1. Compute the hash
2. Find the right bucket
3. Walk the bucket's linked list (or tree)
4. Check if the key already exists
5. If the internal array is too full, **resize** it — allocate new array, rehash everything
6. Insert the new entry

Two threads executing step 5 simultaneously = one thread's entries vanish during the resize. Two threads executing step 6 on the same bucket = one overwrites the other.

In Java 7, concurrent resize could create a **circular linked list** in a bucket — causing `get()` to loop forever. CPU goes to 100%. The only fix was killing the process.

Java 8+ replaced the linked list with a tree for large buckets, which eliminated the infinite loop. But it didn't fix the data loss. HashMap was never designed to be thread-safe, and no version of Java will change that.

**"So I'll just use synchronizedMap"**

```java
Map<String, Integer> safe = Collections.synchronizedMap(new HashMap<>());
```

Yes, this fixes the correctness issue. No, this is not what you should use.

`synchronizedMap` wraps every method with `synchronized(mutex)`. One global lock. One thread reads — every other thread waits. Ten threads doing `get()` at the same time? Nine of them are blocked, even though reads don't conflict with each other.

This is the same problem as `synchronized` on a method (Article 1) — you're using a sledgehammer where you need a scalpel.

And there's a trap that most developers miss. This is NOT safe:

```java
Map<String, Integer> map = Collections.synchronizedMap(new HashMap<>());

// STILL a race condition — two operations, two separate locks
if (!map.containsKey("key")) {     // Thread A: not present (lock acquired, released)
    map.put("key", 1);              // Thread B: also not present (lock acquired between A's calls)
}                                   // Both threads put. One value overwritten.
```

Each individual call is thread-safe. But the gap between `containsKey()` and `put()` is not. The lock is released between the two calls. Another thread can sneak in.

**What about Hashtable?**

Same thing, different packaging. Every method is `synchronized`. Global lock. Reads block reads.

I ran a benchmark with 5 scenarios. Hashtable actually won in one of them — when every thread wrote unique keys with minimal contention. But in every realistic scenario (shared keys, read-heavy workloads, atomic compound operations), `ConcurrentHashMap` destroyed it.

```
Scenario                          Hashtable    ConcurrentHashMap
─────────────────────────────────────────────────────────────────
Unique keys, low contention       385ms        522ms ← HT wins here
Shared keys, high contention      1,240ms      380ms
95% reads / 5% writes             890ms        210ms
100% reads                        720ms        95ms
Atomic merge()                    1,450ms      490ms
```

One scenario out of five, and it's the scenario that almost never exists in real applications.

**ConcurrentHashMap — what makes it different**

It doesn't use a global lock. In Java 8+, it uses:

- **Per-bucket locking** for writes — only the specific bucket being modified is locked. 16 threads writing to 16 different buckets = zero contention.
- **Lock-free reads** — `get()` uses volatile reads. No lock acquired, ever. 100 threads reading simultaneously = zero blocking.
- **CAS for insertion** — simple inserts use Compare-And-Swap at the CPU level. No lock at all.

And it has atomic compound operations built in:

```java
ConcurrentHashMap<String, Integer> map = new ConcurrentHashMap<>();

// Atomic "get or create" — exactly ONE value created per key
map.computeIfAbsent("counter", k -> new AtomicInteger(0));

// Atomic "read, modify, write" — no lost updates
map.merge("counter", 1, Integer::sum);

// Atomic "update if present"
map.computeIfPresent("counter", (k, v) -> v + 1);
```

No external synchronization needed. No race conditions. No data loss.

**The rule I enforce in code reviews:**

If a `Map` is accessed by more than one thread — it's `ConcurrentHashMap`. I don't care if contention is "low." I don't care if it's "mostly reads." `HashMap` under concurrency is a data loss bug that passes unit tests and fails in production at 2 AM under peak load. I've been there. Use `ConcurrentHashMap`.

Same applies to Sets: `HashSet` → `ConcurrentHashMap.newKeySet()`. TreeMap → `ConcurrentSkipListMap`. TreeSet → `ConcurrentSkipListSet`.

---

*The 653 lost records took 2 days to debug. The fix was changing one import. That's the kind of ratio that keeps me up at night — maximum damage, minimum code.*

*Next week: 100 threads, 10 million increments, and why `counter++` is a lie.*

---
---

# Article 4: counter++ Is a Lie

I've reviewed hundreds of code changes that look like this:

```java
private int requestCount = 0;

public void handleRequest(Request request) {
    requestCount++;
    processRequest(request);
}
```

And every time, I leave the same comment: "This counter will lose data under concurrency."

And every time, the response is: "It's just a counter. It doesn't need to be exact."

Except it does. Because somewhere downstream, a dashboard shows this number. Or an alert fires based on it. Or a billing system charges based on it. And "off by 12%" is not "just a counter" anymore.

---

**Why counter++ is three operations, not one**

```java
requestCount++;

// What the CPU actually does:
// 1. READ  requestCount from memory → register (value: 5)
// 2. ADD   1 in the register         (value: 6)
// 3. WRITE 6 back to memory

// Between step 1 and step 3, another thread can:
// Thread A: READ 5
// Thread B: READ 5 (same value — A hasn't written yet)
// Thread A: WRITE 6
// Thread B: WRITE 6 (overwrites A's result)
// Two increments happened. Value went up by 1. One update lost.
```

This isn't theoretical. Here's the test:

```java
@Test
void counterPlusPlusLosesUpdates() throws InterruptedException {
    int[] counter = {0};
    int threads = 100;
    int perThread = 100_000;
    ExecutorService exec = Executors.newFixedThreadPool(10);
    CountDownLatch done = new CountDownLatch(threads);

    for (int i = 0; i < threads; i++) {
        exec.submit(() -> {
            try {
                for (int j = 0; j < perThread; j++) counter[0]++;
            } finally { done.countDown(); }
        });
    }

    done.await();
    exec.shutdown();
    System.out.println("Expected:  10,000,000");
    System.out.println("Actual:    " + counter[0]);
    // Actual: 8,734,219 — lost 1.27 million increments
}
```

1.27 million lost updates. No exception. No warning. The code runs, the tests pass (if you test single-threaded), and the number is wrong.

**"Just slap synchronized on it"**

```java
public synchronized void handleRequest(Request request) {
    requestCount++;
    processRequest(request);
}
```

This works. But it also means only one thread handles requests at a time. If `processRequest()` takes 50ms, your throughput just dropped to 20 requests/second. For a counter.

Even if you narrow the scope:

```java
public void handleRequest(Request request) {
    synchronized (this) { requestCount++; }
    processRequest(request);
}
```

You're still acquiring and releasing an OS-level mutex for a single increment. Under contention, that means context switches — the thread parks, the OS schedules something else, then wakes it up. All for `x = x + 1`.

**The right tool: AtomicInteger**

```java
private final AtomicInteger requestCount = new AtomicInteger(0);

public void handleRequest(Request request) {
    requestCount.incrementAndGet();
    processRequest(request);
}
```

`incrementAndGet()` is a single CPU instruction — Compare-And-Swap (CAS). It doesn't use a lock. It doesn't park threads. It doesn't involve the OS at all.

Here's what happens at the hardware level:

```
Thread wants to increment from 5 to 6:
1. Read current value: 5
2. Compute new value: 6
3. CPU instruction (CMPXCHG): "If the memory location still contains 5, write 6"
   → Still 5? Write 6. Done.
   → Changed to 7 by another thread? Don't write. Go back to step 1.

Step 1 again: Read 7. Compute 8. CAS: "If still 7, write 8." Success.
```

No thread ever blocks. Failed threads retry immediately — not after a context switch, not after waiting in a queue. Just read, compute, try again. Under low contention, it succeeds on the first try. Under moderate contention, it takes 2-3 attempts. Each attempt is nanoseconds, not microseconds.

**When AtomicInteger isn't enough: LongAdder**

Under extreme contention — 20+ threads all incrementing the same counter millions of times — even CAS becomes a bottleneck. Too many threads are retrying at the same memory location.

`LongAdder` solves this by spreading the contention across multiple cells:

```
AtomicLong:  Thread 1 ──→ [counter] ←── Thread 2
             Thread 3 ──→ [counter] ←── Thread 4
             All 4 threads CAS on the SAME memory location. Retries.

LongAdder:   Thread 1 → [cell 1]  +  Thread 2 → [cell 2]
             Thread 3 → [cell 3]  +  Thread 4 → [cell 4]
             sum() = cell1 + cell2 + cell3 + cell4
             No contention between threads.
```

The tradeoff: `sum()` is slightly expensive because it reads all cells. So LongAdder is optimal for counters that are **written frequently and read rarely** — metrics, stats, event counters.

```java
private final LongAdder eventCounter = new LongAdder();

eventCounter.increment();  // near-zero contention
eventCounter.sum();        // read when needed (dashboard refresh, periodic export)
```

**Beyond counters: AtomicReference and CAS for objects**

CAS isn't just for numbers. `AtomicReference` does the same thing for object references.

Real use case — leader election without a lock:

```java
private final AtomicReference<String> leader = new AtomicReference<>("none");

// Two threads try to become leader simultaneously
boolean a = leader.compareAndSet("none", "server-A"); // true — won
boolean b = leader.compareAndSet("none", "server-B"); // false — "none" is gone
// Exactly one winner. No lock. No race condition.
```

I've used this pattern for config hot-reloading (swap the current config atomically), circuit breaker state machines (CLOSED → OPEN → HALF_OPEN), and one-time initialization flags.

**The decision I make in code reviews:**

Is it a counter, a flag, or a simple numeric accumulator? → Atomic class. No `synchronized`. No discussion.

| What | Use |
|---|---|
| Counter (general purpose) | `AtomicInteger` / `AtomicLong` |
| Counter (high contention, metrics) | `LongAdder` |
| Boolean flag, one-time init | `AtomicBoolean` |
| Object swap (config, state) | `AtomicReference` |
| Counter in a Map | `ConcurrentHashMap` + `merge()` or `AtomicInteger` value |

The default should be "no lock." Locks are for when you have complex multi-step operations that can't be expressed as a single atomic operation. A counter is not that.

---

*1.27 million lost increments from a single `++`. The fix is one import and one type change. There is no excuse to get this wrong in 2024.*

*Next week: the one-line change that tripled our API throughput — and why synchronized was the bottleneck nobody suspected.*

---
---

# Article 5: We Tripled API Throughput by Removing synchronized

Our payment service talked to a third-party payment gateway. The gateway could handle 10 concurrent connections. Our service was using 1.

Not because of any configuration. Not because of a pool limit. Because someone wrote `synchronized` on the HTTP call method, and nobody questioned it for 8 months.

---

The original code:

```java
@Service
public class PaymentGatewayClient {

    public synchronized PaymentResponse charge(ChargeRequest request) {
        return restTemplate.postForObject(gatewayUrl + "/charge", request, PaymentResponse.class);
    }
}
```

The reasoning was probably: "This calls an external service. We should protect it." Protect from what? It's a stateless HTTP call. There's nothing to protect. But the `synchronized` was there, and `synchronized` means one thread at a time.

Each HTTP call took 100-200ms. Under load, we had 30 threads queued up behind one `synchronized` method. 30 × 150ms = 4.5 seconds of wait time. For a stateless HTTP call.

**The realization**

The payment gateway's documentation said: "Rate limit: 10 concurrent requests per client."

We weren't at risk of exceeding 10. We were at 1. The `synchronized` keyword was doing rate limiting for us — just not the rate limiting we wanted.

**The fix: Semaphore**

```java
@Service
public class PaymentGatewayClient {

    private final Semaphore semaphore = new Semaphore(5); // conservative: 5 of 10 allowed

    public PaymentResponse charge(ChargeRequest request) throws InterruptedException {
        if (semaphore.tryAcquire(5, TimeUnit.SECONDS)) {
            try {
                return restTemplate.postForObject(gatewayUrl + "/charge", request, PaymentResponse.class);
            } finally {
                semaphore.release();
            }
        }
        throw new PaymentTimeoutException("Gateway overloaded, could not acquire permit");
    }
}
```

`synchronized` = a door. One person at a time.

`Semaphore(5)` = a parking lot with 5 spots. Five cars at a time. When one leaves, the next enters.

```
Before (synchronized):
Thread 1: ██████████ (150ms)
Thread 2:           ██████████
Thread 3:                     ██████████
Thread 4:                               ██████████
Thread 5:                                         ██████████
Thread 6:                                                   ██████████
Total: ~900ms for 6 requests

After (Semaphore(3)):
Thread 1: ██████████ (150ms)
Thread 2: ██████████
Thread 3: ██████████
Thread 4:           ██████████
Thread 5:           ██████████
Thread 6:           ██████████
Total: ~300ms for 6 requests — 3x faster
```

We set permits to 5 (not 10) to leave headroom for spikes. In practice, average concurrency sat around 3-4 during peak hours. Throughput tripled. Latency p99 dropped from 4.2s to 800ms.

**The thing about Semaphore that bites everyone once**

```java
semaphore.acquire();
processRequest(); // throws NullPointerException
semaphore.release(); // never executes. permit gone forever.
```

After enough exceptions, all permits are leaked. New threads wait forever. The service "hangs" — alive, healthy according to metrics, but processing nothing. Sound familiar? (See Article 1.)

This is why `finally` is non-negotiable:

```java
semaphore.acquire();
try {
    processRequest();
} finally {
    semaphore.release(); // guaranteed. even on exception. even on OutOfMemoryError.
}
```

I've seen this bug in production code from three different companies. It's always the same: someone acquires a permit, does work, releases the permit — in a straight line, no try/finally. It works for months. Then one edge case throws an exception in the middle, and the service slowly dies as permits leak one by one.

**When to use what**

After five articles, the pattern should be clear:

The question isn't "should I use synchronized?" The question is "how many threads can safely access this resource simultaneously?"

- **Exactly 1** → `synchronized` (simple cases) or `ReentrantLock` (need timeout/fairness)
- **Exactly N** → `Semaphore(N)`
- **Unlimited readers, 1 writer** → `ReadWriteLock`
- **It's a counter** → `AtomicInteger` (no lock at all)
- **It's a map** → `ConcurrentHashMap` (no lock at all)
- **Each thread needs its own copy** → `ThreadLocal` (no lock at all)

Three of those six options don't involve locks. Start there.

---

*8 months of 1-thread-at-a-time on a service that could handle 10. The fix was `new Semaphore(5)`. I think about this every time I see `synchronized` on a method that makes network calls.*

*Next week: the day .parallel() silently ate 3,000 records from our batch job.*

---
---

# Article 6: .parallel() Ate 3,000 Records

This one still makes me uncomfortable.

We had a batch job that processed customer records. 10,000 records per run. Someone added `.parallel()` to "make it faster." The job ran successfully. No errors. Processed in half the time.

Except it only processed ~7,000 records. The other 3,000 just... weren't there. No exception. No log. The stream processed them, the results never made it to the output list.

It took us a week to notice because the downstream system didn't validate completeness. It just consumed whatever it got.

---

**The bug in one line**

```java
List<ProcessedRecord> results = new ArrayList<>();

records.stream()
       .parallel()
       .map(this::processRecord)
       .forEach(results::add);  // THIS LINE
```

`ArrayList.add()` is not thread-safe. `.parallel()` runs `forEach` across multiple threads. Multiple threads calling `add()` on the same `ArrayList` at the same time.

What happens internally:
1. Thread A reads the current size: 5,000
2. Thread B reads the current size: 5,000 (same value)
3. Thread A writes to index 5,000, increments size to 5,001
4. Thread B writes to index 5,000 (SAME INDEX), increments size to 5,001
5. Thread A's record is overwritten. Lost forever.

And sometimes, when the internal array needs to resize, both threads trigger the resize simultaneously. One thread's array reference becomes stale. Records written to the old array vanish when the new array takes over. That's where the big losses come from.

**The 10-line proof**

```java
@Test
void parallelForEachCorruptsArrayList() {
    int failures = 0;
    for (int run = 0; run < 10; run++) {
        try {
            List<Integer> result = new ArrayList<>();
            IntStream.range(0, 10_000).parallel().forEach(result::add);

            if (result.size() != 10_000) failures++;
            if (result.stream().anyMatch(Objects::isNull)) failures++;
        } catch (ArrayIndexOutOfBoundsException e) {
            failures++;
        }
    }
    System.out.println("Corrupted: " + failures + "/10 runs");
    // Typically 7-9 out of 10. Sometimes all 10 pass. That's the trap.
}
```

The "sometimes all 10 pass" part is what makes this bug survive code reviews, survive QA, survive staging, and only show up in production under real load.

**The fix is embarrassingly simple**

```java
// WRONG: forEach + mutable list
List<ProcessedRecord> results = new ArrayList<>();
records.stream().parallel()
       .map(this::processRecord)
       .forEach(results::add);

// RIGHT: let the Collector handle thread safety
List<ProcessedRecord> results = records.stream().parallel()
       .map(this::processRecord)
       .collect(Collectors.toList());
```

`Collectors.toList()` is designed for parallel streams. Internally, each thread collects into its own local list, and they're merged at the end. No shared mutable state. No race condition. 10,000 in, 10,000 out. Every time.

Or in Java 16+:
```java
List<ProcessedRecord> results = records.stream().parallel()
       .map(this::processRecord)
       .toList(); // immutable, always safe
```

**The hidden second trap**

`.parallel()` uses `ForkJoinPool.commonPool()` — a thread pool shared by your entire JVM. Every parallel stream, every `CompletableFuture.supplyAsync()` without a custom executor — they all share the same pool.

Our batch job with `.parallel()` was doing database calls inside the stream. Each call took 50-100ms. The common pool has `Runtime.getRuntime().availableProcessors() - 1` threads (typically 7 on an 8-core machine). Our batch job occupied all 7 threads for the duration of its run.

During that time, every other parallel stream in the application — including the ones handling real-time API requests — was starved. Request latency spiked by 10x whenever the batch job ran.

**The rule I enforce:**

1. Never `.forEach()` into a mutable collection with `.parallel()`. Use `.collect()`.
2. Never do I/O (database, HTTP, file) inside a parallel stream. Use `CompletableFuture` with a dedicated executor instead.
3. Question every `.parallel()`. The overhead of splitting and merging often exceeds the benefit for collections under 10,000 elements.

---

*3,000 lost records. One week to notice. The fix: change `.forEach(results::add)` to `.collect(Collectors.toList())`. I keep this test in every project now as a reminder.*

*Next week: ThreadLocal — the zero-lock solution that creates a security vulnerability if you forget one line.*

---
---

# Article 7: The ThreadLocal That Leaked Authentication Tokens

This is a story about a security incident that was technically a concurrency bug.

We had a multi-tenant SaaS application. Each HTTP request carried a JWT token identifying the tenant. A filter extracted the tenant ID and stored it in a `ThreadLocal` so that any code downstream — services, repositories, audit loggers — could access it without passing it through every method signature.

Standard pattern. Works great. Until it doesn't.

---

**The setup**

```java
public class TenantContext {
    private static final ThreadLocal<String> currentTenant = new ThreadLocal<>();

    public static void setTenant(String tenantId) { currentTenant.set(tenantId); }
    public static String getTenant() { return currentTenant.get(); }
    public static void clear() { currentTenant.remove(); }
}
```

```java
@Component
public class TenantFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, ...) {
        String token = request.getHeader("Authorization");
        String tenantId = jwtService.extractTenantId(token);
        TenantContext.setTenant(tenantId);

        filterChain.doFilter(request, response);

        TenantContext.clear(); // cleanup after request
    }
}
```

Everything downstream just calls `TenantContext.getTenant()`:

```java
@Service
public class OrderService {
    public List<Order> getOrders() {
        String tenant = TenantContext.getTenant();
        return orderRepository.findByTenantId(tenant);
    }
}
```

**What went wrong**

The `clear()` was in the happy path. When the filter completed normally, it cleaned up. But when an exception was thrown inside `filterChain.doFilter()` — the `clear()` was skipped.

```java
TenantContext.setTenant("tenant-A");      // set tenant A's context
filterChain.doFilter(request, response);   // THROWS EXCEPTION
TenantContext.clear();                     // NEVER EXECUTES
```

Spring Boot's default embedded Tomcat uses a thread pool. Threads are reused. The next request to land on this thread — from a completely different tenant — inherited Tenant A's context.

Tenant B's user made a request. The thread still had `TenantContext = "tenant-A"`. The query ran with tenant A's filter. Tenant B saw tenant A's data.

**The fix**

```java
@Override
protected void doFilterInternal(HttpServletRequest request, ...) {
    try {
        String token = request.getHeader("Authorization");
        String tenantId = jwtService.extractTenantId(token);
        TenantContext.setTenant(tenantId);

        filterChain.doFilter(request, response);
    } finally {
        TenantContext.clear(); // ALWAYS executes. Even on exception.
    }
}
```

One word: `finally`. That's it. That's the entire fix.

**The test that proves the leak**

```java
@Test
void threadPoolLeaksThreadLocalValues() throws InterruptedException {
    ThreadLocal<String> context = new ThreadLocal<>();
    ExecutorService pool = Executors.newFixedThreadPool(1); // 1 thread, reused

    // Request 1: Tenant A — sets context, "forgets" to clear
    CountDownLatch req1Done = new CountDownLatch(1);
    pool.submit(() -> {
        context.set("tenant-A-secret-data");
        // exception happened here in production — clear() was skipped
        req1Done.countDown();
    });
    req1Done.await();

    // Request 2: Tenant B — different user, same thread
    CountDownLatch req2Done = new CountDownLatch(1);
    String[] leakedValue = new String[1];
    pool.submit(() -> {
        leakedValue[0] = context.get(); // should be null for a new request
        context.remove();
        req2Done.countDown();
    });
    req2Done.await();
    pool.shutdown();

    // Tenant B sees Tenant A's data
    assertThat(leakedValue[0]).isEqualTo("tenant-A-secret-data");
}
```

**Why ThreadLocal exists**

The irony is that ThreadLocal is a tool for **avoiding** concurrency issues, not creating them. The idea is simple: if each thread has its own copy of a variable, there's nothing to synchronize.

No shared state → no lock → no contention → no deadlock → no race condition.

The classic use cases:
- **Non-thread-safe objects**: `SimpleDateFormat` (one per thread instead of one shared with `synchronized`)
- **Request context**: tenant ID, user ID, request ID, locale — data that flows through the entire request without being passed as a method parameter
- **MDC (Mapped Diagnostic Context)**: `MDC.put("requestId", uuid)` — every log line in this request automatically includes the request ID
- **Database connections in legacy code**: one connection per thread (before connection pools became standard)

In all of these, ThreadLocal eliminates the concurrency problem entirely. No lock, no `synchronized`, no Atomic. Each thread works with its own data.

**The two rules**

1. **Always `remove()` in `finally`**. Always. Not "usually." Not "when we remember." `finally`. Because the one time an exception skips the cleanup is the one time tenant data leaks.

2. **Never store sensitive data in ThreadLocal without the above**. If you're storing user tokens, tenant IDs, or authentication context — the leak isn't a bug, it's a security vulnerability.

---

*The incident affected 3 tenants over 2 hours before we noticed. The root cause was a missing `finally` block around a `ThreadLocal.remove()`. Five characters — `finally` — and a `}` — were the difference between working software and a security incident.*

*Next week: the final article — a decision tree for choosing the right concurrency tool, so you don't have to learn this the hard way like I did.*

---
---

# Article 8: The Decision Tree I Wish I Had 5 Years Ago

Over the past 7 weeks, I've written about every concurrency mistake I've made in production:
- `synchronized` that blocked health checks (Article 1)
- Deadlocks that froze services silently (Article 2)
- HashMap that lost customer data (Article 3)
- `counter++` that lost 1.2 million increments (Article 4)
- `synchronized` on HTTP calls that capped throughput at 1 thread (Article 5)
- `.parallel()` that ate 3,000 batch records (Article 6)
- ThreadLocal that leaked authentication tokens between tenants (Article 7)

Every one of these was a production incident. Every one was avoidable. Not with more testing — with choosing the right tool.

---

**The tree**

When I face a concurrency problem now, I ask these questions in this order:

```
Can I avoid shared mutable state entirely?
│
├── YES → Do that. Immutable objects. Pure functions. Message passing.
│         The best lock is no lock.
│
└── NO → Can each thread have its own copy?
    │
    ├── YES → ThreadLocal
    │         But: remove() in finally. Always. (Article 7)
    │
    └── NO → Is it a counter, flag, or simple accumulator?
        │
        ├── YES → AtomicInteger / AtomicLong / AtomicBoolean
        │         High contention? → LongAdder
        │         No lock. CPU-level CAS. (Article 4)
        │
        └── NO → Is it a collection?
            │
            ├── YES → ConcurrentHashMap (Map)
            │         ConcurrentHashMap.newKeySet() (Set)
            │         ConcurrentSkipListMap (sorted Map)
            │         No manual locking. Built-in thread safety. (Article 3)
            │
            └── NO → How many threads can access the resource safely?
                │
                ├── Unlimited readers, rare writers → ReadWriteLock
                │
                ├── Exactly N → Semaphore(N)
                │   Rate limiting, connection pools, API throttling. (Article 5)
                │
                ├── Exactly 1, need timeout → ReentrantLock with tryLock()
                │   Prefer this over synchronized when deadlock is possible. (Article 2)
                │
                └── Exactly 1, simple case → synchronized(explicitLockObject)
                    Never synchronized on a method.
                    Never. (Article 1)
```

Notice the order. Locks are at the **bottom** of the tree. You should exhaust every option before reaching for a lock.

**The patterns that keep me out of trouble**

After the incidents I described in this series, I adopted these rules. They're not theoretical — each one exists because I violated it and paid the price.

**1. Lock data, not code.**

`synchronized` on a method locks the entire object. `synchronized(specificLock)` locks exactly what you intend. Name the lock after the data it protects. If you can't name it, you don't know what you're protecting.

**2. Always release in finally.**

`lock.unlock()`. `semaphore.release()`. `threadLocal.remove()`. All in `finally`. I've seen each of these forgotten exactly once. Once is enough for a production incident.

**3. Consistent lock ordering.**

If you acquire multiple locks, always in the same order. Document the order. Test for it. The deadlock test from Article 2 takes 10 lines and catches the bug before it reaches production.

**4. Prefer tryLock over lock.**

A thread that gives up after 200ms is better than a thread that waits forever. Timeouts turn deadlocks into retries, which turn into recoverable failures, which turn into logged events. An infinite wait turns into "the service is slow" — which turns into a 2 AM page with no useful information.

**5. Question every .parallel().**

Parallel streams are not a free performance boost. They're a concurrency tool. If you're not treating them with the same caution as `synchronized` — you're going to lose data. (Article 6)

**6. ConcurrentHashMap. Always.**

If a Map is accessed by more than one thread, it's `ConcurrentHashMap`. I've stopped debating this in code reviews. The downside of using it when you don't strictly need it: negligible overhead. The downside of using `HashMap` when you do need thread safety: silent data loss.

---

**What this series was really about**

It wasn't about locks. It was about the gap between "understanding the Java concurrency API" and "knowing which tool to reach for at 2 AM when your production system is frozen."

The API documentation tells you what `Semaphore` does. It doesn't tell you to set the permits to 5 instead of 10 to leave headroom. It doesn't tell you that a missing `finally` will slowly leak permits until the service hangs. It doesn't tell you that `synchronized` on a method will block your health check endpoint.

That's the stuff you learn from incidents. I hope this series saves you a few.

---

*Thanks for reading all 8 articles. The complete code with tests for every example is on GitHub: [link]. If any of these stories sounded familiar — you're not alone. Every Java developer who works with concurrency long enough will hit these walls. The trick is hitting them in a test, not in production.*

---
---

# Article 9: "synchronized Blocks All Spring Beans" — No, But What It Actually Does Is Worse

I was reviewing a PR last month. A developer had a Spring singleton bean with four synchronized methods. I left a comment: "These four methods all block each other — is that intentional?"

The reply: "I know, that's why I used synchronized — to protect the data."

The problem wasn't that he used synchronized. The problem was that he thought each method had its own lock. They don't. And because this was a Spring singleton, every HTTP request in the entire application was funneled through the same four methods, fighting over the same single monitor.

Let me show you exactly what happens.

---

**The code I reviewed**

Simplified, but the structure is real:

```java
@Service
public class InventoryService {

    private final Map<String, Integer> stock = new HashMap<>();
    private final List<String> auditLog = new ArrayList<>();

    public synchronized void addStock(String sku, int quantity) {
        Thread.sleep(100); // simulate DB call
        stock.merge(sku, quantity, Integer::sum);
    }

    public synchronized int getStock(String sku) {
        return stock.getOrDefault(sku, 0);
    }

    public synchronized void logAction(String action) {
        Thread.sleep(50); // simulate write
        auditLog.add(action);
    }

    public synchronized List<String> getAuditLog() {
        return new ArrayList<>(auditLog);
    }
}
```

Four methods. Four `synchronized` keywords. Looks like four locks. It's one.

**Why it's one lock**

`synchronized` on an instance method locks on `this` — the object instance. In Spring, `@Service` is a singleton by default. One instance for the entire application. One `this`. One monitor.

ALL four methods lock on the SAME object:

```java
public synchronized void addStock(...)   { ... }  // synchronized(this)
public synchronized int getStock(...)    { ... }  // synchronized(this) — SAME this
public synchronized void logAction(...)  { ... }  // synchronized(this) — SAME this
public synchronized List<String> getAuditLog() { ... } // synchronized(this) — SAME this
```

**What this means in practice**

```
Thread 1 (HTTP Request: add stock):    addStock("SKU-1", 100)  → lock(this) for 100ms
Thread 2 (HTTP Request: check stock):  getStock("SKU-2")       → BLOCKED. Waiting for Thread 1.
Thread 3 (HTTP Request: audit page):   getAuditLog()            → BLOCKED. Waiting for Thread 1.
Thread 4 (Background job: log action): logAction("restock")     → BLOCKED. Waiting for Thread 1.
```

Thread 2 wants to read a DIFFERENT SKU. Thread 3 wants to read the audit log — completely unrelated data. Thread 4 is a background job writing to a different collection. ALL of them wait for Thread 1 to finish adding stock.

One slow `addStock()` call — maybe the DB is slow, maybe the network hiccups — and the entire service grinds to a halt.

**The test that shows it**

```java
@Test
void allMethodsBlockEachOther() throws InterruptedException {
    InventoryService service = new InventoryService();

    // Measure getAuditLog() without contention — instant
    long start1 = System.currentTimeMillis();
    service.getAuditLog();
    long baseline = System.currentTimeMillis() - start1;

    // Now: call getAuditLog() WHILE addStock() holds the lock
    CountDownLatch addStarted = new CountDownLatch(1);
    CountDownLatch auditDone = new CountDownLatch(1);
    long[] blockedTime = new long[1];

    new Thread(() -> {
        addStarted.countDown();
        service.addStock("SKU-1", 100); // holds lock for 100ms
    }).start();

    addStarted.await();
    Thread.sleep(30);

    long start2 = System.currentTimeMillis();
    new Thread(() -> {
        service.getAuditLog(); // BLOCKED by addStock()
        blockedTime[0] = System.currentTimeMillis() - start2;
        auditDone.countDown();
    }).start();

    auditDone.await();

    System.out.println("getAuditLog() baseline: " + baseline + "ms");
    System.out.println("getAuditLog() blocked:  " + blockedTime[0] + "ms");

    // Output:
    // getAuditLog() baseline: 0ms
    // getAuditLog() blocked:  72ms — waited for UNRELATED addStock() to finish

    assertThat(blockedTime[0])
            .as("getAuditLog() was blocked by completely unrelated addStock()")
            .isGreaterThan(baseline + 30);
}
```

A read-only method that returns a copy of a list — blocked for 70ms because a different method is writing to a different data structure. Same lock. Same `this`. Same singleton.

**"Does it block other beans too?"**

No. This is the misconception I see on Stack Overflow every week.

```java
@Service
public class InventoryService {
    public synchronized void addStock(...) { ... } // locks InventoryService instance
}

@Service
public class OrderService {
    public synchronized void createOrder(...) { ... } // locks OrderService instance
}
```

Two beans. Two objects. Two monitors. They don't block each other.

```
Thread 1: inventoryService.addStock()   → lock on inventoryService object (@7a3f1)
Thread 2: orderService.createOrder()    → lock on orderService object (@8b4c2)
// Different objects, different monitors, both run simultaneously. No blocking.
```

Spring doesn't create some magical global lock. Each object in the JVM has its own monitor. `synchronized` uses the monitor of the object you're locking on. Different objects = different locks = no interference.

**The actual problem is worse than "blocking all beans"**

It doesn't block all beans. It blocks all REQUESTS that touch THIS bean. And since it's a singleton, that's ALL requests.

```
50 concurrent HTTP requests hitting InventoryService:
├── Request 1:  addStock()    ██████████ (100ms)
├── Request 2:  getStock()              █ (but waits 100ms for Request 1)
├── Request 3:  getAuditLog()             █ (waits for Requests 1 and 2)
├── Request 4:  logAction()                 █ (waits for 1, 2, 3)
├── ...
└── Request 50: getStock()                                              █ (waits for all 49)
                                                                        ↑
                                                        50th request waits ~5 seconds
                                                        for a method that takes 0ms
```

This isn't theoretical. This is what happened to the payment service in Article 1. Health checks called a `synchronized` getter. The getter waited behind 47 payment processing calls. Load balancer saw timeouts. Killed the instance. 2 AM page.

**The fix: separate what you're locking**

Step 1: Ask yourself — do these methods protect the SAME data?

```java
@Service
public class InventoryService {

    private final Map<String, Integer> stock = new HashMap<>();     // data group A
    private final List<String> auditLog = new ArrayList<>();         // data group B — UNRELATED
```

Stock and audit log are independent. A lock that protects stock should NOT block audit log access.

Step 2: Create separate lock objects for each data group:

```java
@Service
public class InventoryService {

    private final Object stockLock = new Object();
    private final Object auditLock = new Object();

    private final Map<String, Integer> stock = new HashMap<>();
    private final List<String> auditLog = new ArrayList<>();

    public void addStock(String sku, int quantity) {
        synchronized (stockLock) {
            Thread.sleep(100);
            stock.merge(sku, quantity, Integer::sum);
        }
    }

    public int getStock(String sku) {
        synchronized (stockLock) {
            return stock.getOrDefault(sku, 0);
        }
    }

    public void logAction(String action) {
        synchronized (auditLock) {
            Thread.sleep(50);
            auditLog.add(action);
        }
    }

    public List<String> getAuditLog() {
        synchronized (auditLock) {
            return new ArrayList<>(auditLog);
        }
    }
}
```

Now `addStock()` and `getAuditLog()` can run simultaneously — different locks, different data, no reason to block.

```java
@Test
void separateLocksAllowParallelExecution() throws InterruptedException {
    InventoryService service = new InventoryService();

    CountDownLatch addStarted = new CountDownLatch(1);
    CountDownLatch auditDone = new CountDownLatch(1);
    long[] auditTime = new long[1];

    new Thread(() -> {
        addStarted.countDown();
        service.addStock("SKU-1", 100); // holds stockLock for 100ms
    }).start();

    addStarted.await();
    Thread.sleep(30);

    long start = System.currentTimeMillis();
    new Thread(() -> {
        service.getAuditLog(); // uses auditLock — NOT blocked by addStock()
        auditTime[0] = System.currentTimeMillis() - start;
        auditDone.countDown();
    }).start();

    auditDone.await();

    System.out.println("getAuditLog() with separate locks: " + auditTime[0] + "ms");

    assertThat(auditTime[0])
            .as("getAuditLog() runs immediately — different lock from addStock()")
            .isLessThan(30);
}
```

Step 3: Use `ReadWriteLock` — readers stop blocking readers.

Separate lock objects solved the cross-data blocking problem. But we still have a problem within each data group. 20 threads calling `getStock()` at the same time — they all read, they don't modify anything, yet they wait for each other because `synchronized` only allows one thread at a time. Period.

`ReadWriteLock` splits the lock in two:
- **Read lock** — multiple threads can hold it simultaneously. Readers don't block readers.
- **Write lock** — exclusive. Blocks all readers and other writers.

```java
@Service
public class InventoryService {

    private final ReadWriteLock stockLock = new ReentrantReadWriteLock();
    private final ReadWriteLock auditLock = new ReentrantReadWriteLock();

    private final Map<String, Integer> stock = new HashMap<>();
    private final List<String> auditLog = new ArrayList<>();

    public void addStock(String sku, int quantity) {
        stockLock.writeLock().lock(); // exclusive — only one writer at a time
        try {
            Thread.sleep(100);
            stock.merge(sku, quantity, Integer::sum);
        } finally {
            stockLock.writeLock().unlock();
        }
    }

    public int getStock(String sku) {
        stockLock.readLock().lock(); // shared — 50 readers simultaneously, no blocking
        try {
            return stock.getOrDefault(sku, 0);
        } finally {
            stockLock.readLock().unlock();
        }
    }

    public void logAction(String action) {
        auditLock.writeLock().lock();
        try {
            Thread.sleep(50);
            auditLog.add(action);
        } finally {
            auditLock.writeLock().unlock();
        }
    }

    public List<String> getAuditLog() {
        auditLock.readLock().lock();
        try {
            return new ArrayList<>(auditLog);
        } finally {
            auditLock.readLock().unlock();
        }
    }
}
```

The difference:

```
Before (synchronized):
Thread 1: getStock("A") ██████
Thread 2: getStock("B")       ██████     ← waits for Thread 1. WHY? Both are reading.
Thread 3: getStock("C")             ██████
20 readers = sequential. 20 × time.

After (ReadWriteLock):
Thread 1: getStock("A") ██████
Thread 2: getStock("B") ██████           ← runs simultaneously. Both hold read lock.
Thread 3: getStock("C") ██████
20 readers = parallel. 1 × time.
```

```java
@Test
void readWriteLockAllowsParallelReaders() throws InterruptedException {
    InventoryService service = new InventoryService();
    service.addStock("SKU-1", 100);

    int readerCount = 10;
    ExecutorService executor = Executors.newFixedThreadPool(readerCount);
    CountDownLatch latch = new CountDownLatch(readerCount);

    long start = System.currentTimeMillis();

    for (int i = 0; i < readerCount; i++) {
        executor.submit(() -> {
            try {
                service.getStock("SKU-1"); // read lock — all run in parallel
                Thread.sleep(200); // simulate some work
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                latch.countDown();
            }
        });
    }

    latch.await();
    executor.shutdown();
    long totalTime = System.currentTimeMillis() - start;

    System.out.println("10 parallel readers: " + totalTime + "ms");
    // synchronized: 10 × 200ms = ~2000ms (sequential)
    // ReadWriteLock: ~200ms (all 10 run at the same time)

    assertThat(totalTime)
            .as("10 readers should run in parallel, not sequentially")
            .isLessThan(500);
}
```

This is the right tool when your service is **read-heavy** — which most services are. In a typical web application, reads outnumber writes 10:1 or even 100:1. With `synchronized`, those reads line up single-file for no reason. With `ReadWriteLock`, they fly through in parallel, and only `addStock()` gets exclusive access when it actually needs to modify data.

You can also use `ReentrantReadWriteLock(true)` for **fair** ordering — writers don't starve when readers keep coming. Without fairness, a constant stream of readers can indefinitely delay a writer.

**When ReadWriteLock isn't enough: StampedLock (Java 8+)**

`StampedLock` goes one step further with **optimistic reads**. The reader doesn't even acquire a lock — it just reads and then checks whether a write happened during the read:

```java
StampedLock lock = new StampedLock();

// Optimistic read — no lock acquired at all
long stamp = lock.tryOptimisticRead();
int value = stock.getOrDefault(sku, 0);
if (!lock.validate(stamp)) {
    // A write happened during our read — fall back to full read lock
    stamp = lock.readLock();
    try { value = stock.getOrDefault(sku, 0); }
    finally { lock.unlockRead(stamp); }
}
return value;
```

Under low write contention, the optimistic read almost always succeeds — meaning reads have **zero locking overhead**. But `StampedLock` is not reentrant and is harder to use correctly, so I reach for it only in hot paths where benchmarks show ReadWriteLock is a bottleneck.

Step 4: Ask yourself — do I even need a manual lock?

```java
@Service
public class InventoryService {

    // ConcurrentHashMap — thread-safe without any synchronized
    private final ConcurrentHashMap<String, AtomicInteger> stock = new ConcurrentHashMap<>();

    // CopyOnWriteArrayList — thread-safe for read-heavy, rare-write scenarios
    private final CopyOnWriteArrayList<String> auditLog = new CopyOnWriteArrayList<>();

    public void addStock(String sku, int quantity) {
        stock.computeIfAbsent(sku, k -> new AtomicInteger(0)).addAndGet(quantity);
        // No lock. Atomic. Thread-safe.
    }

    public int getStock(String sku) {
        AtomicInteger count = stock.get(sku);
        return count == null ? 0 : count.get();
        // No lock. Volatile read. Thread-safe.
    }

    public void logAction(String action) {
        auditLog.add(action);
        // No lock. CopyOnWriteArrayList handles it.
    }

    public List<String> getAuditLog() {
        return new ArrayList<>(auditLog);
        // No lock. Snapshot read.
    }
}
```

Zero `synchronized`. Zero blocking. Every method runs concurrently with every other method. The data structures handle thread safety internally.

**The static synchronized trap**

One more thing. If someone puts `static synchronized` on a method in a Spring bean:

```java
@Service
public class InventoryService {
    public static synchronized void globalCleanup() { ... }
}
```

This locks on `InventoryService.class` — not on the instance. There is exactly ONE `Class` object per classloader in the JVM. Every thread, every request, every instance — they all fight for the same lock. It's the most aggressive lock in Java and it's almost never what you want.

**The mental model**

```
@Service (singleton) + synchronized method:
├── Different beans → different objects → different locks → NO blocking
├── Same bean, different methods → SAME object → SAME lock → ALL block each other
├── Same bean, same method → SAME lock → sequential execution
└── static synchronized → Class object → JVM-wide → blocks EVERYTHING
```

The next time you see multiple `synchronized` methods on a Spring singleton, ask: "Are these methods protecting the same data?" If not — they shouldn't share a lock. And if the data can be protected by `ConcurrentHashMap` or `AtomicInteger` — they shouldn't have a lock at all.

---

*Four `synchronized` methods on a singleton. The developer thought he had four independent locks. He had one. Every HTTP request, every background job, every health check — all queued behind one monitor on one object. The fix was either separate lock objects (5 minutes) or concurrent data structures (10 minutes). The debugging took two days.*

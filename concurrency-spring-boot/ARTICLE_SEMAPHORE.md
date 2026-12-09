# Java Concurrency: Semaphore vs synchronized vs ReentrantLock — When to Use What

Imagine your service calls an external API that allows a maximum of 5 concurrent connections. Exceed that limit and you get 429 Too Many Requests — data lost, clients unhappy.

How do you limit the number of threads accessing a resource at the same time?

Many developers instinctively reach for `synchronized`. But that's like putting a single door at the entrance to a shopping mall — only one person can walk in, everyone else waits in line. What you actually need is a parking lot with 5 spots: if there's a free spot — drive in, if not — wait.

That's exactly what `Semaphore` is for.

---

## Three Tools, Three Levels of Control

Java offers several mechanisms for managing concurrent access. Let's compare each one using the same real-world example — a service that sends requests to an external API.

### 1. synchronized — The Simplest Option

```java
public class ApiClient {

    public synchronized Response callApi(Request request) {
        return httpClient.send(request);
    }
}
```

What happens: only **one** thread executes `callApi()` at any given time. All other threads **block and wait**, even if the API can handle more.

The problems:
- No way to allow more than one thread through
- No timeout — a thread will wait indefinitely
- No way to "try and move on" if the lock is taken
- The lock is tied to the object or class — no flexibility

`synchronized` is the right choice when you need **mutual exclusion** — a guarantee that code is executed by exactly one thread. For example, incrementing a counter or writing to a file.

### 2. ReentrantLock — More Control, Still One Thread

```java
public class ApiClient {
    private final ReentrantLock lock = new ReentrantLock();

    public Response callApi(Request request) throws InterruptedException {
        if (lock.tryLock(5, TimeUnit.SECONDS)) {
            try {
                return httpClient.send(request);
            } finally {
                lock.unlock();
            }
        }
        throw new ApiTimeoutException("Could not acquire lock within 5 seconds");
    }
}
```

What changed:
- `tryLock(5, SECONDS)` — the thread waits at most 5 seconds. If the lock isn't released, we handle the situation instead of waiting forever
- `finally { unlock() }` — guaranteed release even on exception
- You can create a fair lock (`new ReentrantLock(true)`) — threads acquire the lock in FIFO order

But it's still only **one thread** at a time. The API can handle 5 — but we're letting through 1.

### 3. Semaphore — Control How Many Threads Run Concurrently

```java
public class ApiClient {
    private final Semaphore semaphore = new Semaphore(5);

    public Response callApi(Request request) throws InterruptedException {
        if (semaphore.tryAcquire(5, TimeUnit.SECONDS)) {
            try {
                return httpClient.send(request);
            } finally {
                semaphore.release();
            }
        }
        throw new ApiThrottledException("API concurrency limit reached");
    }
}
```

What happens:
- `new Semaphore(5)` — creates a semaphore with 5 permits
- `tryAcquire()` — the thread takes one permit. If all 5 are taken — it waits or gives up
- `release()` — returns the permit
- **5 threads work concurrently**, the 6th waits until one finishes

---

## Why Not Just synchronized?

Let's look at a concrete scenario. You have a service that uploads files to S3. The external service supports 3 concurrent uploads.

**With synchronized:**

```java
public class FileUploader {

    public synchronized void upload(File file) {
        s3Client.putObject(file); // ~2 seconds per file
    }
}
```

10 files = 20 seconds sequentially. One by one.

**With Semaphore:**

```java
public class FileUploader {
    private final Semaphore semaphore = new Semaphore(3);

    public void upload(File file) throws InterruptedException {
        semaphore.acquire();
        try {
            s3Client.putObject(file); // 3 files in parallel
        } finally {
            semaphore.release();
        }
    }
}
```

10 files = ~8 seconds (3 in parallel). That's a 2.5x difference — and that's just 10 files. At 100 files, the difference becomes critical.

---

## Comparison

| | synchronized | ReentrantLock | Semaphore |
|---|---|---|---|
| Concurrent threads | 1 | 1 | N (configurable) |
| Wait timeout | No | Yes (`tryLock`) | Yes (`tryAcquire`) |
| Fairness (FIFO) | No | Yes (optional) | Yes (optional) |
| Try without blocking | No | Yes (`tryLock()`) | Yes (`tryAcquire()`) |
| Reentrant | Yes | Yes | No |
| Complexity | Minimal | Medium | Medium |

---

## Binary Semaphore vs ReentrantLock

A common question: if you create `new Semaphore(1)` — is that the same as `ReentrantLock`?

**No.** The key difference is **reentrancy**.

```java
// ReentrantLock — works fine
lock.lock();
lock.lock(); // same thread can acquire the lock again
lock.unlock();
lock.unlock();

// Semaphore(1) — deadlock!
semaphore.acquire();
semaphore.acquire(); // thread blocks itself forever
```

`ReentrantLock` knows which thread holds the lock and allows it to re-enter. `Semaphore` simply counts permits — it doesn't care who took them.

---

## Deadlocks and Semaphores — Traps That Tutorials Don't Cover

A semaphore doesn't protect you from deadlocks automatically. In fact, it creates new opportunities for them.

### Trap 1: A Thread Blocks Itself

```java
Semaphore semaphore = new Semaphore(1);

semaphore.acquire();
semaphore.acquire(); // deadlock — thread waits for a permit it holds itself
```

Unlike `ReentrantLock`, the semaphore doesn't know **who** took the permit. It just sees: permits = 0, so wait. Forever.

### Trap 2: Two Semaphores — The Classic Deadlock

```java
Semaphore semaphoreA = new Semaphore(1);
Semaphore semaphoreB = new Semaphore(1);

// Thread 1
semaphoreA.acquire();
semaphoreB.acquire(); // waiting for B...

// Thread 2
semaphoreB.acquire();
semaphoreA.acquire(); // waiting for A...

// Deadlock — both threads wait for each other
```

Two threads acquire resources in different order and block each other.

**Solution:** always acquire semaphores in the same order.

```java
// Both threads: A first, then B — deadlock impossible
semaphoreA.acquire();
semaphoreB.acquire();
```

### Trap 3: Forgotten release — Silent Starvation

```java
semaphore.acquire();
processRequest(); // throws exception
semaphore.release(); // never executes
```

Each such call "eats" one permit forever. After a few exceptions the semaphore is exhausted — new threads wait indefinitely. The service "hangs" but doesn't crash. The worst kind of bug — hard to notice, hard to debug.

**Solution:** always use `try/finally`.

```java
semaphore.acquire();
try {
    processRequest();
} finally {
    semaphore.release(); // guaranteed, even on exception
}
```

### Trap 4: tryAcquire Without Handling Failure

```java
if (semaphore.tryAcquire()) {
    processRequest();
    semaphore.release();
}
// else — request silently ignored. Data lost.
```

`tryAcquire()` doesn't throw an exception — it simply returns `false`. If you don't handle that case, requests silently disappear. No logs, no metrics, no response to the client.

**Solution:** always handle rejection explicitly.

```java
if (semaphore.tryAcquire(5, TimeUnit.SECONDS)) {
    try {
        processRequest();
    } finally {
        semaphore.release();
    }
} else {
    log.warn("Semaphore limit reached, request rejected");
    throw new ServiceOverloadedException("Try again later");
}
```

---

## When to Use What

**`synchronized`** — when you need simple mutual exclusion and don't want to complicate the code. Updating shared state, simple critical sections.

```java
private int counter = 0;

public synchronized void increment() {
    counter++;
}
```

**`ReentrantLock`** — when you need mutual exclusion with additional control: timeout, fairness, or try-lock. Useful when long waits are unacceptable.

```java
if (lock.tryLock(100, TimeUnit.MILLISECONDS)) {
    try {
        processPayment();
    } finally {
        lock.unlock();
    }
} else {
    return fallbackResponse();
}
```

**`Semaphore`** — when a resource can serve **multiple** threads concurrently, but not unlimited. Rate limiting, connection pooling, throttling access to external systems.

```java
private final Semaphore dbPool = new Semaphore(10);

public Connection getConnection() throws InterruptedException {
    dbPool.acquire();
    try {
        return pool.borrowConnection();
    } catch (Exception e) {
        dbPool.release();
        throw e;
    }
}
```

---

## Summary

Don't reach for `synchronized` out of habit. Ask yourself: **how many threads can safely work with this resource at the same time?**

- One — `synchronized` or `ReentrantLock`
- More than one — `Semaphore`

It's the difference between a door and a parking lot. Choose the right tool.

---

*In the next article, we'll look at implementing a distributed semaphore using a database for microservice architectures — when `java.util.concurrent` is no longer enough.*

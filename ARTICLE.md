# Why Their Application Was 10x Slower Than It Should Have Been

A company asked me to do an independent performance review of their Spring Boot application. The problem: response times randomly spiking from 50ms to 5 seconds. No errors. No CPU spikes. Database fine. They had already added more threads, more memory, more instances. Nothing helped.

My first thread dump during a slowdown: 47 Tomcat threads BLOCKED, all waiting on the same object monitor.

The root cause was one word: `synchronized`.

---

## The code

```java
@Service
public class InventoryService {

    private final Map<String, Integer> stock = new HashMap<>();

    public synchronized void addStock(String sku, int quantity) {
        // DB call — 200-500ms
        stock.merge(sku, quantity, Integer::sum);
    }

    public synchronized int getStock(String sku) {
        return stock.getOrDefault(sku, 0); // one line. microseconds.
    }
}
```

Both methods `synchronized`. Both lock on `this`. Spring `@Service` = singleton = one `this` for the entire application.

While `addStock()` does a 500ms database call — every `getStock()` waits. Not because it needs to. Because they share the same lock.

## The proof

I wrote an integration test with real HTTP requests through Tomcat. 2 writers + 8 readers, simultaneously:

```
  WRITE # 1: completed at   640ms  ||||||||||||||||||||||||||||||||
  WRITE # 2: completed at  1143ms  ||||||||||||||||||||||||||||||||||||||||||||||||||||||||
  READ  # 3: completed at  1148ms  ||||||||||||||||||||||||||||||||||||||||||||||||||||||||
  READ  # 4: completed at  1149ms  ||||||||||||||||||||||||||||||||||||||||||||||||||||||||
  READ  # 5: completed at  1149ms  ||||||||||||||||||||||||||||||||||||||||||||||||||||||||
  READ  # 6: completed at  1150ms  ||||||||||||||||||||||||||||||||||||||||||||||||||||||||
  READ  # 7: completed at  1150ms  ||||||||||||||||||||||||||||||||||||||||||||||||||||||||
  READ  # 8: completed at  1151ms  ||||||||||||||||||||||||||||||||||||||||||||||||||||||||
  READ  # 9: completed at  1151ms  ||||||||||||||||||||||||||||||||||||||||||||||||||||||||
  READ  #10: completed at  1152ms  ||||||||||||||||||||||||||||||||||||||||||||||||||||||||
```

All 8 readers waited **~850ms** for a method that takes **0ms**. Because `synchronized` doesn't lock a method — it locks an object.

## "Does it block all beans?"

No. Different beans = different objects = different monitors. `InventoryService` and `OrderService` never block each other.

But it blocks **all requests** to this one singleton. Every GET, every POST, every health check — all through one lock. That's worse.

## The fix: ReadWriteLock

The application was 90% reads. With `synchronized`, readers blocked readers. `ReadWriteLock` fixes this — multiple readers run in parallel, writers get exclusive access.

```java
@Service
public class InventoryService {

    private final ReadWriteLock lock = new ReentrantReadWriteLock();
    private final Map<String, Integer> stock = new HashMap<>();

    public void addStock(String sku, int quantity) {
        lock.writeLock().lock();
        try { stock.merge(sku, quantity, Integer::sum); }
        finally { lock.writeLock().unlock(); }
    }

    public int getStock(String sku) {
        lock.readLock().lock();
        try { return stock.getOrDefault(sku, 0); }
        finally { lock.readLock().unlock(); }
    }
}
```

Same test after the fix:

```
  WRITE # 1: completed at   640ms  ||||||||||||||||||||||||||||||||
  WRITE # 2: completed at  1143ms  ||||||||||||||||||||||||||||||||||||||||||||||||||||||||
  READ  # 3: completed at   310ms  |||||||||||||||
  READ  # 4: completed at   311ms  |||||||||||||||
  READ  # 5: completed at   311ms  |||||||||||||||
  READ  # 6: completed at   312ms  |||||||||||||||
  READ  # 7: completed at   312ms  |||||||||||||||
  READ  # 8: completed at   313ms  |||||||||||||||
  READ  # 9: completed at   313ms  |||||||||||||||
  READ  #10: completed at   314ms  |||||||||||||||
```

Readers: **1150ms → 310ms**. All 8 run in parallel.

## The result

- P99: 4.2s → 180ms
- Tomcat threads utilization: 95% → 30%
- Scaled from 3 instances to 1
- The fix took an afternoon

They spent months adding resources. The root cause was one keyword on two methods.

---

*The complete reproduction with integration tests: [synchronzedbeans on GitHub]*

*`synchronized` on Spring singletons is the most common performance problem I find in independent reviews. It never crashes. It never logs errors. It just silently turns a concurrent application into a sequential one.*

package com.art.synchronzedbeans.fix;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class InventoryServiceRwLock {

    private final ReadWriteLock lock = new ReentrantReadWriteLock();
    private final Map<String, Integer> stock = new HashMap<>();

    public InventoryServiceRwLock() {
        stock.put("SKU-1", 100);
        stock.put("SKU-2", 200);
        stock.put("SKU-3", 50);
    }

    public void addStockRwLock(String sku, int quantity) {
        String thread = Thread.currentThread().getName();
        log.info("[{}] addStockRwLock({}, {}) — lock acquired", thread, sku, quantity);
        lock.writeLock().lock();
        try {
            Thread.sleep(500); //slow DB call
            stock.merge(sku, quantity, Integer::sum);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            lock.writeLock().unlock();
            log.info("[{}] existing addStockRwLock({}, {}) — lock releasing", thread, sku, quantity);
        }
    }

    public int getStockRwLock(String sku) {
        lock.readLock().lock();
        String thread = Thread.currentThread().getName();
        log.info("[{}] getStockRwLock({}) — lock acquired", thread, sku);
        try {
            return stock.getOrDefault(sku, 0);
        } finally {
            lock.readLock().unlock();
            log.info("[{}] getStockRwLock({}) — lock releasing", thread, sku);
        }
    }

}

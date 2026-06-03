package com.art.synchronzedbeans.services;

import java.util.HashMap;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class InventoryService {

    private final Map<String, Integer> stock = new HashMap<>();

    public InventoryService() {
        stock.put("SKU-1", 100);
        stock.put("SKU-2", 200);
        stock.put("SKU-3", 50);
    }

    public synchronized void addStock(String sku, int quantity) {
        String thread = Thread.currentThread().getName();
        log.info("[{}] addStock({}, {}) — lock acquired", thread, sku, quantity);

        try {
            Thread.sleep(500); //slow DB call
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        stock.merge(sku, quantity, Integer::sum);
        log.info("[{}] existing addStock({}, {}) — lock releasing", thread, sku, quantity);
    }

    public synchronized int getStock(String sku) {
        String thread = Thread.currentThread().getName();
        log.info("[{}] >>> getStock({}) — lock acquired", thread, sku);
        int result = stock.getOrDefault(sku, 0);
        log.info("[{}] <<< getStock({}) = {} — lock releasing", thread, sku, result);
        return result;
    }

    public String getServiceName() {
        String thread = Thread.currentThread().getName();
        log.info("[{}] getServiceName() — NO LOCK", thread);
        return "InventoryService";
    }

}

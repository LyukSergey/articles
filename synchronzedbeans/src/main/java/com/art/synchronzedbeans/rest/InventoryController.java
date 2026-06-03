package com.art.synchronzedbeans.rest;

import com.art.synchronzedbeans.fix.InventoryServiceRwLock;
import com.art.synchronzedbeans.services.InventoryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Slf4j
@RestController
@RequestMapping("/inventory")
@RequiredArgsConstructor
public class InventoryController {

    private final InventoryService inventoryService;
    private final InventoryServiceRwLock inventoryServiceRwLock;

    @PostMapping("/stock/{sku}")
    public String addStock(@PathVariable String sku, @RequestParam int quantity) {
        String thread = Thread.currentThread().getName();
        log.info("[{}] HTTP POST /stock/{} — request received", thread, sku);
        inventoryService.addStock(sku, quantity);
        log.info("[{}] HTTP POST /stock/{} — response sent", thread, sku);
        return "Added " + quantity + " to " + sku;
    }

    @PostMapping("/stock/rwl/{sku}")
    public String addStockRwLock(@PathVariable String sku, @RequestParam int quantity) {
        String thread = Thread.currentThread().getName();
        log.info("[{}] HTTP POST /stock/rwl/{} — request received", thread, sku);
        inventoryServiceRwLock.addStockRwLock(sku, quantity);
        log.info("[{}] HTTP POST /stock/rwl/{} — response sent", thread, sku);
        return "Added " + quantity + " to " + sku;
    }

    @GetMapping("/stock/{sku}")
    public int getStock(@PathVariable String sku) {
        String thread = Thread.currentThread().getName();
        log.info("[{}] HTTP GET /stock/{} — request received", thread, sku);
        int result = inventoryService.getStock(sku);
        log.info("[{}] HTTP GET /stock/{} — response sent ({})", thread, sku, result);
        return result;
    }

    @GetMapping("/stock/rwl/{sku}")
    public int getStockRwLock(@PathVariable String sku) {
        String thread = Thread.currentThread().getName();
        log.info("[{}] HTTP GET /stock/rwl/{} — request received", thread, sku);
        int result = inventoryServiceRwLock.getStockRwLock(sku);
        log.info("[{}] HTTP GET /stock/rwl/{} — response sent ({})", thread, sku, result);
        return result;
    }

}

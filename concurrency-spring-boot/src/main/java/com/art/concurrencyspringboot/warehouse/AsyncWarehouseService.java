package com.art.concurrencyspringboot.warehouse;

import com.art.concurrencyspringboot.dto.ProcessingResult;
import com.art.concurrencyspringboot.entity.Item;
import com.art.concurrencyspringboot.exceptions.ItemNotFoundException;
import com.art.concurrencyspringboot.repository.ItemRepository;
import jakarta.transaction.Transactional;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.transaction.support.TransactionTemplate;

@Slf4j
@Service
@RequiredArgsConstructor
public class AsyncWarehouseService {

    private final TransactionTemplate transactionTemplate;
    private final ExecutorService executorService;
    private final ItemRepository itemRepository;

    @Transactional // This annotation does nothing for async threads — demo purpose
    public List<CompletableFuture<ProcessingResult>> processWarehouseItemsAsync(List<String> skus) {
        return skus.stream()
                .map(sku -> CompletableFuture.supplyAsync(() -> {
                    //Just for demo purpose that user is not null there because of DelegatingSecurityContextExecutorService
                    final String user = demoSecurityContextInAsyncThread(sku);
                    demoTransactionNotWorkingInAsyncThread(sku);
                    return demoTransactionUsingTransactionTemplate(sku, user);
                }, executorService).exceptionally(ex -> {
                    log.error("Task failed totally: {}", ex.getMessage());
                    return new ProcessingResult(sku, false, ex.getMessage());
                }))
                .toList();
    }

    private ProcessingResult demoTransactionUsingTransactionTemplate(String sku, String user) {
        final Boolean result = transactionTemplate.execute(status -> {
            try {
                final Item item = itemRepository.findBySku(sku)
                        .orElseThrow(() -> new ItemNotFoundException(String.format("Item not found: %s", sku)));
                item.setQuantity(item.getQuantity() - 1);
                item.setUserName(user);
                itemRepository.save(item);
                log.info("Successfully updated database for SKU: {}", sku);
                return true;
            } catch (Exception e) {
                log.error("Failed to process SKU: {}", sku);
                //status.setRollbackOnly(); - is needed only when you don't throw an exception
                //if throw an exception then it will rollback automatically
                throw e;
            }
        });
        return new ProcessingResult(sku, Boolean.TRUE.equals(result), null);
    }

    private String demoSecurityContextInAsyncThread(String sku) {
        String user = Optional.of(SecurityContextHolder.getContext())
                .map(SecurityContext::getAuthentication)
                .map(Authentication::getName)
                .orElse(null);
        log.info("Processing SKU: {} by user: {}", sku, user);
        return user;
    }

    private void demoTransactionNotWorkingInAsyncThread(String sku) {
        try {
            TransactionAspectSupport.currentTransactionStatus();
            log.info("Transaction IS active for SKU: {}", sku);
        } catch (Exception e) {
            log.warn("Transaction is NULL for SKU: {} — @Transactional doesn't work in async threads", sku);
        }
    }

}

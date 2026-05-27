package com.art.concurrencyspringboot.warehouse;

import static org.assertj.core.api.Assertions.assertThat;

import com.art.concurrencyspringboot.dto.ProcessingResult;
import com.art.concurrencyspringboot.entity.Item;
import com.art.concurrencyspringboot.repository.ItemRepository;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

@SpringBootTest
class AsyncWarehouseServiceIntegrationTest {

    @Autowired
    private AsyncWarehouseService asyncWarehouseService;

    @Autowired
    private ItemRepository itemRepository;

    @BeforeEach
    void setUp() {
        itemRepository.deleteAll();

        itemRepository.save(createItem("SKU-001", 10));
        itemRepository.save(createItem("SKU-002", 20));
        itemRepository.save(createItem("SKU-003", 30));

        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("testUser", "password"));
    }

    @Test
    void shouldHandleNonExistentSkuWithoutAffectingOthers() {
        //Given
        List<String> skus = List.of("SKU-001", "NON-EXISTENT", "SKU-002");

        //When
        List<CompletableFuture<ProcessingResult>> futures = asyncWarehouseService.processWarehouseItemsAsync(skus);

        //Then
        List<ProcessingResult> results = futures.stream()
                .map(CompletableFuture::join)
                .toList();
        List<ProcessingResult> failed = results.stream()
                .filter(processingResult -> !processingResult.success())
                .toList();

        assertThat(failed).hasSize(1);
        assertThat(failed.get(0).sku()).isEqualTo("NON-EXISTENT");
        assertThat(failed.get(0).error()).contains("Item not found: NON-EXISTENT");

        assertThat(itemRepository.findBySku("SKU-001").get().getQuantity()).isEqualTo(9);
        assertThat(itemRepository.findBySku("SKU-002").get().getQuantity()).isEqualTo(19);
    }

    private Item createItem(String sku, int quantity) {
        Item item = new Item();
        item.setSku(sku);
        item.setQuantity(quantity);
        return item;
    }

}
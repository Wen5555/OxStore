package com.team.shop.service;

import com.team.shop.entity.Category;
import com.team.shop.entity.Product;
import com.team.shop.exception.BizException;
import com.team.shop.repository.AuctionSessionRepository;
import com.team.shop.repository.CategoryRepository;
import com.team.shop.repository.IntentRepository;
import com.team.shop.repository.OrderHistoryRepository;
import com.team.shop.repository.ProductRepository;
import com.team.shop.repository.ProductStatusEventRepository;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ProductServiceImplCatalogTest {
    private final ProductRepository products = mock(ProductRepository.class);
    private final ProductServiceImpl service = new ProductServiceImpl(
            products,
            mock(CategoryRepository.class),
            mock(IntentRepository.class),
            mock(OrderHistoryRepository.class),
            mock(ProductStatusEventRepository.class),
            mock(ImageStorageService.class),
            mock(AuctionSessionRepository.class));

    @Test
    void updatesCatalogFieldsWithoutChangingInventory() {
        Product product = product();
        when(products.findByIdForUpdate(1L)).thenReturn(Optional.of(product));
        when(products.existsBySkuAndIdNot("SKU-RED", 1L)).thenReturn(false);

        var result = service.update(1L, null, null, " SKU-RED ", "PHONE-X",
                Map.of("color", "red"), true);

        assertEquals("SKU-RED", result.sku());
        assertEquals("PHONE-X", result.spuCode());
        assertEquals(Map.of("color", "red"), result.attributes());
        assertEquals(true, result.requiresCustomization());
        assertEquals(5, product.getStock().intValue());
    }

    @Test
    void rejectsDuplicateSkuBeforeMutatingTheProduct() {
        Product product = product();
        String originalSku = product.getSku();
        when(products.findByIdForUpdate(1L)).thenReturn(Optional.of(product));
        when(products.existsBySkuAndIdNot("SKU-TAKEN", 1L)).thenReturn(true);

        assertThrows(BizException.class,
                () -> service.update(1L, null, null, "SKU-TAKEN", null, null, null));

        assertEquals(originalSku, product.getSku());
    }

    private Product product() {
        Category root = new Category("root", null);
        Category leaf = new Category("leaf", root);
        return Product.create("name", "description", new BigDecimal("1.00"), 5, leaf);
    }
}

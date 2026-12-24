package com.shopease.product.service;

import com.shopease.common.exception.BadRequestException;
import com.shopease.product.dto.StockRequest;
import com.shopease.product.model.Product;
import com.shopease.product.repository.ProductRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StockServiceTest {

    @Mock
    private ProductRepository productRepository;

    @InjectMocks
    private StockService stockService;

    @Test
    @DisplayName("products are always updated in ID order, so orders can't deadlock")
    void reserve_updatesInIdOrder() {
        when(productRepository.decreaseStock(anyLong(), anyInt())).thenReturn(1);

        stockService.reserve(List.of(new StockRequest.Item(9L, 1), new StockRequest.Item(2L, 4)));

        InOrder order = inOrder(productRepository);
        order.verify(productRepository).decreaseStock(2L, 4);
        order.verify(productRepository).decreaseStock(9L, 1);
    }

    @Test
    @DisplayName("short stock is rejected and names the product")
    void reserve_notEnoughStock_isRejected() {
        Product product = new Product();
        product.setName("Perfume");
        when(productRepository.decreaseStock(3L, 100)).thenReturn(0);
        when(productRepository.findById(3L)).thenReturn(Optional.of(product));

        assertThatThrownBy(() -> stockService.reserve(List.of(new StockRequest.Item(3L, 100))))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Perfume does not have enough stock");
    }
}

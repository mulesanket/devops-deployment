package com.shopease.product.service;

import com.shopease.common.exception.BadRequestException;
import com.shopease.product.dto.StockRequest;
import com.shopease.product.model.Product;
import com.shopease.product.repository.ProductRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;

@Service
public class StockService {

    private final ProductRepository productRepository;

    public StockService(ProductRepository productRepository) {
        this.productRepository = productRepository;
    }

    /** All-or-nothing: if any item is short, the exception rolls back the whole request. */
    @Transactional
    public void reserve(List<StockRequest.Item> items) {
        for (StockRequest.Item item : inLockOrder(items)) {
            // The stock check and the decrement are one UPDATE, so concurrent orders can't oversell.
            if (productRepository.decreaseStock(item.getProductId(), item.getQuantity()) == 0) {
                String name = productRepository.findById(item.getProductId())
                        .map(Product::getName)
                        .orElse("A product in your cart");
                throw new BadRequestException(name + " does not have enough stock. Please update your cart.");
            }
        }
    }

    @Transactional
    public void release(List<StockRequest.Item> items) {
        for (StockRequest.Item item : inLockOrder(items)) {
            productRepository.increaseStock(item.getProductId(), item.getQuantity());
        }
    }

    /** A fixed order means two orders with the same products can't deadlock each other. */
    private List<StockRequest.Item> inLockOrder(List<StockRequest.Item> items) {
        return items.stream()
                .sorted(Comparator.comparing(StockRequest.Item::getProductId))
                .toList();
    }
}

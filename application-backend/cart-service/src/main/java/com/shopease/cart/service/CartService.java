package com.shopease.cart.service;

import com.shopease.cart.client.ProductClient;
import com.shopease.cart.dto.*;
import com.shopease.cart.model.Cart;
import com.shopease.cart.model.CartItem;
import com.shopease.cart.repository.CartRepository;
import com.shopease.common.exception.BadRequestException;
import com.shopease.common.exception.ResourceNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Collectors;

@Service
public class CartService {

    private final CartRepository cartRepository;
    private final ProductClient productClient;
    private final TransactionTemplate transaction;

    public CartService(CartRepository cartRepository, ProductClient productClient, TransactionTemplate transaction) {
        this.cartRepository = cartRepository;
        this.productClient = productClient;
        this.transaction = transaction;
    }

    public CartDto getCart(String userEmail) {
        return toDto(cartRepository.findByUserEmail(userEmail).orElseGet(() -> {
            Cart cart = new Cart();
            cart.setUserEmail(userEmail);
            return cart;
        }));
    }

    // In both methods below the product lookup is a network call, so it finishes before the
    // transaction starts: it must not hold a database connection or the lock on the cart.

    public CartDto addToCart(String userEmail, AddToCartRequest request) {
        ProductClient.Product product = productClient.getProduct(request.getProductId());

        return transaction.execute(status -> {
            cartRepository.createIfMissing(userEmail);
            Cart cart = lockCart(userEmail);
            CartItem item = cart.getItems().stream()
                    .filter(i -> i.getProductId().equals(product.id()))
                    .findFirst()
                    .orElseGet(() -> {
                        CartItem newItem = new CartItem();
                        newItem.setCart(cart);
                        newItem.setProductId(product.id());
                        newItem.setQuantity(0);
                        cart.getItems().add(newItem);
                        return newItem;
                    });

            applyProduct(item, product, (long) item.getQuantity() + request.getQuantity());
            return saved(cart);
        });
    }

    public CartDto updateQuantity(String userEmail, Long itemId, UpdateQuantityRequest request) {
        Cart current = cartRepository.findByUserEmail(userEmail).orElseThrow(this::cartNotFound);
        ProductClient.Product product = productClient.getProduct(findItem(current, itemId).getProductId());

        return transaction.execute(status -> {
            Cart cart = lockCart(userEmail);
            applyProduct(findItem(cart, itemId), product, request.getQuantity());
            return saved(cart);
        });
    }

    @Transactional
    public CartDto removeItem(String userEmail, Long itemId) {
        Cart cart = lockCart(userEmail);
        cart.getItems().removeIf(item -> item.getId().equals(itemId));
        return saved(cart);
    }

    /** Removes the given items, or everything when itemIds is null. */
    @Transactional
    public void clearCart(String userEmail, List<Long> itemIds) {
        cartRepository.findForUpdate(userEmail).ifPresent(cart ->
                cart.getItems().removeIf(item -> itemIds == null || itemIds.contains(item.getId())));
    }

    /** Sets the quantity and refreshes name, image and price from the catalog. */
    private void applyProduct(CartItem item, ProductClient.Product product, long quantity) {
        if (quantity > product.stock()) {
            throw new BadRequestException(product.stock() == 0
                    ? product.name() + " is out of stock"
                    : "Only " + product.stock() + " of " + product.name() + " available");
        }
        item.setProductName(product.name());
        item.setImageUrl(product.imageUrl());
        item.setPrice(product.price());
        item.setQuantity((int) quantity);
    }

    private Cart lockCart(String userEmail) {
        return cartRepository.findForUpdate(userEmail).orElseThrow(this::cartNotFound);
    }

    private CartItem findItem(Cart cart, Long itemId) {
        return cart.getItems().stream()
                .filter(i -> i.getId().equals(itemId))
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Item not found in cart"));
    }

    private ResourceNotFoundException cartNotFound() {
        return new ResourceNotFoundException("Cart not found");
    }

    /** Writes the changes now, so that new items already have their ids in the response. */
    private CartDto saved(Cart cart) {
        cartRepository.flush();
        return toDto(cart);
    }

    private CartDto toDto(Cart cart) {
        CartDto dto = new CartDto();
        dto.setId(cart.getId());
        dto.setUserEmail(cart.getUserEmail());
        dto.setItems(cart.getItems().stream().map(item -> {
            CartItemDto itemDto = new CartItemDto();
            itemDto.setId(item.getId());
            itemDto.setProductId(item.getProductId());
            itemDto.setProductName(item.getProductName());
            itemDto.setImageUrl(item.getImageUrl());
            itemDto.setPrice(item.getPrice());
            itemDto.setQuantity(item.getQuantity());
            itemDto.setSubtotal(item.getPrice().multiply(BigDecimal.valueOf(item.getQuantity())));
            return itemDto;
        }).collect(Collectors.toList()));
        dto.setTotalPrice(dto.getItems().stream().map(CartItemDto::getSubtotal).reduce(BigDecimal.ZERO, BigDecimal::add));
        dto.setTotalItems(dto.getItems().stream().mapToInt(CartItemDto::getQuantity).sum());
        return dto;
    }
}

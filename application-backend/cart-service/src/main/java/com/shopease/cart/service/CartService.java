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

import java.math.BigDecimal;
import java.util.stream.Collectors;

@Service
public class CartService {

    private final CartRepository cartRepository;
    private final ProductClient productClient;

    public CartService(CartRepository cartRepository, ProductClient productClient) {
        this.cartRepository = cartRepository;
        this.productClient = productClient;
    }

    public CartDto getCart(String userEmail) {
        return toDto(cartRepository.findByUserEmail(userEmail).orElseGet(() -> newCart(userEmail)));
    }

    // Not @Transactional: the product lookup is a network call and must not hold a DB connection.
    public CartDto addToCart(String userEmail, AddToCartRequest request) {
        ProductClient.Product product = productClient.getProduct(request.getProductId());
        Cart cart = cartRepository.findByUserEmail(userEmail).orElseGet(() -> newCart(userEmail));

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
        return toDto(cartRepository.save(cart));
    }

    public CartDto updateQuantity(String userEmail, Long itemId, UpdateQuantityRequest request) {
        Cart cart = findCart(userEmail);
        CartItem item = cart.getItems().stream()
                .filter(i -> i.getId().equals(itemId))
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Item not found in cart"));

        applyProduct(item, productClient.getProduct(item.getProductId()), request.getQuantity());
        return toDto(cartRepository.save(cart));
    }

    @Transactional
    public CartDto removeItem(String userEmail, Long itemId) {
        Cart cart = findCart(userEmail);
        cart.getItems().removeIf(item -> item.getId().equals(itemId));
        return toDto(cartRepository.save(cart));
    }

    @Transactional
    public void clearCart(String userEmail) {
        cartRepository.findByUserEmail(userEmail).ifPresent(cart -> {
            cart.getItems().clear();
            cartRepository.save(cart);
        });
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

    private Cart findCart(String userEmail) {
        return cartRepository.findByUserEmail(userEmail)
                .orElseThrow(() -> new ResourceNotFoundException("Cart not found"));
    }

    private Cart newCart(String userEmail) {
        Cart cart = new Cart();
        cart.setUserEmail(userEmail);
        return cart;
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

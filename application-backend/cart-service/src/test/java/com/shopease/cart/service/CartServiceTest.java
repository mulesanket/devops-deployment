package com.shopease.cart.service;

import com.shopease.cart.client.ProductClient;
import com.shopease.cart.dto.AddToCartRequest;
import com.shopease.cart.dto.CartDto;
import com.shopease.cart.dto.UpdateQuantityRequest;
import com.shopease.cart.model.Cart;
import com.shopease.cart.model.CartItem;
import com.shopease.cart.repository.CartRepository;
import com.shopease.common.exception.BadRequestException;
import com.shopease.common.exception.ResourceNotFoundException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CartServiceTest {

    private static final String EMAIL = "alice@example.com";
    private static final ProductClient.Product WATCH =
            new ProductClient.Product(2L, "Smart Watch", new BigDecimal("199.99"), "/watch.jpg", 5);

    @Mock
    private CartRepository cartRepository;

    @Mock
    private ProductClient productClient;

    @InjectMocks
    private CartService cartService;

    @Test
    @DisplayName("name and price come from product-service")
    void addToCart_usesCatalogPrice() {
        when(productClient.getProduct(2L)).thenReturn(WATCH);
        when(cartRepository.findByUserEmail(EMAIL)).thenReturn(Optional.empty());
        when(cartRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        CartDto cart = cartService.addToCart(EMAIL, add(2L, 3));

        assertThat(cart.getItems()).singleElement().satisfies(item -> {
            assertThat(item.getProductName()).isEqualTo("Smart Watch");
            assertThat(item.getPrice()).isEqualByComparingTo("199.99");
        });
        assertThat(cart.getTotalPrice()).isEqualByComparingTo("599.97");
    }

    @Test
    @DisplayName("quantity already in the cart counts towards the stock limit")
    void addToCart_moreThanStock_isRejected() {
        when(productClient.getProduct(2L)).thenReturn(WATCH);
        when(cartRepository.findByUserEmail(EMAIL)).thenReturn(Optional.of(cartWithWatch(4)));

        assertThatThrownBy(() -> cartService.addToCart(EMAIL, add(2L, 2)))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Only 5 of Smart Watch available");
        verify(cartRepository, never()).save(any());
    }

    @Test
    @DisplayName("changing the quantity refreshes an outdated price")
    void updateQuantity_refreshesPrice() {
        Cart cart = cartWithWatch(1);
        cart.getItems().get(0).setPrice(new BigDecimal("0.01"));
        when(cartRepository.findByUserEmail(EMAIL)).thenReturn(Optional.of(cart));
        when(productClient.getProduct(2L)).thenReturn(WATCH);
        when(cartRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        UpdateQuantityRequest request = new UpdateQuantityRequest();
        request.setQuantity(2);

        assertThat(cartService.updateQuantity(EMAIL, 10L, request).getTotalPrice()).isEqualByComparingTo("399.98");
    }

    @Test
    @DisplayName("an unknown cart item is reported as not found")
    void updateQuantity_unknownItem_isNotFound() {
        when(cartRepository.findByUserEmail(EMAIL)).thenReturn(Optional.of(cartWithWatch(1)));

        assertThatThrownBy(() -> cartService.updateQuantity(EMAIL, 99L, new UpdateQuantityRequest()))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("viewing a cart that doesn't exist yet returns an empty one without saving it")
    void getCart_noCart_returnsEmpty() {
        when(cartRepository.findByUserEmail(EMAIL)).thenReturn(Optional.empty());

        CartDto cart = cartService.getCart(EMAIL);

        assertThat(cart.getItems()).isEmpty();
        assertThat(cart.getTotalPrice()).isEqualByComparingTo("0");
        verify(cartRepository, never()).save(any());
    }

    private AddToCartRequest add(Long productId, int quantity) {
        AddToCartRequest request = new AddToCartRequest();
        request.setProductId(productId);
        request.setQuantity(quantity);
        return request;
    }

    private Cart cartWithWatch(int quantity) {
        Cart cart = new Cart();
        cart.setUserEmail(EMAIL);
        cart.getItems().add(new CartItem(10L, cart, 2L, "Smart Watch", "/watch.jpg", new BigDecimal("199.99"), quantity));
        return cart;
    }
}

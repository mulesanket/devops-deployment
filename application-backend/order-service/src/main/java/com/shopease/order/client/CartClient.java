package com.shopease.order.client;

import com.shopease.common.exception.ServiceUnavailableException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.math.BigDecimal;
import java.util.List;

/** Calls cart-service on behalf of the logged-in user, passing their token along. */
@Component
public class CartClient {

    public record Cart(List<Item> items) {}

    public record Item(Long id, Long productId, String productName, String imageUrl, BigDecimal price, int quantity) {}

    private final RestClient restClient;

    public CartClient(RestClient.Builder builder, @Value("${app.cart-service.url}") String baseUrl) {
        this.restClient = builder.baseUrl(baseUrl).build();
    }

    public List<Item> getItems(String token) {
        try {
            Cart cart = restClient.get().uri("/api/cart")
                    .headers(h -> h.setBearerAuth(token))
                    .retrieve()
                    .body(Cart.class);
            return cart == null || cart.items() == null ? List.of() : cart.items();
        } catch (RestClientException e) {
            throw new ServiceUnavailableException("Your cart is temporarily unavailable. Please try again.", e);
        }
    }

    /** Removes only these items, so anything added while the order was being placed stays in the cart. */
    public void removeItems(String token, List<Long> itemIds) {
        restClient.delete()
                .uri(uri -> uri.path("/api/cart").queryParam("itemIds", itemIds.toArray()).build())
                .headers(h -> h.setBearerAuth(token))
                .retrieve()
                .toBodilessEntity();
    }
}

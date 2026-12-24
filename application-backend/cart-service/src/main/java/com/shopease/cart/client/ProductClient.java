package com.shopease.cart.client;

import com.shopease.common.exception.ResourceNotFoundException;
import com.shopease.common.exception.ServiceUnavailableException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.math.BigDecimal;

/** Reads product details from product-service, the only trusted source for prices. */
@Component
public class ProductClient {

    public record Product(Long id, String name, BigDecimal price, String imageUrl, int stock) {}

    private final RestClient restClient;

    public ProductClient(RestClient.Builder builder, @Value("${app.product-service.url}") String baseUrl) {
        this.restClient = builder.baseUrl(baseUrl).build();
    }

    public Product getProduct(Long productId) {
        try {
            return restClient.get().uri("/api/products/{id}", productId).retrieve().body(Product.class);
        } catch (HttpClientErrorException.NotFound e) {
            throw new ResourceNotFoundException("This product is no longer available");
        } catch (RestClientException e) {
            throw new ServiceUnavailableException("Products are temporarily unavailable. Please try again.", e);
        }
    }
}

package com.shopease.order.client;

import com.shopease.common.dto.ApiResponse;
import com.shopease.common.exception.BadRequestException;
import com.shopease.common.exception.ServiceUnavailableException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.List;

/** Reserves and releases stock through product-service's internal endpoints. */
@Component
public class StockClient {

    public record Item(Long productId, int quantity) {}

    private record StockRequest(List<Item> items) {}

    private final RestClient restClient;

    public StockClient(RestClient.Builder builder, @Value("${app.product-service.url}") String baseUrl) {
        this.restClient = builder.baseUrl(baseUrl).build();
    }

    public void reserve(List<Item> items) {
        try {
            post("/internal/stock/reserve", items);
        } catch (HttpClientErrorException.BadRequest e) {
            ApiResponse body = e.getResponseBodyAs(ApiResponse.class);
            throw new BadRequestException(body != null ? body.getMessage() : "Not enough stock");
        } catch (RestClientException e) {
            throw new ServiceUnavailableException("Could not check stock. Please try again.", e);
        }
    }

    public void release(List<Item> items) {
        post("/internal/stock/release", items);
    }

    private void post(String path, List<Item> items) {
        restClient.post().uri(path)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new StockRequest(items))
                .retrieve()
                .toBodilessEntity();
    }
}

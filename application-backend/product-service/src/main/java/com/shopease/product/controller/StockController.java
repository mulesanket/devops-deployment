package com.shopease.product.controller;

import com.shopease.common.dto.ApiResponse;
import com.shopease.product.dto.StockRequest;
import com.shopease.product.service.StockService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * Service-to-service stock endpoints, called by order-service.
 * They sit outside /api on purpose: the Ingress only routes /api/* paths,
 * so these are reachable inside the cluster but not from the internet.
 */
@RestController
@RequestMapping("/internal/stock")
public class StockController {

    private final StockService stockService;

    public StockController(StockService stockService) {
        this.stockService = stockService;
    }

    @PostMapping("/reserve")
    public ResponseEntity<ApiResponse> reserve(@Valid @RequestBody StockRequest request) {
        stockService.reserve(request.getItems());
        return ResponseEntity.ok(new ApiResponse(true, "Stock reserved"));
    }

    @PostMapping("/release")
    public ResponseEntity<ApiResponse> release(@Valid @RequestBody StockRequest request) {
        stockService.release(request.getItems());
        return ResponseEntity.ok(new ApiResponse(true, "Stock released"));
    }
}

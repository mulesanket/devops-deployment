package com.shopease.product.controller;

import com.shopease.common.dto.ApiResponse;
import com.shopease.product.dto.CategoryDto;
import com.shopease.product.dto.CreateProductRequest;
import com.shopease.product.dto.ProductDto;
import com.shopease.product.service.CategoryService;
import com.shopease.product.service.ProductService;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * Catalog write endpoints. Disabled by default because this service has no
 * authentication: anyone who can reach it could edit products. Do not set
 * app.catalog.writes-enabled=true on a public environment until an admin role exists.
 */
@RestController
@ConditionalOnProperty(name = "app.catalog.writes-enabled", havingValue = "true")
public class CatalogAdminController {

    private final ProductService productService;
    private final CategoryService categoryService;

    public CatalogAdminController(ProductService productService, CategoryService categoryService) {
        this.productService = productService;
        this.categoryService = categoryService;
    }

    @PostMapping("/api/products")
    public ResponseEntity<ProductDto> createProduct(@Valid @RequestBody CreateProductRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(productService.createProduct(request));
    }

    @PutMapping("/api/products/{id}")
    public ResponseEntity<ProductDto> updateProduct(@PathVariable Long id,
                                                     @Valid @RequestBody CreateProductRequest request) {
        return ResponseEntity.ok(productService.updateProduct(id, request));
    }

    @DeleteMapping("/api/products/{id}")
    public ResponseEntity<ApiResponse> deleteProduct(@PathVariable Long id) {
        productService.deleteProduct(id);
        return ResponseEntity.ok(new ApiResponse(true, "Product deleted successfully"));
    }

    @PostMapping("/api/categories")
    public ResponseEntity<CategoryDto> createCategory(@RequestParam String name,
                                                       @RequestParam(required = false) String description,
                                                       @RequestParam(required = false) String imageUrl) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(categoryService.createCategory(name, description, imageUrl));
    }
}

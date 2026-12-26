package com.shopease.order.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class OrderDto {
    private Long id;
    private String userEmail;
    private String status;
    private List<OrderItemDto> items;
    private BigDecimal totalPrice;
    private int totalItems;

    // Shipping
    private String shippingName;
    private String shippingAddress;
    private String shippingCity;
    private String shippingState;
    private String shippingZip;
    private String shippingPhone;

    // Sent as UTC with a "Z", so the browser can show the customer's own local time
    private Instant createdAt;
    private Instant updatedAt;
}

package com.shopease.order.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class PlaceOrderRequest {

    @NotBlank(message = "Full name is required")
    @Size(max = 255, message = "Full name is too long")
    private String shippingName;

    @NotBlank(message = "Address is required")
    @Size(max = 255, message = "Address is too long")
    private String shippingAddress;

    @NotBlank(message = "City is required")
    @Size(max = 255, message = "City is too long")
    private String shippingCity;

    @NotBlank(message = "State is required")
    @Size(max = 255, message = "State is too long")
    private String shippingState;

    @NotBlank(message = "ZIP code is required")
    @Size(max = 255, message = "ZIP code is too long")
    private String shippingZip;

    @NotBlank(message = "Phone number is required")
    @Size(max = 255, message = "Phone number is too long")
    private String shippingPhone;
}

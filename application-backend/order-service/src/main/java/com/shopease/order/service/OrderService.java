package com.shopease.order.service;

import com.shopease.common.exception.BadRequestException;
import com.shopease.common.exception.ResourceNotFoundException;
import com.shopease.order.client.CartClient;
import com.shopease.order.client.StockClient;
import com.shopease.order.dto.*;
import com.shopease.order.model.Order;
import com.shopease.order.model.OrderItem;
import com.shopease.order.model.OrderStatus;
import com.shopease.order.repository.OrderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Collectors;

@Service
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    private final OrderRepository orderRepository;
    private final CartClient cartClient;
    private final StockClient stockClient;

    public OrderService(OrderRepository orderRepository, CartClient cartClient, StockClient stockClient) {
        this.orderRepository = orderRepository;
        this.cartClient = cartClient;
        this.stockClient = stockClient;
    }

    // Not @Transactional: the calls to other services must not hold a DB connection.
    // Saving the order and its items is a single transaction inside save().
    public OrderDto placeOrder(String userEmail, String token, PlaceOrderRequest request) {
        List<CartClient.Item> cartItems = cartClient.getItems(token);
        if (cartItems.isEmpty()) {
            throw new BadRequestException("Your cart is empty. Add items before placing an order.");
        }

        Order order = buildOrder(userEmail, request, cartItems);
        List<StockClient.Item> stockItems = stockItems(order);

        stockClient.reserve(stockItems);
        try {
            order = orderRepository.save(order);
        } catch (RuntimeException e) {
            releaseStock(stockItems, "saving the order failed");
            throw e;
        }

        try {
            cartClient.clear(token);
        } catch (Exception e) {
            // The order is already placed, so this must not fail the request.
            log.warn("Order {} was placed but the cart could not be cleared", order.getId(), e);
        }

        return toDto(order);
    }

    public List<OrderDto> getOrders(String userEmail) {
        return orderRepository.findByUserEmailOrderByCreatedAtDesc(userEmail)
                .stream()
                .map(this::toDto)
                .collect(Collectors.toList());
    }

    public OrderDto getOrderById(String userEmail, Long orderId) {
        return toDto(findOrder(userEmail, orderId));
    }

    public OrderDto cancelOrder(String userEmail, Long orderId) {
        Order order = findOrder(userEmail, orderId);

        if (orderRepository.cancelIfOpen(orderId) == 0) {
            OrderStatus current = findOrder(userEmail, orderId).getStatus();
            throw new BadRequestException("Cannot cancel an order that is already " + current.name().toLowerCase());
        }

        releaseStock(stockItems(order), "order " + orderId + " was cancelled");
        return toDto(findOrder(userEmail, orderId));
    }

    private Order findOrder(String userEmail, Long orderId) {
        return orderRepository.findByIdAndUserEmail(orderId, userEmail)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found"));
    }

    private Order buildOrder(String userEmail, PlaceOrderRequest request, List<CartClient.Item> cartItems) {
        Order order = new Order();
        order.setUserEmail(userEmail);
        order.setStatus(OrderStatus.CONFIRMED);
        order.setShippingName(request.getShippingName());
        order.setShippingAddress(request.getShippingAddress());
        order.setShippingCity(request.getShippingCity());
        order.setShippingState(request.getShippingState());
        order.setShippingZip(request.getShippingZip());
        order.setShippingPhone(request.getShippingPhone());

        BigDecimal totalPrice = BigDecimal.ZERO;
        int totalItems = 0;
        for (CartClient.Item item : cartItems) {
            OrderItem orderItem = new OrderItem();
            orderItem.setOrder(order);
            orderItem.setProductId(item.productId());
            orderItem.setProductName(item.productName());
            orderItem.setImageUrl(item.imageUrl());
            orderItem.setPrice(item.price());
            orderItem.setQuantity(item.quantity());
            orderItem.setSubtotal(item.price().multiply(BigDecimal.valueOf(item.quantity())));
            order.getItems().add(orderItem);

            totalPrice = totalPrice.add(orderItem.getSubtotal());
            totalItems += item.quantity();
        }
        order.setTotalPrice(totalPrice);
        order.setTotalItems(totalItems);
        return order;
    }

    private List<StockClient.Item> stockItems(Order order) {
        return order.getItems().stream()
                .map(i -> new StockClient.Item(i.getProductId(), i.getQuantity()))
                .toList();
    }

    /** Best-effort: a failure is logged with the items so stock can be corrected by hand. */
    private void releaseStock(List<StockClient.Item> items, String reason) {
        try {
            stockClient.release(items);
        } catch (Exception e) {
            log.error("Could not release stock after {}: {}", reason, items, e);
        }
    }

    private OrderDto toDto(Order order) {
        OrderDto dto = new OrderDto();
        dto.setId(order.getId());
        dto.setUserEmail(order.getUserEmail());
        dto.setStatus(order.getStatus().name());
        dto.setTotalPrice(order.getTotalPrice());
        dto.setTotalItems(order.getTotalItems());
        dto.setShippingName(order.getShippingName());
        dto.setShippingAddress(order.getShippingAddress());
        dto.setShippingCity(order.getShippingCity());
        dto.setShippingState(order.getShippingState());
        dto.setShippingZip(order.getShippingZip());
        dto.setShippingPhone(order.getShippingPhone());
        dto.setCreatedAt(order.getCreatedAt());
        dto.setUpdatedAt(order.getUpdatedAt());
        dto.setItems(order.getItems().stream().map(item -> {
            OrderItemDto itemDto = new OrderItemDto();
            itemDto.setId(item.getId());
            itemDto.setProductId(item.getProductId());
            itemDto.setProductName(item.getProductName());
            itemDto.setImageUrl(item.getImageUrl());
            itemDto.setPrice(item.getPrice());
            itemDto.setQuantity(item.getQuantity());
            itemDto.setSubtotal(item.getSubtotal());
            return itemDto;
        }).collect(Collectors.toList()));
        return dto;
    }
}

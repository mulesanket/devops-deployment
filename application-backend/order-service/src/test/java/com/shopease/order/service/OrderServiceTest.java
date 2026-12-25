package com.shopease.order.service;

import com.shopease.common.exception.BadRequestException;
import com.shopease.common.exception.ResourceAlreadyExistsException;
import com.shopease.common.exception.ServiceUnavailableException;
import com.shopease.order.client.CartClient;
import com.shopease.order.client.StockClient;
import com.shopease.order.dto.OrderDto;
import com.shopease.order.dto.PlaceOrderRequest;
import com.shopease.order.model.Order;
import com.shopease.order.model.OrderItem;
import com.shopease.order.model.OrderStatus;
import com.shopease.order.repository.OrderRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    private static final String EMAIL = "alice@example.com";
    private static final String TOKEN = "token";
    private static final List<CartClient.Item> CART =
            List.of(new CartClient.Item(10L, 1L, "Wireless Headphones", "/h.jpg", new BigDecimal("79.99"), 3));
    private static final List<Long> CART_ITEM_IDS = List.of(10L);
    private static final List<StockClient.Item> STOCK = List.of(new StockClient.Item(1L, 3));

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private CartClient cartClient;

    @Mock
    private StockClient stockClient;

    @InjectMocks
    private OrderService orderService;

    @Test
    @DisplayName("placing an order reserves stock, saves exact totals and empties the cart")
    void placeOrder_success() {
        when(cartClient.getItems(TOKEN)).thenReturn(CART);
        when(orderRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        OrderDto order = orderService.placeOrder(EMAIL, TOKEN, new PlaceOrderRequest());

        assertThat(order.getTotalPrice()).isEqualByComparingTo("239.97");
        assertThat(order.getStatus()).isEqualTo("CONFIRMED");
        verify(stockClient).reserve(STOCK);
        verify(cartClient).removeItems(TOKEN, CART_ITEM_IDS);
    }

    @Test
    @DisplayName("an empty cart is rejected before touching stock")
    void placeOrder_emptyCart_isRejected() {
        when(cartClient.getItems(TOKEN)).thenReturn(List.of());

        assertThatThrownBy(() -> orderService.placeOrder(EMAIL, TOKEN, new PlaceOrderRequest()))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("cart is empty");
        verify(stockClient, never()).reserve(any());
    }

    @Test
    @DisplayName("no order is saved when stock is short")
    void placeOrder_noStock_savesNothing() {
        when(cartClient.getItems(TOKEN)).thenReturn(CART);
        doThrow(new BadRequestException("Not enough stock")).when(stockClient).reserve(STOCK);

        assertThatThrownBy(() -> orderService.placeOrder(EMAIL, TOKEN, new PlaceOrderRequest()))
                .isInstanceOf(BadRequestException.class);
        verify(orderRepository, never()).save(any());
    }

    @Test
    @DisplayName("when saving fails, the stock is returned and the cart is kept")
    void placeOrder_saveFails_releasesStock() {
        when(cartClient.getItems(TOKEN)).thenReturn(CART);
        when(orderRepository.save(any())).thenThrow(new DataIntegrityViolationException("not a repeated order"));

        assertThatThrownBy(() -> orderService.placeOrder(EMAIL, TOKEN, new PlaceOrderRequest()))
                .isInstanceOf(DataIntegrityViolationException.class);
        verify(stockClient).release(STOCK);
        verify(cartClient, never()).removeItems(any(), any());
    }

    @Test
    @DisplayName("the order still succeeds when the cart can't be emptied")
    void placeOrder_clearFails_stillSucceeds() {
        when(cartClient.getItems(TOKEN)).thenReturn(CART);
        when(orderRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        doThrow(new ServiceUnavailableException("down", null)).when(cartClient).removeItems(TOKEN, CART_ITEM_IDS);

        assertThat(orderService.placeOrder(EMAIL, TOKEN, new PlaceOrderRequest()).getTotalItems()).isEqualTo(3);
    }

    @Test
    @DisplayName("cart items that were already ordered can't be ordered again")
    void placeOrder_repeated_isRejected() {
        when(cartClient.getItems(TOKEN)).thenReturn(CART);
        when(orderRepository.findOrderedCartItemIds(CART_ITEM_IDS)).thenReturn(CART_ITEM_IDS);

        assertThatThrownBy(() -> orderService.placeOrder(EMAIL, TOKEN, new PlaceOrderRequest()))
                .isInstanceOf(ResourceAlreadyExistsException.class);
        verify(stockClient, never()).reserve(any());
        verify(cartClient).removeItems(TOKEN, CART_ITEM_IDS);
    }

    @Test
    @DisplayName("of two identical orders at the same moment, the second gives its stock back")
    void placeOrder_repeatedAtTheSameMoment_releasesStock() {
        when(cartClient.getItems(TOKEN)).thenReturn(CART);
        when(orderRepository.findOrderedCartItemIds(CART_ITEM_IDS)).thenReturn(List.of(), CART_ITEM_IDS);
        when(orderRepository.save(any())).thenThrow(new DataIntegrityViolationException("duplicate cart_item_id"));

        assertThatThrownBy(() -> orderService.placeOrder(EMAIL, TOKEN, new PlaceOrderRequest()))
                .isInstanceOf(ResourceAlreadyExistsException.class);
        verify(stockClient).release(STOCK);
    }

    @Test
    @DisplayName("cancelling returns the stock")
    void cancelOrder_releasesStock() {
        when(orderRepository.findByIdAndUserEmail(7L, EMAIL)).thenReturn(Optional.of(order(OrderStatus.CONFIRMED)));
        when(orderRepository.cancelIfOpen(7L)).thenReturn(1);

        orderService.cancelOrder(EMAIL, 7L);

        verify(stockClient).release(STOCK);
    }

    @Test
    @DisplayName("cancelling twice doesn't return the stock twice")
    void cancelOrder_alreadyCancelled_isRejected() {
        when(orderRepository.findByIdAndUserEmail(7L, EMAIL)).thenReturn(Optional.of(order(OrderStatus.CANCELLED)));
        when(orderRepository.cancelIfOpen(7L)).thenReturn(0);

        assertThatThrownBy(() -> orderService.cancelOrder(EMAIL, 7L))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("already cancelled");
        verify(stockClient, never()).release(any());
    }

    private Order order(OrderStatus status) {
        Order order = new Order();
        order.setId(7L);
        order.setUserEmail(EMAIL);
        order.setStatus(status);
        order.setTotalPrice(new BigDecimal("239.97"));
        OrderItem item = new OrderItem();
        item.setProductId(1L);
        item.setQuantity(3);
        order.getItems().add(item);
        return order;
    }
}

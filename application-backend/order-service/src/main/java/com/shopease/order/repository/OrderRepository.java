package com.shopease.order.repository;

import com.shopease.order.model.Order;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

public interface OrderRepository extends JpaRepository<Order, Long> {

    @EntityGraph(attributePaths = "items")
    List<Order> findByUserEmailOrderByCreatedAtDesc(String userEmail);

    Optional<Order> findByIdAndUserEmail(Long id, String userEmail);

    /** The given cart items that are already part of an order. */
    @Query("SELECT i.cartItemId FROM Order o JOIN o.items i WHERE i.cartItemId IN :cartItemIds")
    List<Long> findOrderedCartItemIds(@Param("cartItemIds") List<Long> cartItemIds);

    /** Returns 1 for exactly one caller, so two cancel requests can't both return the stock. */
    @Modifying
    @Transactional
    @Query("UPDATE Order o SET o.status = com.shopease.order.model.OrderStatus.CANCELLED, " +
           "o.updatedAt = local datetime " +
           "WHERE o.id = :id AND o.status IN (com.shopease.order.model.OrderStatus.PENDING, " +
           "com.shopease.order.model.OrderStatus.CONFIRMED, com.shopease.order.model.OrderStatus.PROCESSING)")
    int cancelIfOpen(@Param("id") Long id);
}

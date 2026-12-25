package com.shopease.cart.repository;

import com.shopease.cart.model.Cart;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface CartRepository extends JpaRepository<Cart, Long> {

    Optional<Cart> findByUserEmail(String userEmail);

    /** Locks the cart until the transaction ends, so simultaneous changes to one cart run one at a time. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Cart c WHERE c.userEmail = :userEmail")
    Optional<Cart> findForUpdate(@Param("userEmail") String userEmail);

    /** Does nothing if the user already has a cart, even when two first requests arrive together. */
    @Modifying
    @Query(value = "INSERT INTO carts (user_email, created_at, updated_at) " +
                   "VALUES (:userEmail, LOCALTIMESTAMP, LOCALTIMESTAMP) ON CONFLICT DO NOTHING", nativeQuery = true)
    void createIfMissing(@Param("userEmail") String userEmail);
}

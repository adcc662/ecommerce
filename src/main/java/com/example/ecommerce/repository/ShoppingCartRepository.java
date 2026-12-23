package com.example.ecommerce.repository;

import com.example.ecommerce.models.entity.ShoppingCart;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface ShoppingCartRepository extends JpaRepository<ShoppingCart, Long> {
    List<ShoppingCart> findByUserId(Long userId);
    Optional<ShoppingCart> findByUserIdAndProductId(Long userId, Long productId);
    void deleteByUserId(Long userId);

    @Modifying
    @Query("DELETE FROM ShoppingCart c WHERE c.user.id = :userId AND c.product.id IN :productIds")
    void deleteProducts(@Param("userId") Long userId, @Param("productIds") Collection<Long> productIds);
}

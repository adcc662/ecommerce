package com.example.ecommerce.repository;

import com.example.ecommerce.models.entity.Order;
import com.example.ecommerce.models.enums.OrderStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public interface OrderRepository extends JpaRepository<Order, Long> {
    Optional<Order> findByOrderNumber(String orderNumber);
    Optional<Order> findByIdAndUserId(Long id, Long userId);
    Optional<Order> findByUserIdAndIdempotencyKey(Long userId, String idempotencyKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM Order o WHERE o.id = :id")
    Optional<Order> findByIdForUpdate(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM Order o WHERE o.id = :id AND o.user.id = :userId")
    Optional<Order> findByIdAndUserIdForUpdate(@Param("id") Long id, @Param("userId") Long userId);
    List<Order> findByUserId(Long userId);
    Page<Order> findByOrderStatus(OrderStatus orderStatus, Pageable pageable);
    Page<Order> findByUserId(Long userId, Pageable pageable);

    long countByUserIdAndOrderStatus(Long userId, OrderStatus orderStatus);

    /**
     * Ids of unpaid orders created before the cutoff, in id order after afterId (keyset paging).
     * Orders waiting for an offline payment are listed only if created before the earlier offlineCutoff.
     */
    @Query("""
            SELECT o.id FROM Order o
            WHERE o.orderStatus = OrderStatus.PENDING AND o.id > :afterId AND o.createdAt < :cutoff
              AND (o.createdAt < :offlineCutoff OR NOT EXISTS (
                  SELECT 1 FROM Payment p
                  WHERE p.order = o AND p.paymentStatus = PaymentStatus.PENDING AND p.paymentMethod.isOffline = true))
            ORDER BY o.id
            """)
    List<Long> findExpiredPendingIds(@Param("cutoff") Instant cutoff, @Param("offlineCutoff") Instant offlineCutoff,
                                     @Param("afterId") long afterId, Pageable pageable);
}

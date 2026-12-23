package com.example.ecommerce.repository;

import com.example.ecommerce.models.entity.OrderItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface OrderItemRepository extends JpaRepository<OrderItem, Long> {
    List<OrderItem> findByOrderId(Long orderId);

    List<OrderItem> findByOrderIdIn(Collection<Long> orderIds);

    /** Units held by the customer's unpaid orders. */
    @Query("SELECT COALESCE(SUM(i.quantity), 0) FROM OrderItem i "
            + "WHERE i.order.user.id = :userId AND i.order.orderStatus = OrderStatus.PENDING")
    long countPendingUnits(@Param("userId") Long userId);
    List<OrderItem> findByProductId(Long productId);
}

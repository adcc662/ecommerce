package com.example.ecommerce.repository;

import com.example.ecommerce.models.entity.Payment;
import com.example.ecommerce.models.enums.PaymentStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface PaymentRepository extends JpaRepository<Payment, Long> {
    List<Payment> findByOrderId(Long orderId);
    List<Payment> findByOrderIdIn(Collection<Long> orderIds);
    List<Payment> findByOrderIdAndPaymentStatus(Long orderId, PaymentStatus status);

    /** The order id alone, so callers can lock the order before loading the payment. */
    @Query("SELECT p.order.id FROM Payment p WHERE p.id = :id")
    Optional<Long> findOrderIdById(@Param("id") Long id);

    boolean existsByOrderIdAndPaymentStatusIn(Long orderId, Collection<PaymentStatus> statuses);
    boolean existsByOrderIdAndPaymentStatusAndPaymentMethodIsOfflineTrue(Long orderId, PaymentStatus status);
    Optional<Payment> findByTransactionId(String transactionId);
    Page<Payment> findByPaymentStatus(PaymentStatus paymentStatus, Pageable pageable);
}

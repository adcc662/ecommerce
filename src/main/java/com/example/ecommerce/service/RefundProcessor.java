package com.example.ecommerce.service;

import com.example.ecommerce.models.entity.Payment;
import com.example.ecommerce.models.enums.PaymentStatus;
import com.example.ecommerce.payment.PaymentGateway;
import com.example.ecommerce.payment.PaymentRefund;
import com.example.ecommerce.repository.OrderRepository;
import com.example.ecommerce.repository.PaymentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Asks the payment provider to return the money of payments that wait for it (REFUND_PENDING). Call it after the
 * change that caused the refund is committed: the provider is never called inside a transaction.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RefundProcessor {

    private final PaymentRepository paymentRepository;
    private final OrderRepository orderRepository;
    private final PaymentGateway paymentGateway;
    private final TransactionOperations transactions;

    /** Sends the refunds the order still owes. One that fails is logged and stays REFUND_PENDING, to be repeated. */
    @Transactional(propagation = Propagation.NEVER)
    public void refundOrder(Long orderId) {
        for (Payment payment : paymentRepository.findByOrderIdAndPaymentStatus(orderId, PaymentStatus.REFUND_PENDING)) {
            Long paymentId = payment.getId();
            try {
                paymentGateway.refund(new PaymentRefund(
                        paymentId, payment.getTransactionId(), payment.getAmount(), payment.getCurrency()));
                transactions.executeWithoutResult(tx -> markRefunded(orderId, paymentId));
            } catch (RuntimeException ex) {
                log.error("The refund of payment {} is not confirmed; it stays REFUND_PENDING", paymentId, ex);
            }
        }
    }

    private void markRefunded(Long orderId, Long paymentId) {
        // Every status change of an order or its payments locks the order first
        orderRepository.findByIdForUpdate(orderId);
        paymentRepository.findById(paymentId).ifPresent(payment -> {
            payment.setPaymentStatus(PaymentStatus.REFUNDED);
            paymentRepository.save(payment);
        });
    }
}

package com.example.ecommerce.payment;

import java.math.BigDecimal;

/**
 * What a provider needs to return the money of a payment.
 *
 * @param paymentId the same for every attempt to refund this payment, so it can serve as an idempotency key
 */
public record PaymentRefund(Long paymentId, String transactionId, BigDecimal amount, String currency) {
}

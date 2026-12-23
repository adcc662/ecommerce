package com.example.ecommerce.payment;

import java.math.BigDecimal;

/**
 * What a provider needs to start a payment.
 *
 * @param paymentId unique per attempt, so it can serve as the provider's idempotency key
 */
public record PaymentCharge(Long paymentId, String orderNumber, String method, BigDecimal amount, String currency) {
}

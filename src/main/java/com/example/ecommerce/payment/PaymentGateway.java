package com.example.ecommerce.payment;

/**
 * A payment provider. Implement this (for example for Stripe) and register it as a {@code @Primary} bean to take
 * precedence over {@link ManualPaymentGateway}. Neither method is called inside a database transaction, so a slow
 * provider holds no row locks or connections.
 */
public interface PaymentGateway {

    /**
     * Starts a payment. Throw only when it is certain that no money was taken: the payment is then marked failed and
     * the customer may pay again. If the outcome is unknown, for example after a timeout, return PENDING.
     */
    PaymentInitiation initiate(PaymentCharge charge);

    /**
     * Returns the money of a payment. Throw when that is not certain: the refund is then repeated later, so repeating
     * it must not return the money twice.
     */
    void refund(PaymentRefund refund);
}

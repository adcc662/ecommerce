package com.example.ecommerce.payment;

import com.example.ecommerce.models.enums.PaymentStatus;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Records the payment as pending without contacting a provider; an admin then
 * marks it completed, failed or refunded. A provider gateway marked {@code @Primary}
 * takes precedence over this one.
 */
@Component
public class ManualPaymentGateway implements PaymentGateway {

    @Override
    public PaymentInitiation initiate(PaymentCharge charge) {
        return new PaymentInitiation("MANUAL-" + UUID.randomUUID(), PaymentStatus.PENDING);
    }

    /** Nothing to call: whoever refunds or cancels the order returns the money by hand. */
    @Override
    public void refund(PaymentRefund refund) {
    }
}

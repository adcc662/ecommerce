package com.example.ecommerce.models.enums;

public enum PaymentStatus {
    PENDING,
    COMPLETED,
    FAILED,
    /** The money must go back but the provider has not confirmed it yet. Set by the application, never by hand. */
    REFUND_PENDING,
    REFUNDED;

    /** Whether an admin may ask for the change. Asking for REFUNDED again repeats a refund that failed. */
    public boolean canTransitionTo(PaymentStatus next) {
        return switch (this) {
            case PENDING -> next == COMPLETED || next == FAILED;
            case COMPLETED, REFUND_PENDING -> next == REFUNDED;
            case FAILED, REFUNDED -> false;
        };
    }
}

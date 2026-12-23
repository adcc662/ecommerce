package com.example.ecommerce.models.dto.response;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

/** What the customer sees of a payment, plus the order number and customer it belongs to. */
public record AdminPaymentResponse(
        @JsonUnwrapped PaymentResponse payment,
        String orderNumber,
        String customerEmail) {
}

package com.example.ecommerce.models.dto.response;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

import java.util.List;

/** What the customer sees of an order, plus who the customer is and how the order is paid. */
public record AdminOrderResponse(
        @JsonUnwrapped OrderResponse order,
        CustomerResponse customer,
        List<PaymentResponse> payments) {
}

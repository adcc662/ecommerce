package com.example.ecommerce.models.dto.response;

/** @param offline paid outside the application, so the order waits longer before it is cancelled */
public record PaymentMethodResponse(Long id, String name, boolean offline) {
}

package com.example.ecommerce.models.dto.response;

/** The customer of an order, as admins see them. */
public record CustomerResponse(Long id, String email, String firstName, String lastName, String phone) {
}

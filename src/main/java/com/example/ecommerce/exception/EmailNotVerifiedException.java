package com.example.ecommerce.exception;

/** The customer has to verify their email address first (HTTP 403). */
public class EmailNotVerifiedException extends RuntimeException {

    public EmailNotVerifiedException(String message) {
        super(message);
    }
}

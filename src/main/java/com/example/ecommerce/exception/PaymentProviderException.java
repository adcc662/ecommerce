package com.example.ecommerce.exception;

/** The payment provider did not start the payment, and no money was taken (HTTP 502). */
public class PaymentProviderException extends RuntimeException {

    public PaymentProviderException(String message, Throwable cause) {
        super(message, cause);
    }
}

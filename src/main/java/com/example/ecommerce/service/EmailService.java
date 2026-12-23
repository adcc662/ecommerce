package com.example.ecommerce.service;

public interface EmailService {

    /** Sends the reset link for the token. Delivery is asynchronous and failures are logged, not thrown. */
    void sendPasswordResetEmail(String to, String token);

    /** Sends the verification link for the token, asynchronously and best-effort like the reset link. */
    void sendVerificationEmail(String to, String token);
}

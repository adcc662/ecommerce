package com.example.ecommerce.service;

import com.example.ecommerce.models.dto.request.LoginRequest;
import com.example.ecommerce.models.dto.request.RegisterRequest;
import com.example.ecommerce.models.dto.response.AuthResponse;

public interface AuthService {
    /** Creates the account and emails a verification link. Attempts are limited per client address. */
    AuthResponse register(RegisterRequest request, String clientIp);
    AuthResponse login(LoginRequest request, String clientIp);

    void logoutEverywhere(String email);

    /** Emails a reset link when the email belongs to an active user; does nothing visible otherwise. */
    void requestPasswordReset(String email);

    /** Marks the token's account as verified. */
    void verifyEmail(String token);

    /** Emails a new verification link to an active unverified user; does nothing visible otherwise. */
    void resendVerification(String email);

    /** Sets a new password using a reset token and revokes every token issued before. */
    void resetPassword(String token, String newPassword);
}

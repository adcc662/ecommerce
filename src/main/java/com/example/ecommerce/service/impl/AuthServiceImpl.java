package com.example.ecommerce.service.impl;

import com.example.ecommerce.exception.EmailAlreadyExistsException;
import com.example.ecommerce.exception.InvalidTokenException;
import com.example.ecommerce.exception.ResourceNotFoundException;
import com.example.ecommerce.models.dto.request.LoginRequest;
import com.example.ecommerce.models.dto.request.RegisterRequest;
import com.example.ecommerce.models.dto.response.AuthResponse;
import com.example.ecommerce.models.entity.User;
import com.example.ecommerce.models.enums.UserRole;
import com.example.ecommerce.repository.UserRepository;
import com.example.ecommerce.security.JwtUtil;
import com.example.ecommerce.security.EmailVerificationTokenStore;
import com.example.ecommerce.security.LoginAttemptLimiter;
import com.example.ecommerce.security.PasswordResetTokenStore;
import com.example.ecommerce.security.RegistrationAttemptLimiter;
import com.example.ecommerce.service.AuthService;
import com.example.ecommerce.service.EmailService;
import com.example.ecommerce.util.Emails;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;
    private final AuthenticationManager authenticationManager;
    private final LoginAttemptLimiter loginAttemptLimiter;
    private final PasswordResetTokenStore passwordResetTokenStore;
    private final EmailService emailService;
    private final EmailVerificationTokenStore emailVerificationTokenStore;
    private final RegistrationAttemptLimiter registrationAttemptLimiter;

    @Override
    public AuthResponse register(RegisterRequest request, String clientIp) {
        // Count before looking the email up, so the 409 cannot be used to probe many addresses
        registrationAttemptLimiter.recordAttempt(clientIp);
        String email = Emails.normalize(request.getEmail());
        if (userRepository.existsByEmail(email)) {
            throw new EmailAlreadyExistsException("Email already exists");
        }

        User user = User.builder()
                .email(email)
                .passwordHash(passwordEncoder.encode(request.getPassword()))
                .firstName(request.getFirstName())
                .lastName(request.getLastName())
                .phone(request.getPhone())
                .isActive(true)
                .role(UserRole.USER)
                .build();

        userRepository.save(user);
        try {
            sendVerification(user);
        } catch (DataAccessException ex) {
            // The account exists already; the customer can ask for the link again
            log.warn("Verification token not issued: {}", ex.getMessage());
        }

        String token = jwtUtil.generateToken(user.getEmail(), user.getTokenVersion());

        return AuthResponse.builder()
                .token(token)
                .email(user.getEmail())
                .firstName(user.getFirstName())
                .lastName(user.getLastName())
                .build();
    }

    @Override
    @Transactional
    public void logoutEverywhere(String email) {
        if (userRepository.incrementTokenVersion(email) == 0) {
            throw new ResourceNotFoundException("User not found");
        }
    }

    @Override
    public AuthResponse login(LoginRequest request, String clientIp) {
        String email = Emails.normalize(request.getEmail());
        loginAttemptLimiter.checkAllowed(email, clientIp);
        try {
            authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(email, request.getPassword())
            );
        } catch (AuthenticationException ex) {
            loginAttemptLimiter.recordFailure(email, clientIp);
            throw ex;
        }
        loginAttemptLimiter.recordSuccess(email, clientIp);

        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        String token = jwtUtil.generateToken(user.getEmail(), user.getTokenVersion());

        return AuthResponse.builder()
                .token(token)
                .email(user.getEmail())
                .firstName(user.getFirstName())
                .lastName(user.getLastName())
                .build();
    }

    @Override
    public void requestPasswordReset(String email) {
        // Limit first, for every email, so the endpoint behaves the same whether or not the account exists
        if (!passwordResetTokenStore.allowRequest(email)) {
            log.info("Password reset request limit reached, request ignored");
            return;
        }
        userRepository.findByEmail(Emails.normalize(email))
                .filter(user -> Boolean.TRUE.equals(user.getIsActive()))
                .ifPresent(user -> emailService.sendPasswordResetEmail(
                        user.getEmail(), passwordResetTokenStore.issue(user.getId())));
    }

    @Override
    @Transactional
    public void verifyEmail(String token) {
        User user = emailVerificationTokenStore.consume(token)
                .flatMap(userRepository::findById)
                .filter(found -> Boolean.TRUE.equals(found.getIsActive()))
                .orElseThrow(() -> new InvalidTokenException("Invalid or expired verification token"));
        // Changes nothing when already verified, which still counts as success
        userRepository.markEmailVerified(user.getId(), Instant.now());
    }

    @Override
    public void resendVerification(String email) {
        // Limit first, for every email, as in requestPasswordReset
        if (!emailVerificationTokenStore.allowRequest(email)) {
            log.info("Verification email request limit reached, request ignored");
            return;
        }
        userRepository.findByEmail(Emails.normalize(email))
                .filter(user -> Boolean.TRUE.equals(user.getIsActive()) && user.getEmailVerifiedAt() == null)
                .ifPresent(this::sendVerification);
    }

    private void sendVerification(User user) {
        emailService.sendVerificationEmail(user.getEmail(), emailVerificationTokenStore.issue(user.getId()));
    }

    @Override
    @Transactional
    public void resetPassword(String token, String newPassword) {
        User user = passwordResetTokenStore.consume(token)
                .flatMap(userRepository::findById)
                .filter(found -> Boolean.TRUE.equals(found.getIsActive()))
                .orElseThrow(() -> new InvalidTokenException("Invalid or expired reset token"));

        // Single UPDATE: also catches a user deactivated after the lookup above
        if (userRepository.updatePasswordAndRevokeTokens(user.getId(), passwordEncoder.encode(newPassword)) == 0) {
            throw new InvalidTokenException("Invalid or expired reset token");
        }
        // The reset link was delivered to the address, which proves the customer owns it
        userRepository.markEmailVerified(user.getId(), Instant.now());
        // Owning the email is proof enough: lift any lockout caused by failed logins
        loginAttemptLimiter.clearFailures(user.getEmail());
    }
}

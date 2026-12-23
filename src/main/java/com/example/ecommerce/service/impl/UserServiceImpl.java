package com.example.ecommerce.service.impl;

import com.example.ecommerce.exception.ResourceNotFoundException;
import com.example.ecommerce.models.dto.request.ChangePasswordRequest;
import com.example.ecommerce.models.dto.request.ProfileRequest;
import com.example.ecommerce.models.dto.response.ProfileResponse;
import com.example.ecommerce.models.entity.User;
import com.example.ecommerce.repository.UserRepository;
import com.example.ecommerce.security.LoginAttemptLimiter;
import com.example.ecommerce.service.UserService;
import com.example.ecommerce.util.Emails;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class UserServiceImpl implements UserService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final LoginAttemptLimiter loginAttemptLimiter;

    @Override
    @Transactional(readOnly = true)
    public ProfileResponse getProfile(String email) {
        return toResponse(find(email));
    }

    @Override
    @Transactional
    public ProfileResponse updateProfile(String email, ProfileRequest request) {
        // Single UPDATE: saving the loaded entity could undo a concurrent password change or logout
        if (userRepository.updateProfile(Emails.normalize(email),
                request.getFirstName(), request.getLastName(), request.getPhone()) == 0) {
            throw new ResourceNotFoundException("User not found");
        }
        return toResponse(find(email));
    }

    @Override
    @Transactional
    public void changePassword(String email, ChangePasswordRequest request, String clientIp) {
        String normalized = Emails.normalize(email);
        loginAttemptLimiter.checkAllowed(normalized, clientIp);
        User user = find(normalized);
        if (!passwordEncoder.matches(request.getCurrentPassword(), user.getPasswordHash())) {
            loginAttemptLimiter.recordFailure(normalized, clientIp);
            throw new IllegalArgumentException("Current password is incorrect");
        }
        loginAttemptLimiter.recordSuccess(normalized, clientIp);

        if (userRepository.updatePasswordAndRevokeTokens(
                user.getId(), passwordEncoder.encode(request.getNewPassword())) == 0) {
            throw new ResourceNotFoundException("User not found");
        }
    }

    private User find(String email) {
        return userRepository.findByEmail(Emails.normalize(email))
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }

    private static ProfileResponse toResponse(User user) {
        return ProfileResponse.builder()
                .id(user.getId())
                .email(user.getEmail())
                .firstName(user.getFirstName())
                .lastName(user.getLastName())
                .phone(user.getPhone())
                .emailVerified(user.getEmailVerifiedAt() != null)
                .createdAt(user.getCreatedAt())
                .build();
    }
}

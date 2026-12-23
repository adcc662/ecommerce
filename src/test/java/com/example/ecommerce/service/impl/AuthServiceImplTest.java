package com.example.ecommerce.service.impl;

import com.example.ecommerce.exception.EmailAlreadyExistsException;
import com.example.ecommerce.exception.TooManyRequestsException;
import com.example.ecommerce.models.dto.request.RegisterRequest;
import com.example.ecommerce.security.EmailVerificationTokenStore;
import com.example.ecommerce.security.RegistrationAttemptLimiter;
import com.example.ecommerce.service.EmailService;
import org.mockito.InOrder;
import org.springframework.dao.QueryTimeoutException;
import com.example.ecommerce.models.dto.request.LoginRequest;
import com.example.ecommerce.models.entity.User;
import com.example.ecommerce.repository.UserRepository;
import com.example.ecommerce.security.JwtUtil;
import com.example.ecommerce.security.LoginAttemptLimiter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceImplTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private JwtUtil jwtUtil;
    @Mock
    private AuthenticationManager authenticationManager;
    @Mock
    private LoginAttemptLimiter loginAttemptLimiter;
    @Mock
    private RegistrationAttemptLimiter registrationAttemptLimiter;
    @Mock
    private EmailVerificationTokenStore emailVerificationTokenStore;
    @Mock
    private EmailService emailService;

    @InjectMocks
    private AuthServiceImpl authService;

    private static final LoginRequest REQUEST = LoginRequest.builder().email("a@example.com").password("pw").build();

    @Test
    void failedLoginIsRecorded() {
        when(authenticationManager.authenticate(any())).thenThrow(new BadCredentialsException("bad"));

        assertThatThrownBy(() -> authService.login(REQUEST, "1.1.1.1")).isInstanceOf(BadCredentialsException.class);
        verify(loginAttemptLimiter).recordFailure("a@example.com", "1.1.1.1");
        verify(loginAttemptLimiter, never()).recordSuccess(any(), any());
    }

    @Test
    void blockedClientIsRejectedBeforeCheckingThePassword() {
        doThrow(new TooManyRequestsException("Too many", 60)).when(loginAttemptLimiter).checkAllowed("a@example.com", "1.1.1.1");

        assertThatThrownBy(() -> authService.login(REQUEST, "1.1.1.1")).isInstanceOf(TooManyRequestsException.class);
        verify(authenticationManager, never()).authenticate(any());
    }

    @Test
    void successfulLoginResetsCountersAndReturnsToken() {
        when(userRepository.findByEmail("a@example.com")).thenReturn(Optional.of(
                User.builder().email("a@example.com").tokenVersion(4).build()));
        when(jwtUtil.generateToken("a@example.com", 4)).thenReturn("token");

        assertThat(authService.login(REQUEST, "1.1.1.1").getToken()).isEqualTo("token");
        verify(loginAttemptLimiter).recordSuccess("a@example.com", "1.1.1.1");
    }

    @Test
    void logoutEverywhereIncrementsTheTokenVersion() {
        when(userRepository.incrementTokenVersion("a@example.com")).thenReturn(1);

        authService.logoutEverywhere("a@example.com");

        verify(userRepository).incrementTokenVersion("a@example.com");
    }

    @Test
    void logoutEverywhereForUnknownUserReturnsNotFound() {
        when(userRepository.incrementTokenVersion("ghost@example.com")).thenReturn(0);

        assertThatThrownBy(() -> authService.logoutEverywhere("ghost@example.com"))
                .isInstanceOf(com.example.ecommerce.exception.ResourceNotFoundException.class);
    }

    private static final RegisterRequest SIGN_UP = RegisterRequest.builder()
            .email("A@Example.com").password("password123").firstName("Ana").lastName("Garcia").build();

    @Test
    void theAttemptIsCountedBeforeTheEmailIsLookedUp() {
        when(userRepository.existsByEmail("a@example.com")).thenReturn(true);

        assertThatThrownBy(() -> authService.register(SIGN_UP, "1.1.1.1"))
                .isInstanceOf(EmailAlreadyExistsException.class);

        InOrder order = inOrder(registrationAttemptLimiter, userRepository);
        order.verify(registrationAttemptLimiter).recordAttempt("1.1.1.1");
        order.verify(userRepository).existsByEmail("a@example.com");
    }

    @Test
    void anAddressOverTheLimitLearnsNothingAboutTheEmail() {
        doThrow(new TooManyRequestsException("Too many", 60))
                .when(registrationAttemptLimiter).recordAttempt("1.1.1.1");

        assertThatThrownBy(() -> authService.register(SIGN_UP, "1.1.1.1"))
                .isInstanceOf(TooManyRequestsException.class);

        verifyNoInteractions(userRepository);
    }

    @Test
    void registeringSucceedsWhenNoVerificationTokenCanBeIssued() {
        when(emailVerificationTokenStore.issue(anyLong())).thenThrow(new QueryTimeoutException("Redis is down"));
        when(userRepository.save(any())).thenAnswer(call -> {
            User saved = call.getArgument(0);
            saved.setId(7L);
            return saved;
        });
        when(jwtUtil.generateToken("a@example.com", 0)).thenReturn("token");

        assertThat(authService.register(SIGN_UP, "1.1.1.1").getToken()).isEqualTo("token");

        verify(userRepository).save(any());
        verify(emailService, never()).sendVerificationEmail(any(), any());
    }
}

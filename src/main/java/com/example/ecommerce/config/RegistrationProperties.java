package com.example.ecommerce.config;

import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Limits on self-service sign-up.
 *
 * @param maxPerIpPerHour registrations accepted from one client address per hour
 *                        (REGISTRATION_MAX_PER_IP_PER_HOUR)
 */
@Validated
@ConfigurationProperties("app.registration")
public record RegistrationProperties(@Min(1) int maxPerIpPerHour) {
}

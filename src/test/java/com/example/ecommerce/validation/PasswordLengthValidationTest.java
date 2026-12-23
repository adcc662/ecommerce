package com.example.ecommerce.validation;

import com.example.ecommerce.models.dto.request.RegisterRequest;
import com.example.ecommerce.models.dto.request.ResetPasswordRequest;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** BCrypt takes at most 72 bytes, and accented letters and emoji take more than one byte each. */
class PasswordLengthValidationTest {

    private static final String MESSAGE = "Password must be at most 72 bytes";

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    private List<String> registerErrors(String password) {
        RegisterRequest request = RegisterRequest.builder()
                .email("a@example.com").password(password).firstName("Ana").lastName("Garcia").build();
        return validator.validate(request).stream().map(violation -> violation.getMessage()).toList();
    }

    private List<String> resetErrors(String password) {
        return validator.validate(ResetPasswordRequest.builder().token("t").newPassword(password).build())
                .stream().map(violation -> violation.getMessage()).toList();
    }

    @Test
    void seventyTwoBytesAreAccepted() {
        for (String password : List.of("a".repeat(72), "é".repeat(36), "😀".repeat(18))) {
            assertThat(registerErrors(password)).isEmpty();
            assertThat(resetErrors(password)).isEmpty();
        }
    }

    @Test
    void moreThanSeventyTwoBytesAreRejected() {
        for (String password : List.of("a".repeat(73), "é".repeat(37), "😀".repeat(18) + "a")) {
            assertThat(registerErrors(password)).containsExactly(MESSAGE);
            assertThat(resetErrors(password)).containsExactly(MESSAGE);
        }
    }
}

package com.example.ecommerce;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Accounts end to end, with only the mail server faked. */
class AccountIntegrationTest extends IntegrationTest {

    private static final String RESET_LINK = "http://localhost:3000/reset-password?token=";
    private static final String NEW_PASSWORD = "Changed123!";
    /** 37 characters but 74 bytes. */
    private static final String TOO_LONG = "é".repeat(37);

    private ResultActions postJson(String path, String body) throws Exception {
        return mvc.perform(post(path).contentType(APPLICATION_JSON).content(body));
    }

    private ResultActions resetPassword(String token, String password) throws Exception {
        return postJson("/api/auth/reset-password",
                "{\"token\":\"%s\",\"newPassword\":\"%s\"}".formatted(token, password));
    }

    private ResultActions login(String email, String password) throws Exception {
        return postJson("/api/auth/login", "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password));
    }

    private List<String> sentTokens(String email, String link) {
        return Mockito.mockingDetails(mail).getInvocations().stream()
                .filter(call -> call.getMethod().getName().equals("send"))
                .map(call -> (SimpleMailMessage) call.getArgument(0))
                .filter(message -> message.getTo()[0].equals(email) && message.getText().contains(link))
                .map(message -> {
                    Matcher matcher = Pattern.compile(Pattern.quote(link) + "([\\w-]+)").matcher(message.getText());
                    assertThat(matcher.find()).isTrue();
                    return matcher.group(1);
                })
                .toList();
    }

    /** Emails are sent asynchronously: waits until the expected number arrived. */
    private String lastToken(String email, String link, int expected) {
        await().atMost(Duration.ofSeconds(5)).until(() -> sentTokens(email, link).size() >= expected);
        List<String> tokens = sentTokens(email, link);
        assertThat(tokens).hasSize(expected);
        return tokens.getLast();
    }

    // Password length

    @Test
    void registerRejectsAPasswordOverSeventyTwoBytes() throws Exception {
        String email = UUID.randomUUID() + "@example.com";

        postJson("/api/auth/register", """
                {"email":"%s","password":"%s","firstName":"A","lastName":"B"}""".formatted(email, TOO_LONG))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.password").value("Password must be at most 72 bytes"));

        assertThat(scalar("select count(*) from users where email = ?", email)).isZero();
    }

    @Test
    void aTooLongNewPasswordDoesNotUseUpTheResetToken() throws Exception {
        Customer customer = register();
        postJson("/api/auth/forgot-password", "{\"email\":\"%s\"}".formatted(customer.email()))
                .andExpect(status().isAccepted());
        String token = lastToken(customer.email(), RESET_LINK, 1);

        resetPassword(token, TOO_LONG).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.newPassword").value("Password must be at most 72 bytes"));

        resetPassword(token, NEW_PASSWORD).andExpect(status().isNoContent());
        login(customer.email(), NEW_PASSWORD).andExpect(status().isOk());
    }

    // Profile

    @Test
    void registerLimitsFieldLengths() throws Exception {
        String email = "a".repeat(60) + "@" + ("b".repeat(60) + ".").repeat(4) + "com";

        postJson("/api/auth/register", """
                {"email":"%s","password":"%s","firstName":"%s","lastName":"%s","phone":"%s"}
                """.formatted(email, PASSWORD, "f".repeat(101), "l".repeat(101), "1".repeat(21)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.email").exists())
                .andExpect(jsonPath("$.errors.firstName").exists())
                .andExpect(jsonPath("$.errors.lastName").exists())
                .andExpect(jsonPath("$.errors.phone").exists());
    }
}

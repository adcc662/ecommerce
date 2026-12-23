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
import static org.hamcrest.Matchers.endsWith;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Email verification, password rules, profile and password change, with only the mail server faked. */
class AccountIntegrationTest extends IntegrationTest {

    private static final String VERIFY_LINK = "http://localhost:3000/verify-email?token=";
    private static final String RESET_LINK = "http://localhost:3000/reset-password?token=";
    private static final String NEW_PASSWORD = "Changed123!";
    /** 37 characters but 74 bytes. */
    private static final String TOO_LONG = "é".repeat(37);

    private ResultActions postJson(String path, String body) throws Exception {
        return mvc.perform(post(path).contentType(APPLICATION_JSON).content(body));
    }

    private ResultActions verifyEmail(String token) throws Exception {
        return postJson("/api/auth/verify-email", "{\"token\":\"%s\"}".formatted(token));
    }

    private ResultActions resend(String email) throws Exception {
        return postJson("/api/auth/resend-verification", "{\"email\":\"%s\"}".formatted(email));
    }

    private ResultActions resetPassword(String token, String password) throws Exception {
        return postJson("/api/auth/reset-password",
                "{\"token\":\"%s\",\"newPassword\":\"%s\"}".formatted(token, password));
    }

    private ResultActions login(String email, String password) throws Exception {
        return postJson("/api/auth/login", "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password));
    }

    private ResultActions changePassword(Customer customer, String current, String next) throws Exception {
        return send(customer, put("/api/users/me/password"),
                "{\"currentPassword\":\"%s\",\"newPassword\":\"%s\"}".formatted(current, next));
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

    /** Gives an asynchronous email that should not exist time to show up. */
    private void assertEmails(String email, String link, int expected) throws InterruptedException {
        Thread.sleep(300);
        assertThat(sentTokens(email, link)).hasSize(expected);
    }

    private boolean verified(Customer customer) {
        return scalar("select count(*) from users where id = ? and email_verified_at is not null", customer.id()) == 1;
    }

    private String passwordHash(Customer customer) {
        return db.queryForObject("select password_hash from users where id = ?", String.class, customer.id());
    }

    // Email verification

    @Test
    void registeringEmailsALinkThatVerifiesTheAccountOnce() throws Exception {
        Customer customer = registerUnverified();
        String token = lastToken(customer.email(), VERIFY_LINK, 1);
        assertThat(verified(customer)).isFalse();

        verifyEmail(token).andExpect(status().isNoContent());

        assertThat(verified(customer)).isTrue();
        verifyEmail(token).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid or expired verification token"));
    }

    @Test
    void ordersNeedAVerifiedEmail() throws Exception {
        Customer customer = registerUnverified();
        long product = product(5);
        send(customer, post("/api/cart/add").param("productId", String.valueOf(product)).param("quantity", "1"))
                .andExpect(status().is2xxSuccessful());

        checkout(customer, line(product, 1)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Verify your email before placing an order"));
        assertThat(scalar("select count(*) from orders where user_id = ?", customer.id())).isZero();
        assertThat(stock(product)).isEqualTo(5);

        verifyEmail(lastToken(customer.email(), VERIFY_LINK, 1)).andExpect(status().isNoContent());
        // The same login works at once
        checkout(customer, line(product, 1)).andExpect(status().isCreated());
        assertThat(stock(product)).isEqualTo(4);
    }

    @Test
    void anUnknownTokenOrAnInactiveAccountIsRejected() throws Exception {
        verifyEmail("unknown").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid or expired verification token"));

        Customer customer = registerUnverified();
        String token = lastToken(customer.email(), VERIFY_LINK, 1);
        db.update("update users set is_active = false where id = ?", customer.id());

        verifyEmail(token).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid or expired verification token"));
        assertThat(verified(customer)).isFalse();
    }

    @Test
    void aValidTokenOfAnAlreadyVerifiedAccountSucceeds() throws Exception {
        Customer customer = registerUnverified();
        String token = lastToken(customer.email(), VERIFY_LINK, 1);
        db.update("update users set email_verified_at = now() where id = ?", customer.id());

        verifyEmail(token).andExpect(status().isNoContent());
    }

    @Test
    void resendingReplacesTheTokenAndIsLimitedPerEmail() throws Exception {
        Customer customer = registerUnverified();
        String first = lastToken(customer.email(), VERIFY_LINK, 1);

        resend(customer.email().toUpperCase()).andExpect(status().isAccepted());
        String second = lastToken(customer.email(), VERIFY_LINK, 2);
        verifyEmail(first).andExpect(status().isBadRequest());

        resend(customer.email()).andExpect(status().isAccepted());
        lastToken(customer.email(), VERIFY_LINK, 3);
        resend(customer.email()).andExpect(status().isAccepted());
        String last = lastToken(customer.email(), VERIFY_LINK, 4);
        resend(customer.email()).andExpect(status().isAccepted());
        assertEmails(customer.email(), VERIFY_LINK, 4);

        verifyEmail(second).andExpect(status().isBadRequest());
        verifyEmail(last).andExpect(status().isNoContent());
    }

    @Test
    void resendSendsNothingToUnknownVerifiedOrInactiveAccounts() throws Exception {
        String unknown = UUID.randomUUID() + "@example.com";
        Customer verified = registerUnverified();
        Customer inactive = registerUnverified();
        lastToken(verified.email(), VERIFY_LINK, 1);
        lastToken(inactive.email(), VERIFY_LINK, 1);
        db.update("update users set email_verified_at = now() where id = ?", verified.id());
        db.update("update users set is_active = false where id = ?", inactive.id());

        for (String email : List.of(unknown, verified.email(), inactive.email())) {
            resend(email).andExpect(status().isAccepted());
        }

        assertEmails(unknown, VERIFY_LINK, 0);
        assertEmails(verified.email(), VERIFY_LINK, 1);
        assertEmails(inactive.email(), VERIFY_LINK, 1);
    }

    @Test
    void resendRejectsAnInvalidEmail() throws Exception {
        resend("not-an-email").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.email").value("Email should be valid"));
    }

    @Test
    void aPasswordResetAlsoVerifiesTheEmail() throws Exception {
        Customer customer = registerUnverified();
        postJson("/api/auth/forgot-password", "{\"email\":\"%s\"}".formatted(customer.email()))
                .andExpect(status().isAccepted());

        resetPassword(lastToken(customer.email(), RESET_LINK, 1), NEW_PASSWORD).andExpect(status().isNoContent());

        assertThat(verified(customer)).isTrue();
    }

    @Test
    void anUnverifiedCustomerCanLogInAndUseTheCart() throws Exception {
        Customer customer = registerUnverified();

        login(customer.email(), PASSWORD).andExpect(status().isOk());
        send(customer, post("/api/cart/add").param("productId", String.valueOf(product(5))).param("quantity", "1"))
                .andExpect(status().is2xxSuccessful());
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
        Customer customer = registerUnverified();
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
    void customersReadAndChangeTheirProfile() throws Exception {
        Customer customer = registerUnverified();

        send(customer, get("/api/users/me")).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(customer.id()))
                .andExpect(jsonPath("$.email").value(customer.email()))
                .andExpect(jsonPath("$.firstName").value("Test"))
                .andExpect(jsonPath("$.lastName").value("Buyer"))
                .andExpect(jsonPath("$.phone").isEmpty())
                .andExpect(jsonPath("$.emailVerified").value(false))
                .andExpect(jsonPath("$.createdAt").value(endsWith("Z")))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        send(customer, put("/api/users/me"), """
                {"firstName":"%s","lastName":"%s","phone":"%s"}
                """.formatted("f".repeat(100), "l".repeat(100), "1".repeat(20)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.firstName").value("f".repeat(100)))
                .andExpect(jsonPath("$.lastName").value("l".repeat(100)))
                .andExpect(jsonPath("$.phone").value("1".repeat(20)))
                .andExpect(jsonPath("$.email").value(customer.email()));
        send(customer, get("/api/users/me")).andExpect(jsonPath("$.phone").value("1".repeat(20)));

        send(customer, put("/api/users/me"), "{\"firstName\":\"Ana\",\"lastName\":\"Garcia\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phone").isEmpty());
        assertThat(db.queryForMap("select first_name, last_name, phone from users where id = ?", customer.id()))
                .containsEntry("first_name", "Ana").containsEntry("last_name", "Garcia").containsEntry("phone", null);
    }

    @Test
    void profileChangesAreValidated() throws Exception {
        Customer customer = registerUnverified();

        send(customer, put("/api/users/me"), """
                {"firstName":"%s","lastName":" ","phone":"%s"}
                """.formatted("f".repeat(101), "1".repeat(21)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.firstName").exists())
                .andExpect(jsonPath("$.errors.lastName").exists())
                .andExpect(jsonPath("$.errors.phone").exists());
        send(customer, put("/api/users/me"), "{\"lastName\":\"%s\"}".formatted("l".repeat(101)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.firstName").exists())
                .andExpect(jsonPath("$.errors.lastName").exists());

        send(customer, get("/api/users/me")).andExpect(jsonPath("$.firstName").value("Test"));
    }

    @Test
    void theProfileNeedsAToken() throws Exception {
        mvc.perform(get("/api/users/me")).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/users/me/password")).andExpect(status().isUnauthorized());
    }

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

    // Password change

    @Test
    void changingThePasswordRevokesEveryToken() throws Exception {
        Customer customer = registerUnverified();

        changePassword(customer, PASSWORD, NEW_PASSWORD).andExpect(status().isNoContent());

        send(customer, get("/api/users/me")).andExpect(status().isUnauthorized());
        login(customer.email(), PASSWORD).andExpect(status().isUnauthorized());
        login(customer.email(), NEW_PASSWORD).andExpect(status().isOk());
        assertThat(verified(customer)).isFalse();
    }

    @Test
    void aTooShortOrTooLongNewPasswordChangesNothing() throws Exception {
        Customer customer = registerUnverified();
        String hash = passwordHash(customer);

        changePassword(customer, PASSWORD, TOO_LONG).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.newPassword").value("Password must be at most 72 bytes"));
        changePassword(customer, PASSWORD, "short").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.newPassword").value("Password must be at least 8 characters"));

        assertThat(passwordHash(customer)).isEqualTo(hash);
        send(customer, get("/api/users/me")).andExpect(status().isOk());
    }

    @Test
    void wrongCurrentPasswordsCountAsFailedLogins() throws Exception {
        Customer customer = registerUnverified();
        String hash = passwordHash(customer);

        for (int i = 0; i < 5; i++) {
            changePassword(customer, "not-my-password", NEW_PASSWORD).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("Current password is incorrect"));
        }

        changePassword(customer, PASSWORD, NEW_PASSWORD).andExpect(status().isTooManyRequests());
        login(customer.email(), PASSWORD).andExpect(status().isTooManyRequests());
        assertThat(passwordHash(customer)).isEqualTo(hash);
    }
}

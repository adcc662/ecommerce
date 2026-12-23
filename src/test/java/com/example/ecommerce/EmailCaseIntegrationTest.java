package com.example.ecommerce;

import com.example.ecommerce.security.JwtUtil;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.web.servlet.ResultActions;

import java.util.Locale;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** An email address is the same account however it is typed. */
class EmailCaseIntegrationTest extends IntegrationTest {

    @Autowired StringRedisTemplate redis;
    @Autowired JwtUtil jwtUtil;

    private static String upper(Customer customer) {
        return customer.email().toUpperCase(Locale.ROOT);
    }

    private ResultActions postAuth(String path, String body) throws Exception {
        return mvc.perform(post("/api/auth/" + path).contentType(APPLICATION_JSON).content(body));
    }

    private ResultActions registerAs(String email) throws Exception {
        return postAuth("register", """
                {"email":"%s","password":"%s","firstName":"Test","lastName":"Buyer"}
                """.formatted(email, PASSWORD));
    }

    @Test
    void cannotRegisterTheSameAddressInAnotherCase() throws Exception {
        Customer ana = register();

        registerAs(upper(ana)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Email already exists"));

        assertThat(scalar("select count(*) from users where lower(email) = ?", ana.email())).isOne();
    }

    @Test
    void addressIsStoredInLowerCase() throws Exception {
        String email = "Mixed." + UUID.randomUUID() + "@Example.COM";

        registerAs(email).andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(email.toLowerCase(Locale.ROOT)));

        assertThat(scalar("select count(*) from users where email = ?", email.toLowerCase(Locale.ROOT))).isOne();
    }

    @Test
    void logsInWhateverTheCase() throws Exception {
        Customer ana = register();

        postAuth("login", """
                {"email":"%s","password":"%s"}
                """.formatted(upper(ana), PASSWORD)).andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(ana.email()));
    }

    @Test
    void passwordResetIsIssuedWhateverTheCase() throws Exception {
        Customer ana = register();

        postAuth("forgot-password", """
                {"email":"%s"}
                """.formatted(upper(ana))).andExpect(status().isAccepted());

        assertThat(redis.hasKey("pwd-reset:user:" + ana.id())).isTrue();
    }

    @Test
    void databaseRejectsAnAddressWithCapitals() throws Exception {
        Customer ana = register();

        assertThatThrownBy(() -> db.update("update users set email = ? where id = ?", upper(ana), ana.id()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    /** Tokens from before the upgrade carry the email as it was typed; they stay valid until they expire. */
    @Test
    void aTokenWithTheEmailInItsOldFormStillWorks() throws Exception {
        Customer ana = register();
        String token = jwtUtil.generateToken(upper(ana));

        mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(ana.email()));
    }
}

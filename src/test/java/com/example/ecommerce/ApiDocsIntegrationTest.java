package com.example.ecommerce;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.MediaType;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasKey;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The API description that a developer reads or imports, without logging in. */
class ApiDocsIntegrationTest extends IntegrationTest {

    @Test
    void theApiIsDescribedWithItsTokenScheme() throws Exception {
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").value("E-Commerce API"))
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.type").value("http"))
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.scheme").value("bearer"))
                .andExpect(jsonPath("$.security[0]", hasKey("bearerAuth")));
    }

    @Test
    void endpointsShowWhatClientsSendAndReceive() throws Exception {
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                // The logged-in user comes from the token, so it is no parameter
                .andExpect(jsonPath("$.paths['/api/orders'].post.parameters[*].name", contains("Idempotency-Key")))
                .andExpect(jsonPath("$.paths['/api/admin/orders'].get.parameters[*].name",
                        contains("status", "page", "size")))
                .andExpect(jsonPath("$.components.schemas.AdminOrderResponse.properties", hasKey("orderNumber")))
                .andExpect(jsonPath("$.components.schemas.AdminOrderResponse.properties", hasKey("customer")));
    }

    @ParameterizedTest
    @CsvSource({
            "/api/orders, post, 201", "/api/orders/{orderId}/payments, post, 201", "/api/auth/register, post, 201",
            "/api/products, post, 201", "/api/addresses, post, 201", "/api/categories, post, 201",
            "/api/auth/forgot-password, post, 202", "/api/auth/resend-verification, post, 202",
            "/api/auth/verify-email, post, 204", "/api/auth/logout-all, post, 204", "/api/users/me/password, put, 204",
            "/api/favorites/{productId}, put, 204", "/api/products/{id}, delete, 204", "/api/cart/clear, delete, 204",
            "/api/orders/{id}, get, 200"
    })
    void successCodesAreTheOnesTheApiReturns(String path, String method, String code) throws Exception {
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['%s'].%s.responses.keys()".formatted(path, method), contains(code)));
    }

    @Test
    void swaggerUiIsServed() throws Exception {
        mvc.perform(get("/swagger-ui.html")).andExpect(redirectedUrl("/swagger-ui/index.html"));
        mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
        mvc.perform(get("/v3/api-docs.yaml")).andExpect(status().isOk());
    }

    /** The docs bring a YAML library, which Spring would otherwise offer on every endpoint. */
    @Test
    void theApiItselfStaysJsonOnly() throws Exception {
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_YAML).content("email: a@example.com"))
                .andExpect(status().isUnsupportedMediaType());
        mvc.perform(get("/api/products/active").accept(MediaType.APPLICATION_YAML))
                .andExpect(status().isNotAcceptable());
        mvc.perform(get("/api/products/active")).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON));
    }
}

package com.example.ecommerce;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.sql.Connection;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class StockIntegrationTest extends IntegrationTest {

    private static final String REJECTED =
            "stockQuantity cannot be changed here; use PATCH /api/products/{id}/stock";

    private Customer admin;

    @BeforeEach
    void setUp() throws Exception {
        admin = registerAdmin();
    }

    private String putBody(long product, String extra) {
        String slug = UUID.randomUUID().toString();
        return """
                {"subcategoryId":%d,"name":"Renamed","slug":"%s","price":12.00%s}
                """.formatted(scalar("select subcategory_id from products where id = ?", product), slug, extra);
    }

    private ResultActions changeStock(long product, String body) throws Exception {
        return send(admin, patch("/api/products/{id}/stock", product), body);
    }

    private long priceInCents(long product) {
        return scalar("select (price * 100)::bigint from products where id = ?", product);
    }

    /**
     * Sells {@code sold} units on a second connection, sends the request while that sale is still uncommitted,
     * and commits once PostgreSQL reports the request blocked on the row.
     */
    private MvcResult duringASale(long product, int sold, MockHttpServletRequestBuilder request, String body)
            throws Exception {
        try (var workers = Executors.newVirtualThreadPerTaskExecutor();
             Connection sale = db.getDataSource().getConnection()) {
            sale.setAutoCommit(false);
            try (var update = sale.prepareStatement(
                    "update products set stock_quantity = stock_quantity - ? where id = ?")) {
                update.setInt(1, sold);
                update.setLong(2, product);
                update.executeUpdate();
            }
            var response = workers.submit(() -> send(admin, request, body).andReturn());
            try {
                await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                        assertThat(scalar("""
                                select count(*) from pg_stat_activity where datname = current_database()
                                and wait_event_type = 'Lock' and query ilike '%products%'
                                """)).isOne());
                sale.commit();
            } finally {
                sale.rollback();
            }
            return response.get(10, TimeUnit.SECONDS);
        }
    }

    @Test
    void aPriceEditDuringASaleKeepsTheSoldUnitsSold() throws Exception {
        long product = product(10);

        var result = duringASale(product, 4, patch("/api/products/{id}", product), "{\"price\":12.00}");

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(stock(product)).isEqualTo(6);
        assertThat(priceInCents(product)).isEqualTo(1200);
    }

    @Test
    void aFullEditDuringASaleKeepsTheSoldUnitsSold() throws Exception {
        long product = product(10);

        var result = duringASale(product, 4, put("/api/products/{id}", product), putBody(product, ""));

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(stock(product)).isEqualTo(6);
        assertThat(priceInCents(product)).isEqualTo(1200);
    }

    @Test
    void deactivatingDuringASaleKeepsTheSoldUnitsSold() throws Exception {
        long product = product(10);

        var result = duringASale(product, 4, delete("/api/products/{id}", product), "");

        assertThat(result.getResponse().getStatus()).isEqualTo(204);
        assertThat(stock(product)).isEqualTo(6);
        assertThat(scalar("select count(*) from products where id = ? and not is_active", product)).isOne();
    }

    @Test
    void aStockChangeDuringASaleAddsToWhatIsLeft() throws Exception {
        long product = product(10);

        var result = duringASale(product, 4, patch("/api/products/{id}/stock", product), "{\"change\":5}");

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(json.readTree(result.getResponse().getContentAsString()).get("stockQuantity").asInt())
                .isEqualTo(11);
        assertThat(stock(product)).isEqualTo(11);
    }

    @Test
    void putKeepsTheStock() throws Exception {
        long product = product(7);

        send(admin, put("/api/products/{id}", product), putBody(product, "")).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Renamed"))
                .andExpect(jsonPath("$.stockQuantity").value(7));

        assertThat(stock(product)).isEqualTo(7);
    }

    @Test
    void putRejectsStockQuantityAndChangesNothing() throws Exception {
        long product = product(7);

        send(admin, put("/api/products/{id}", product), putBody(product, ",\"stockQuantity\":50"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value(REJECTED));

        assertThat(stock(product)).isEqualTo(7);
        assertThat(priceInCents(product)).isEqualTo(1000);
    }

    @ParameterizedTest
    @ValueSource(strings = {"50", "null", "\"5\""})
    void patchRejectsStockQuantityAndChangesNothing(String value) throws Exception {
        long product = product(7);

        send(admin, patch("/api/products/{id}", product), "{\"price\":12.00,\"stockQuantity\":" + value + "}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value(REJECTED));

        assertThat(stock(product)).isEqualTo(7);
        assertThat(priceInCents(product)).isEqualTo(1000);
    }

    @Test
    void creatingAProductStillSetsTheInitialStock() throws Exception {
        long subcategory = scalar("select subcategory_id from products where id = ?", product(1));
        String slug = UUID.randomUUID().toString();

        send(admin, post("/api/products"), """
                {"subcategoryId":%d,"name":"New","slug":"%s","price":5,"stockQuantity":9}
                """.formatted(subcategory, slug))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.stockQuantity").value(9));

        assertThat(scalar("select stock_quantity from products where slug = ?", slug)).isEqualTo(9);
    }

    @Test
    void stockChangesAddAndSubtractAndRefreshTheCache() throws Exception {
        long product = product(5);
        mvc.perform(get("/api/products/{id}", product)).andExpect(jsonPath("$.stockQuantity").value(5));

        changeStock(product, "{\"change\":3}").andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(product))
                .andExpect(jsonPath("$.stockQuantity").value(8));
        mvc.perform(get("/api/products/{id}", product)).andExpect(jsonPath("$.stockQuantity").value(8));
        changeStock(product, "{\"change\":-8}").andExpect(status().isOk())
                .andExpect(jsonPath("$.stockQuantity").value(0));

        assertThat(stock(product)).isZero();
    }

    @Test
    void stockCanBeChangedOnAnInactiveProduct() throws Exception {
        long product = product(5);
        db.update("update products set is_active = false where id = ?", product);

        changeStock(product, "{\"change\":1}").andExpect(status().isOk())
                .andExpect(jsonPath("$.stockQuantity").value(6));

        assertThat(stock(product)).isEqualTo(6);
    }

    @Test
    void stockCannotGoBelowZero() throws Exception {
        long product = product(2);

        changeStock(product, "{\"change\":-3}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Stock cannot go below 0: current stock is 2"));

        assertThat(stock(product)).isEqualTo(2);
    }

    @Test
    void stockCannotWrapAroundTheIntegerRange() throws Exception {
        long product = product(10);

        changeStock(product, "{\"change\":2147483647}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Stock cannot be greater than 2147483647"));

        assertThat(stock(product)).isEqualTo(10);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"change\":null}", "{\"change\":0}", "{\"change\":1.9}", "{\"change\":\"abc\"}",
            "{\"change\":3000000000}"})
    void aMissingZeroOrUnreadableChangeIsRejected(String body) throws Exception {
        long product = product(5);

        changeStock(product, body).andExpect(status().isBadRequest());

        assertThat(stock(product)).isEqualTo(5);
    }

    @Test
    void changingTheStockOfAnUnknownProductIsNotFound() throws Exception {
        changeStock(Long.MAX_VALUE, "{\"change\":1}").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Product not found"));
    }

    @Test
    void onlyAdminsChangeStock() throws Exception {
        long product = product(5);

        mvc.perform(patch("/api/products/{id}/stock", product).contentType(APPLICATION_JSON)
                .content("{\"change\":1}")).andExpect(status().isUnauthorized());
        send(register(), patch("/api/products/{id}/stock", product), "{\"change\":1}")
                .andExpect(status().isForbidden());

        assertThat(stock(product)).isEqualTo(5);
    }
}

package com.example.ecommerce;

import com.example.ecommerce.models.dto.response.AuthResponse;
import com.example.ecommerce.models.dto.response.OrderResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.ObjectMapper;

import java.sql.Connection;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// No test transaction: every assertion reads committed state after the request returns.
class CheckoutIntegrationTest extends IntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    @Autowired StringRedisTemplate redis;

    private record Customer(long id, long address, String bearer) {}

    private long subcategory;
    private Customer alice;

    @BeforeEach
    void setUp() throws Exception {
        assertThat(db.queryForObject("select current_database()", String.class)).isEqualTo("checkout_test");
        String slug = UUID.randomUUID().toString();
        long category = scalar("insert into categories(name, slug) values (?, ?) returning id", slug, slug);
        subcategory = scalar("insert into subcategories(category_id, name, slug) values (?, ?, ?) returning id",
                category, slug, slug);
        alice = register();
    }

    private long scalar(String sql, Object... args) {
        return db.queryForObject(sql, Long.class, args);
    }

    private Customer register() throws Exception {
        String email = UUID.randomUUID() + "@example.com";
        String body = mvc.perform(post("/api/auth/register").contentType(APPLICATION_JSON).content("""
                {"email":"%s","password":"Checkout123!","firstName":"Test","lastName":"Buyer"}
                """.formatted(email))).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long user = scalar("select id from users where email = ?", email);
        long address = scalar("""
                insert into addresses(user_id, address_type, street_address, city, state_province, postal_code, country)
                values (?, 'BOTH', '1 Main', 'Boston', 'MA', '02108', 'US') returning id
                """, user);
        return new Customer(user, address, "Bearer " + json.readValue(body, AuthResponse.class).getToken());
    }

    private long product(int stock) {
        return scalar("""
                insert into products(subcategory_id, name, slug, price, stock_quantity)
                values (?, 'Notebook', ?, 10.00, ?) returning id
                """, subcategory, UUID.randomUUID().toString(), stock);
    }

    private String line(long product, int quantity) {
        return """
                {"productId":%d,"quantity":%d}
                """.formatted(product, quantity);
    }

    private ResultActions checkout(Customer customer, String... lines) throws Exception {
        return mvc.perform(post("/api/orders").header("Authorization", customer.bearer())
                .contentType(APPLICATION_JSON).content("""
                {"shippingAddressId":%d,"billingAddressId":%d,"items":[%s]}
                """.formatted(customer.address(), customer.address(), String.join(",", lines))));
    }

    private long stock(long product) {
        return scalar("select stock_quantity from products where id = ?", product);
    }

    @Test
    void checkoutCommitsOrderAndItemsAndRefreshesCachedInventory() throws Exception {
        long product = product(5);
        mvc.perform(get("/api/products/{id}", product)).andExpect(status().isOk())
                .andExpect(jsonPath("$.stockQuantity").value(5));
        assertThat(redis.hasKey("products::id:" + product)).isTrue();

        String body = checkout(alice, line(product, 2)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.orderStatus").value("PENDING"))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].quantity").value(2))
                .andExpect(jsonPath("$.totalAmount").value(27.64))
                .andReturn().getResponse().getContentAsString();
        long order = json.readValue(body, OrderResponse.class).getId();
        assertThat(scalar("""
                select count(*) from orders where id = ? and user_id = ? and order_status = 'PENDING'
                and subtotal = 20 and tax_amount = 1.65 and shipping_cost = 5.99 and total_amount = 27.64
                """, order, alice.id())).isOne();
        assertThat(scalar("""
                select count(*) from order_items where order_id = ? and product_id = ?
                and quantity = 2 and unit_price = 10 and subtotal = 20
                """, order, product)).isOne();
        assertThat(stock(product)).isEqualTo(3);
        mvc.perform(get("/api/products/{id}", product)).andExpect(status().isOk())
                .andExpect(jsonPath("$.stockQuantity").value(3));
    }

    @Test
    void anotherCustomerCannotReadOrPayForTheOrder() throws Exception {
        Customer bob = register();
        checkout(alice, line(product(1), 1)).andExpect(status().isCreated());
        long order = scalar("select id from orders where user_id = ?", alice.id());
        mvc.perform(get("/api/orders/{id}", order).header("Authorization", alice.bearer()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(order));
        mvc.perform(get("/api/orders/{id}", order).header("Authorization", bob.bearer()))
                .andExpect(status().isNotFound());
        long method = scalar("select id from payment_methods where method_name = 'credit_card'");
        mvc.perform(post("/api/orders/{id}/payments", order).header("Authorization", bob.bearer())
                .contentType(APPLICATION_JSON).content("{\"paymentMethodId\":" + method + "}"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.message").value("Order not found"));
        assertThat(scalar("select count(*) from payments where order_id = ?", order)).isZero();
        assertThat(scalar("select user_id from orders where id = ? and order_status = 'PENDING'", order))
                .isEqualTo(alice.id());
    }

    @Test
    void insufficientStockOnSecondLineRollsBackFirstLineAndOrder() throws Exception {
        long first = product(5);
        long second = product(1);
        checkout(alice, line(first, 2), line(second, 2)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Insufficient stock for product: Notebook"));
        assertThat(stock(first)).isEqualTo(5);
        assertThat(stock(second)).isOne();
        assertThat(scalar("select count(*) from orders where user_id = ?", alice.id())).isZero();
        assertThat(scalar("select count(*) from order_items where product_id in (?, ?)", first, second)).isZero();
    }

    @Test
    void concurrentBuyersCannotBothPurchaseTheLastUnit() throws Exception {
        Customer bob = register();
        long product = product(1);
        String item = line(product, 1);
        // Hold the row until PostgreSQL confirms both requests are blocked on it.
        try (var workers = Executors.newVirtualThreadPerTaskExecutor();
             Connection gate = db.getDataSource().getConnection()) {
            gate.setAutoCommit(false);
            try (var lock = gate.prepareStatement("select id from products where id = ? for update")) {
                lock.setLong(1, product);
                lock.execute();
            }
            var a = workers.submit(() -> checkout(alice, item));
            var b = workers.submit(() -> checkout(bob, item));
            try {
                await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                        assertThat(scalar("""
                                select count(*) from pg_stat_activity where datname = current_database()
                                and wait_event_type = 'Lock' and query ilike '%products%'
                                """)).isEqualTo(2));
            } finally {
                gate.rollback();
            }
            var first = a.get(10, TimeUnit.SECONDS);
            var second = b.get(10, TimeUnit.SECONDS);
            boolean aliceWon = first.andReturn().getResponse().getStatus() == 201;
            (aliceWon ? first : second).andExpect(status().isCreated());
            (aliceWon ? second : first).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("Insufficient stock for product: Notebook"));
            assertThat(scalar("select user_id from orders where user_id in (?, ?)", alice.id(), bob.id()))
                    .isEqualTo(aliceWon ? alice.id() : bob.id());
            assertThat(scalar("select quantity from order_items where product_id = ?", product)).isOne();
            assertThat(stock(product)).isZero();
        }
    }
}

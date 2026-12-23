package com.example.ecommerce;

import com.example.ecommerce.models.dto.response.AuthResponse;
import com.example.ecommerce.payment.PaymentGateway;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Runs the full application against a throwaway PostgreSQL and Redis. Nothing is rolled back between tests:
 * the helpers create their own users and products, so tests do not depend on each other's data.
 */
@SpringBootTest(properties = {
        "spring.docker.compose.skip.in-tests=false",
        "spring.docker.compose.file=src/test/resources/compose-test.yaml",
        "spring.docker.compose.arguments[0]=--project-name=checkout-${random.uuid}",
        "spring.docker.compose.stop.command=down",
        "app.admin.email=",
        "app.admin.password=",
        "app.pricing.tax-rate=0.0825",
        "app.pricing.shipping-fee=5.99",
        "app.orders.max-pending-per-user=3",
        "jwt.secret=test-only-secret-0123456789abcdef0123456789abcdef",
        "spring.mail.host=localhost",
        "app.mail.from=test@ecommerce.local",
        "app.password-reset.url=http://localhost:3000/reset-password",
        "app.email-verification.url=http://localhost:3000/verify-email",
        "API_DOCS_ENABLED=true",
        // Every test registers from the same IP
        "app.registration.max-per-ip-per-hour=1000000"
})
@AutoConfigureMockMvc
public abstract class IntegrationTest {

    protected static final String PASSWORD = "Checkout123!";

    @Autowired protected MockMvc mvc;
    @Autowired protected JdbcTemplate db;
    @Autowired protected ObjectMapper json;
    /** No test sends real email. */
    @MockitoBean protected JavaMailSender mail;
    /** The manual gateway, unless a test makes it answer like a provider. */
    @MockitoSpyBean protected PaymentGateway gateway;

    /** A registered customer with one address and a ready-to-send Authorization header. */
    protected record Customer(long id, String email, long address, String bearer) {}

    /** Runs a statement that returns a single number, e.g. a count or "insert ... returning id". */
    protected long scalar(String sql, Object... args) {
        return db.queryForObject(sql, Long.class, args);
    }

    /** A customer who has verified the email address and so may place orders. */
    protected Customer register() throws Exception {
        Customer customer = registerUnverified();
        db.update("update users set email_verified_at = now() where id = ?", customer.id());
        return customer;
    }

    /** A customer as registration leaves them. */
    protected Customer registerUnverified() throws Exception {
        String email = UUID.randomUUID() + "@example.com";
        String body = mvc.perform(post("/api/auth/register").contentType(APPLICATION_JSON).content("""
                {"email":"%s","password":"%s","firstName":"Test","lastName":"Buyer"}
                """.formatted(email, PASSWORD))).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long user = scalar("select id from users where email = ?", email);
        long address = scalar("""
                insert into addresses(user_id, address_type, street_address, city, state_province, postal_code, country)
                values (?, 'BOTH', '1 Main', 'Boston', 'MA', '02108', 'US') returning id
                """, user);
        return new Customer(user, email, address, "Bearer " + json.readValue(body, AuthResponse.class).getToken());
    }

    protected Customer registerAdmin() throws Exception {
        Customer admin = register();
        db.update("update users set role = 'ADMIN' where id = ?", admin.id());
        return admin;
    }

    /** An active product named Notebook, 10.00 each, in its own category and subcategory. */
    protected long product(int stock) {
        String slug = UUID.randomUUID().toString();
        long category = scalar("insert into categories(name, slug) values (?, ?) returning id", slug, slug);
        long subcategory = scalar("insert into subcategories(category_id, name, slug) values (?, ?, ?) returning id",
                category, slug, slug);
        return scalar("""
                insert into products(subcategory_id, name, slug, sku, price, stock_quantity)
                values (?, 'Notebook', ?, ?, 10.00, ?) returning id
                """, subcategory, slug, "SKU-" + slug, stock);
    }

    protected long stock(long product) {
        return scalar("select stock_quantity from products where id = ?", product);
    }

    /** One line of a checkout body. */
    protected static String line(long product, int quantity) {
        return """
                {"productId":%d,"quantity":%d}
                """.formatted(product, quantity);
    }

    protected static String orderBody(Customer customer, String... lines) {
        return """
                {"shippingAddressId":%d,"billingAddressId":%d,"items":[%s]}
                """.formatted(customer.address(), customer.address(), String.join(",", lines));
    }

    protected ResultActions checkout(Customer customer, String... lines) throws Exception {
        return send(customer, post("/api/orders"), orderBody(customer, lines));
    }

    /** Checks out and returns the new order's id. */
    protected long placeOrder(Customer customer, String... lines) throws Exception {
        String body = checkout(customer, lines).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("id").asLong();
    }

    protected ResultActions send(Customer customer, MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header("Authorization", customer.bearer()));
    }

    protected ResultActions send(Customer customer, MockHttpServletRequestBuilder request, String body) throws Exception {
        return send(customer, request.contentType(APPLICATION_JSON).content(body));
    }
}

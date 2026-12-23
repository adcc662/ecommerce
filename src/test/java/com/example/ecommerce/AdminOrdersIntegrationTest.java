package com.example.ecommerce;

import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** What an admin needs to process an order: who ordered, what, where it goes and how it is paid. */
class AdminOrdersIntegrationTest extends IntegrationTest {

    @Autowired EntityManagerFactory entityManagerFactory;

    private Customer admin;
    private Customer customer;
    private long product;

    @BeforeEach
    void setUp() throws Exception {
        admin = registerAdmin();
        customer = register();
        product = product(20);
    }

    private long startPayment(long order) throws Exception {
        String body = send(customer, post("/api/orders/{id}/payments", order), "{\"paymentMethodId\":%d}"
                .formatted(scalar("select id from payment_methods where method_name = 'bank_transfer'")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("id").asLong();
    }

    private String orderNumber(long order) {
        return db.queryForObject("select order_number from orders where id = ?", String.class, order);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/admin/orders", "/api/admin/orders/1", "/api/admin/payments"})
    void onlyAdminsMayLook(String path) throws Exception {
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        send(customer, get(path)).andExpect(status().isForbidden());
    }

    @Test
    void anOrderShowsTheCustomerAddressesItemsAndPayments() throws Exception {
        db.update("update users set phone = '555-0100' where id = ?", customer.id());
        long order = placeOrder(customer, line(product, 2));
        long payment = startPayment(order);

        send(admin, get("/api/admin/orders/{id}", order)).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(order))
                .andExpect(jsonPath("$.orderNumber").value(orderNumber(order)))
                .andExpect(jsonPath("$.orderStatus").value("PENDING"))
                .andExpect(jsonPath("$.subtotal").value(20.00))
                .andExpect(jsonPath("$.totalAmount").value(27.64))
                .andExpect(jsonPath("$.customer.id").value(customer.id()))
                .andExpect(jsonPath("$.customer.email").value(customer.email()))
                .andExpect(jsonPath("$.customer.firstName").value("Test"))
                .andExpect(jsonPath("$.customer.lastName").value("Buyer"))
                .andExpect(jsonPath("$.customer.phone").value("555-0100"))
                .andExpect(jsonPath("$.customer.length()").value(5))
                .andExpect(jsonPath("$.shippingAddress.streetAddress").value("1 Main"))
                .andExpect(jsonPath("$.billingAddress.city").value("Boston"))
                .andExpect(jsonPath("$.items[0].productId").value(product))
                .andExpect(jsonPath("$.items[0].quantity").value(2))
                .andExpect(jsonPath("$.payments.length()").value(1))
                .andExpect(jsonPath("$.payments[0].id").value(payment))
                .andExpect(jsonPath("$.payments[0].status").value("PENDING"))
                .andExpect(jsonPath("$.payments[0].paymentMethod").value("bank_transfer"));
        send(admin, get("/api/admin/orders/{id}", Long.MAX_VALUE)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Order not found"));
    }

    @Test
    void ordersAreListedNewestFirstAndFilteredByStatus() throws Exception {
        long older = placeOrder(customer, line(product, 1));
        long newer = placeOrder(customer, line(product, 1));
        send(customer, post("/api/orders/{id}/cancel", newer)).andExpect(status().isOk());

        send(admin, get("/api/admin/orders")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(newer))
                .andExpect(jsonPath("$.content[1].id").value(older))
                .andExpect(jsonPath("$.size").value(10));
        send(admin, get("/api/admin/orders").param("status", "PENDING").param("size", "1"))
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(older))
                .andExpect(jsonPath("$.content[0].customer.email").value(customer.email()));
        send(admin, get("/api/admin/orders").param("status", "CANCELLED"))
                .andExpect(jsonPath("$.content[0].id").value(newer));
        send(admin, get("/api/admin/orders").param("page", "1").param("size", "1"))
                .andExpect(jsonPath("$.content[0].id").value(older));
    }

    @Test
    void anAdminFindsAPaymentConfirmsItAndShipsTheOrder() throws Exception {
        long order = placeOrder(customer, line(product, 1));
        startPayment(order);

        String page = send(admin, get("/api/admin/payments").param("status", "PENDING")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].orderId").value(order))
                .andExpect(jsonPath("$.content[0].orderNumber").value(orderNumber(order)))
                .andExpect(jsonPath("$.content[0].customerEmail").value(customer.email()))
                .andExpect(jsonPath("$.content[0].paymentMethod").value("bank_transfer"))
                .andExpect(jsonPath("$.content[0].amount").value(16.82))
                .andReturn().getResponse().getContentAsString();
        long payment = json.readTree(page).get("content").get(0).get("id").asLong();

        send(admin, patch("/api/payments/{id}/status", payment).param("status", "COMPLETED"))
                .andExpect(status().isOk());

        send(admin, get("/api/admin/payments").param("status", "COMPLETED"))
                .andExpect(jsonPath("$.content[0].id").value(payment));
        send(admin, get("/api/admin/orders").param("status", "PROCESSING"))
                .andExpect(jsonPath("$.content[0].id").value(order));
        send(admin, patch("/api/orders/{id}/status", order).param("status", "SHIPPED")).andExpect(status().isOk());
        send(admin, get("/api/admin/orders/{id}", order)).andExpect(jsonPath("$.orderStatus").value("SHIPPED"))
                .andExpect(jsonPath("$.payments[0].status").value("COMPLETED"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/admin/orders", "/api/admin/payments"})
    void anUnknownStatusIsRejectedAndTheSizeIsCapped(String path) throws Exception {
        send(admin, get(path).param("status", "NOPE")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid value for parameter 'status'"));
        send(admin, get(path).param("size", "5000")).andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(100));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/admin/orders", "/api/admin/payments"})
    void aLongerListNeedsNoMoreQueries(String path) throws Exception {
        for (int i = 0; i < 6; i++) {
            customer = register();
            startPayment(placeOrder(customer, line(product(5), 1)));
        }

        assertThat(statementsFor(path, 6)).isEqualTo(statementsFor(path, 2));
    }

    private long statementsFor(String path, int size) throws Exception {
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        try {
            statistics.clear();
            send(admin, get(path).param("size", String.valueOf(size)))
                    .andExpect(jsonPath("$.content.length()").value(size));
            return statistics.getPrepareStatementCount();
        } finally {
            statistics.setStatisticsEnabled(false);
        }
    }
}

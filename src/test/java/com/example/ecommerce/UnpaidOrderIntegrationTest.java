package com.example.ecommerce;

import com.example.ecommerce.service.OrderService;
import com.example.ecommerce.service.UnpaidOrderExpiryJob;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** How long an unpaid order keeps its stock: 30 minutes, or 7 days while it waits for an offline payment. */
class UnpaidOrderIntegrationTest extends IntegrationTest {

    @Autowired UnpaidOrderExpiryJob job;
    @Autowired OrderService orders;

    private Customer customer;
    private long product;

    @BeforeEach
    void setUp() throws Exception {
        customer = register();
        product = product(5);
    }

    /** An order of 2 units placed some time ago. */
    private long orderPlaced(Duration ago) throws Exception {
        long order = placeOrder(customer, line(product, 2));
        db.update("update orders set created_at = now() - ? * interval '1 second' where id = ?", ago.toSeconds(), order);
        return order;
    }

    private void startPayment(long order, String method) throws Exception {
        long id = scalar("select id from payment_methods where method_name = ?", method);
        send(customer, post("/api/orders/{id}/payments", order), "{\"paymentMethodId\":%d}".formatted(id))
                .andExpect(status().isCreated());
    }

    private String orderStatus(long order) {
        return db.queryForObject("select order_status from orders where id = ?", String.class, order);
    }

    private String paymentStatus(long order) {
        return db.queryForObject("select payment_status from payments where order_id = ?", String.class, order);
    }

    @ParameterizedTest
    @ValueSource(strings = {"bank_transfer", "cash_on_delivery"})
    void anOrderAwaitingAnOfflinePaymentOutlivesTheNormalLimit(String method) throws Exception {
        long order = orderPlaced(Duration.ofDays(6));
        startPayment(order, method);

        job.expireUnpaidOrders();
        // The payment may start after the job listed the order, so the check under the lock decides
        assertThat(orders.expireUnpaidOrder(order, Instant.now())).isFalse();

        assertThat(orderStatus(order)).isEqualTo("PENDING");
        assertThat(paymentStatus(order)).isEqualTo("PENDING");
        assertThat(stock(product)).isEqualTo(3);
    }

    @Test
    void anOrderAwaitingAnOfflinePaymentIsCancelledAfterSevenDays() throws Exception {
        long order = orderPlaced(Duration.ofDays(7).plusMinutes(1));
        startPayment(order, "bank_transfer");

        job.expireUnpaidOrders();

        assertThat(orderStatus(order)).isEqualTo("CANCELLED");
        assertThat(paymentStatus(order)).isEqualTo("FAILED");
        assertThat(stock(product)).isEqualTo(5);
    }

    @Test
    void otherUnpaidOrdersKeepTheNormalLimit() throws Exception {
        long withoutPayment = orderPlaced(Duration.ofMinutes(31));
        long withCardPayment = orderPlaced(Duration.ofMinutes(31));
        startPayment(withCardPayment, "credit_card");
        long recent = placeOrder(customer, line(product, 1));

        job.expireUnpaidOrders();

        assertThat(orderStatus(withoutPayment)).isEqualTo("CANCELLED");
        assertThat(orderStatus(withCardPayment)).isEqualTo("CANCELLED");
        assertThat(paymentStatus(withCardPayment)).isEqualTo("FAILED");
        assertThat(orderStatus(recent)).isEqualTo("PENDING");
        assertThat(stock(product)).isEqualTo(4);
    }

    @Test
    void aFailedOfflinePaymentNoLongerKeepsTheOrder() throws Exception {
        long order = orderPlaced(Duration.ofHours(1));
        startPayment(order, "bank_transfer");
        db.update("update payments set payment_status = 'FAILED' where order_id = ?", order);

        job.expireUnpaidOrders();

        assertThat(orderStatus(order)).isEqualTo("CANCELLED");
        assertThat(stock(product)).isEqualTo(5);
    }

    @Test
    void paymentMethodsSayWhetherTheyArePaidOffline() throws Exception {
        send(customer, get("/api/payment-methods")).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.offline == true)].name")
                        .value(containsInAnyOrder("bank_transfer", "cash_on_delivery")))
                .andExpect(jsonPath("$[?(@.offline == false)].name")
                        .value(containsInAnyOrder("credit_card", "debit_card", "paypal", "stripe")));
    }
}

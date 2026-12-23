package com.example.ecommerce;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.ResultActions;

import java.sql.Connection;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/** Cart changes that overlap a checkout, or each other, act as if they came one after the other. */
class CartConcurrencyIntegrationTest extends IntegrationTest {

    private ResultActions cart(Customer customer, String method, String action, long product, int quantity)
            throws Exception {
        return send(customer, request(HttpMethod.valueOf(method), "/api/cart/" + action)
                .param("productId", String.valueOf(product)).param("quantity", String.valueOf(quantity)));
    }

    private long unitsInCart(Customer customer) {
        return scalar("select coalesce(sum(quantity), 0) from shopping_cart where user_id = ?", customer.id());
    }

    /** Holds the customer's cart lines until both requests wait, the second behind the first; returns their statuses. */
    private List<Integer> overlap(Customer customer, Callable<ResultActions> first, Callable<ResultActions> second)
            throws Exception {
        try (var workers = Executors.newVirtualThreadPerTaskExecutor();
             Connection holder = db.getDataSource().getConnection()) {
            holder.setAutoCommit(false);
            try (var lock = holder.prepareStatement("select 1 from shopping_cart where user_id = ? for update")) {
                lock.setLong(1, customer.id());
                lock.execute();
                var firstAnswer = workers.submit(first);
                awaitWaitingSessions(1);
                var secondAnswer = workers.submit(second);
                awaitWaitingSessions(2);
                holder.rollback();
                return List.of(firstAnswer.get(10, TimeUnit.SECONDS).andReturn().getResponse().getStatus(),
                        secondAnswer.get(10, TimeUnit.SECONDS).andReturn().getResponse().getStatus());
            } finally {
                holder.rollback();
            }
        }
    }

    private void awaitWaitingSessions(int count) {
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(scalar("""
                select count(*) from pg_stat_activity where datname = current_database() and wait_event_type = 'Lock'
                """)).isEqualTo(count));
    }

    @ParameterizedTest
    @CsvSource({"PUT, update, 404, 0", "DELETE, remove, 404, 0", "DELETE, clear, 204, 0", "POST, add, 201, 2"})
    void aCartChangeDuringCheckoutActsAsIfItCameAfter(String method, String action, int answer, int left)
            throws Exception {
        Customer customer = register();
        long product = product(10);
        cart(customer, "POST", "add", product, 3);

        var statuses = overlap(customer, () -> checkout(customer, line(product, 3)),
                () -> cart(customer, method, action, product, 2));

        assertThat(statuses).containsExactly(201, answer);
        assertThat(unitsInCart(customer)).isEqualTo(left);
    }

    @Test
    void twoAddsAtOnceAddUp() throws Exception {
        Customer customer = register();
        long product = product(10);
        cart(customer, "POST", "add", product, 1);

        var statuses = overlap(customer, () -> cart(customer, "POST", "add", product, 2),
                () -> cart(customer, "POST", "add", product, 3));

        assertThat(statuses).containsExactly(201, 201);
        assertThat(unitsInCart(customer)).isEqualTo(6);
    }
}

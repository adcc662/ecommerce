package com.example.ecommerce;

import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;

import java.sql.Connection;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class FavoritesIntegrationTest extends IntegrationTest {

    @Autowired EntityManagerFactory entityManagerFactory;

    private Customer alice;

    @BeforeEach
    void setUp() throws Exception {
        alice = register();
    }

    private ResultActions add(Customer customer, long product) throws Exception {
        return send(customer, put("/api/favorites/{productId}", product));
    }

    private ResultActions list(Customer customer) throws Exception {
        return send(customer, get("/api/favorites").param("size", "100")).andExpect(status().isOk());
    }

    private long favorites(Customer customer) {
        return scalar("select count(*) from favorites where user_id = ?", customer.id());
    }

    @Test
    void favoritesListActiveProductsMostRecentlyAddedFirst() throws Exception {
        long first = product(1);
        long second = product(2);
        long third = product(3);
        add(alice, second).andExpect(status().isNoContent());
        add(alice, first).andExpect(status().isNoContent());
        add(alice, third).andExpect(status().isNoContent());
        add(register(), product(1)).andExpect(status().isNoContent());
        db.update("update products set is_active = false where id = ?", third);

        list(alice).andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].id").value(first))
                .andExpect(jsonPath("$.content[0].name").value("Notebook"))
                .andExpect(jsonPath("$.content[0].stockQuantity").value(1))
                .andExpect(jsonPath("$.content[1].id").value(second));
    }

    @Test
    void favoritesArePagedAndTheSizeIsCapped() throws Exception {
        long older = product(1);
        add(alice, older).andExpect(status().isNoContent());
        add(alice, product(1)).andExpect(status().isNoContent());

        send(alice, get("/api/favorites").param("page", "1").param("size", "1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(older));
        send(alice, get("/api/favorites").param("size", "5000")).andExpect(jsonPath("$.size").value(100));
    }

    @Test
    void aLongerFavoriteListNeedsNoMoreQueries() throws Exception {
        Customer bob = register();
        for (int i = 0; i < 2; i++) {
            add(alice, product(1));
        }
        for (int i = 0; i < 12; i++) {
            add(bob, product(1));
        }

        assertThat(statementsToList(bob, 12)).isEqualTo(statementsToList(alice, 2));
    }

    private long statementsToList(Customer customer, int expected) throws Exception {
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        try {
            statistics.clear();
            list(customer).andExpect(jsonPath("$.content.length()").value(expected));
            return statistics.getPrepareStatementCount();
        } finally {
            statistics.setStatisticsEnabled(false);
        }
    }

    @Test
    void addingAFavoriteTwiceKeepsOne() throws Exception {
        long product = product(1);

        add(alice, product).andExpect(status().isNoContent());
        add(alice, product).andExpect(status().isNoContent());

        assertThat(favorites(alice)).isOne();
    }

    @Test
    void twoSimultaneousAddsBothSucceed() throws Exception {
        long product = product(1);
        // Hold the product so both inserts are in flight at once.
        try (var workers = Executors.newVirtualThreadPerTaskExecutor();
             Connection gate = db.getDataSource().getConnection()) {
            gate.setAutoCommit(false);
            try (var lock = gate.prepareStatement("select id from products where id = ? for update")) {
                lock.setLong(1, product);
                lock.execute();
            }
            var a = workers.submit(() -> add(alice, product));
            var b = workers.submit(() -> add(alice, product));
            try {
                await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                        assertThat(scalar("""
                                select count(*) from pg_stat_activity where datname = current_database()
                                and wait_event_type = 'Lock' and query ilike '%favorites%'
                                """)).isEqualTo(2));
            } finally {
                gate.rollback();
            }
            a.get(10, TimeUnit.SECONDS).andExpect(status().isNoContent());
            b.get(10, TimeUnit.SECONDS).andExpect(status().isNoContent());
        }
        assertThat(favorites(alice)).isOne();
    }

    @Test
    void missingAndInactiveProductsCannotBeAdded() throws Exception {
        long inactive = product(1);
        db.update("update products set is_active = false where id = ?", inactive);

        add(alice, inactive).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Product not found"));
        add(alice, Long.MAX_VALUE).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Product not found"));

        assertThat(favorites(alice)).isZero();
    }

    @Test
    void removingAFavoriteAlwaysSucceedsAndOnlyAffectsTheCaller() throws Exception {
        Customer bob = register();
        long product = product(1);
        add(alice, product);
        add(bob, product);

        send(alice, delete("/api/favorites/{productId}", product)).andExpect(status().isNoContent());
        send(alice, delete("/api/favorites/{productId}", product)).andExpect(status().isNoContent());
        send(alice, delete("/api/favorites/{productId}", Long.MAX_VALUE)).andExpect(status().isNoContent());

        assertThat(favorites(alice)).isZero();
        assertThat(favorites(bob)).isOne();
    }

    @Test
    void favoritesNeedALogin() throws Exception {
        mvc.perform(get("/api/favorites")).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/favorites/1")).andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/favorites/1")).andExpect(status().isUnauthorized());
    }
}

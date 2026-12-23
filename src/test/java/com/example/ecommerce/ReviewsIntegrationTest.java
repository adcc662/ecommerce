package com.example.ecommerce;

import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;

import java.sql.Connection;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ReviewsIntegrationTest extends IntegrationTest {

    @Autowired EntityManagerFactory entityManagerFactory;

    private Customer alice;
    private long product;

    @BeforeEach
    void setUp() throws Exception {
        alice = register();
        product = product(100);
    }

    private ResultActions review(Customer customer, long id, String body) throws Exception {
        return send(customer, put("/api/products/{id}/reviews/mine", id), body);
    }

    private ResultActions rate(Customer customer, int rating) throws Exception {
        return review(customer, product, "{\"rating\":" + rating + "}");
    }

    private ResultActions reviews() throws Exception {
        return mvc.perform(get("/api/products/{id}/reviews", product));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private long reviewCount() {
        return scalar("select count(*) from product_reviews where product_id = ?", product);
    }

    @Test
    void aProductWithoutReviewsHasNoAverage() throws Exception {
        reviews().andExpect(status().isOk())
                .andExpect(jsonPath("$.averageRating").value(nullValue()))
                .andExpect(jsonPath("$.reviewCount").value(0))
                .andExpect(jsonPath("$.reviews.content.length()").value(0));
    }

    @Test
    void aReviewIsStoredAndListedWithoutTheEmailOrFullLastName() throws Exception {
        review(alice, product, "{\"rating\":4,\"title\":\"Good\",\"comment\":\"Solid notebook\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.rating").value(4))
                .andExpect(jsonPath("$.title").value("Good"))
                .andExpect(jsonPath("$.comment").value("Solid notebook"))
                .andExpect(jsonPath("$.author").value("Test B."))
                .andExpect(jsonPath("$.verifiedPurchase").value(false))
                .andExpect(jsonPath("$.createdAt").isString())
                .andExpect(jsonPath("$.updatedAt").isString());
        assertThat(scalar("""
                select count(*) from product_reviews where product_id = ? and user_id = ? and rating = 4
                and title = 'Good' and comment = 'Solid notebook' and not is_verified_purchase
                """, product, alice.id())).isOne();

        String listed = reviews().andExpect(status().isOk())
                .andExpect(jsonPath("$.reviewCount").value(1))
                .andExpect(jsonPath("$.averageRating").value(4.0))
                .andExpect(jsonPath("$.reviews.content[0].author").value("Test B."))
                .andReturn().getResponse().getContentAsString();
        assertThat(listed).doesNotContain(alice.email()).doesNotContain("Buyer");
    }

    @Test
    void reviewingAgainReplacesTheReview() throws Exception {
        JsonNode first = body(review(alice, product, "{\"rating\":2,\"title\":\"Meh\",\"comment\":\"Bent\"}"));

        JsonNode second = body(rate(alice, 5).andExpect(status().isOk())
                .andExpect(jsonPath("$.rating").value(5))
                .andExpect(jsonPath("$.title").value(nullValue()))
                .andExpect(jsonPath("$.comment").value(nullValue())));

        assertThat(reviewCount()).isOne();
        assertThat(second.get("id").asLong()).isEqualTo(first.get("id").asLong());
        assertThat(second.get("createdAt").asString()).isEqualTo(first.get("createdAt").asString());
        assertThat(Instant.parse(second.get("updatedAt").asString()))
                .isAfter(Instant.parse(first.get("updatedAt").asString()));
    }

    @Test
    void averageAndCountCoverAllReviewsAndTheNewestComeFirst() throws Exception {
        rate(alice, 5).andExpect(status().isOk());
        rate(register(), 4).andExpect(status().isOk());
        rate(register(), 4).andExpect(status().isOk());
        rate(alice, 5).andExpect(status().isOk());

        mvc.perform(get("/api/products/{id}/reviews", product).param("size", "2")).andExpect(status().isOk())
                .andExpect(jsonPath("$.averageRating").value(4.3))
                .andExpect(jsonPath("$.reviewCount").value(3))
                .andExpect(jsonPath("$.reviews.content.length()").value(2))
                .andExpect(jsonPath("$.reviews.content[0].rating").value(4))
                .andExpect(jsonPath("$.reviews.content[1].rating").value(4));
        mvc.perform(get("/api/products/{id}/reviews", product).param("size", "2").param("page", "1"))
                .andExpect(jsonPath("$.reviewCount").value(3))
                .andExpect(jsonPath("$.reviews.content.length()").value(1))
                .andExpect(jsonPath("$.reviews.content[0].rating").value(5));
        mvc.perform(get("/api/products/{id}/reviews", product).param("size", "5000"))
                .andExpect(jsonPath("$.reviews.size").value(100));
    }

    @Test
    void aLongerReviewListNeedsNoMoreQueries() throws Exception {
        rate(alice, 3);
        rate(register(), 3);
        long forTwo = statementsToList(2);
        for (int i = 0; i < 6; i++) {
            rate(register(), 3);
        }

        assertThat(statementsToList(8)).isEqualTo(forTwo);
    }

    private long statementsToList(int expected) throws Exception {
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        try {
            statistics.clear();
            reviews().andExpect(jsonPath("$.reviews.content.length()").value(expected));
            return statistics.getPrepareStatementCount();
        } finally {
            statistics.setStatisticsEnabled(false);
        }
    }

    @Test
    void onlyADeliveredOrderOfTheReviewerVerifiesThePurchase() throws Exception {
        long order = placeOrder(alice, line(product, 1));
        rate(alice, 5).andExpect(jsonPath("$.verifiedPurchase").value(false));

        db.update("update orders set order_status = 'DELIVERED' where id = ?", order);

        rate(alice, 5).andExpect(jsonPath("$.verifiedPurchase").value(true));
        rate(register(), 5).andExpect(jsonPath("$.verifiedPurchase").value(false));
        review(alice, product(1), "{\"rating\":5}").andExpect(jsonPath("$.verifiedPurchase").value(false));
        assertThat(scalar("select count(*) from product_reviews where product_id = ? and is_verified_purchase",
                product)).isOne();
    }

    @Test
    void twoSimultaneousReviewsBothSucceed() throws Exception {
        // Hold the product so both inserts are in flight at once.
        try (var workers = Executors.newVirtualThreadPerTaskExecutor();
             Connection gate = db.getDataSource().getConnection()) {
            gate.setAutoCommit(false);
            try (var lock = gate.prepareStatement("select id from products where id = ? for update")) {
                lock.setLong(1, product);
                lock.execute();
            }
            var a = workers.submit(() -> rate(alice, 4));
            var b = workers.submit(() -> rate(alice, 4));
            try {
                await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                        assertThat(scalar("""
                                select count(*) from pg_stat_activity where datname = current_database()
                                and wait_event_type = 'Lock' and query ilike '%product_reviews%'
                                """)).isEqualTo(2));
            } finally {
                gate.rollback();
            }
            a.get(10, TimeUnit.SECONDS).andExpect(status().isOk()).andExpect(jsonPath("$.rating").value(4));
            b.get(10, TimeUnit.SECONDS).andExpect(status().isOk()).andExpect(jsonPath("$.rating").value(4));
        }
        assertThat(reviewCount()).isOne();
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"rating\":0}", "{\"rating\":6}"})
    void theRatingIsRequiredAndBetweenOneAndFive(String body) throws Exception {
        review(alice, product, body).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.rating").exists());

        assertThat(reviewCount()).isZero();
    }

    @Test
    void aFractionalRatingIsRejectedInsteadOfCutToAWholeOne() throws Exception {
        review(alice, product, "{\"rating\":4.5}").andExpect(status().isBadRequest());

        assertThat(reviewCount()).isZero();
    }

    @Test
    void titleAndCommentHaveALengthLimit() throws Exception {
        String body = "{\"rating\":5,\"title\":\"%s\",\"comment\":\"%s\"}";

        review(alice, product, body.formatted("t".repeat(256), "c".repeat(5001))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.title").exists())
                .andExpect(jsonPath("$.errors.comment").exists());
        assertThat(reviewCount()).isZero();

        review(alice, product, body.formatted("t".repeat(255), "c".repeat(5000))).andExpect(status().isOk());
        assertThat(reviewCount()).isOne();
    }

    @Test
    void deletingRemovesOnlyTheCallersReview() throws Exception {
        rate(alice, 1);
        rate(register(), 5);

        send(alice, delete("/api/products/{id}/reviews/mine", product)).andExpect(status().isNoContent());

        assertThat(reviewCount()).isOne();
        assertThat(scalar("select count(*) from product_reviews where user_id = ?", alice.id())).isZero();
        send(alice, delete("/api/products/{id}/reviews/mine", product)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Review not found"));
    }

    @Test
    void missingAndInactiveProductsHaveNoReviews() throws Exception {
        rate(alice, 5);
        db.update("update products set is_active = false where id = ?", product);

        for (long id : new long[] {product, Long.MAX_VALUE}) {
            mvc.perform(get("/api/products/{id}/reviews", id)).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.message").value("Product not found"));
            review(alice, id, "{\"rating\":1}").andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.message").value("Product not found"));
            send(alice, delete("/api/products/{id}/reviews/mine", id)).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.message").value("Product not found"));
        }
        assertThat(scalar("select rating from product_reviews where product_id = ?", product)).isEqualTo(5);
    }

    @Test
    void writingAReviewNeedsALogin() throws Exception {
        mvc.perform(put("/api/products/{id}/reviews/mine", product).contentType(APPLICATION_JSON)
                .content("{\"rating\":5}")).andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/products/{id}/reviews/mine", product)).andExpect(status().isUnauthorized());

        assertThat(reviewCount()).isZero();
    }

    @Test
    void aProductWithTheSlugReviewsIsStillFoundBySlug() throws Exception {
        db.update("delete from products where slug = 'reviews'");
        db.update("update products set slug = 'reviews' where id = ?", product);

        mvc.perform(get("/api/products/slug/reviews")).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(product));
    }
}

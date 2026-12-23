package com.example.ecommerce;

import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.Properties;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CatalogPerformanceIntegrationTest extends IntegrationTest {

    @Autowired EntityManagerFactory entityManagerFactory;
    @Autowired StringRedisTemplate redis;

    /** Creates products that share a keyword, each with its own category, subcategory and two images. */
    private String productsWithSharedKeyword(int count) {
        String keyword = UUID.randomUUID().toString();
        for (int i = 0; i < count; i++) {
            long id = product(1);
            db.update("update products set name = ? where id = ?", keyword + " " + i, id);
            db.update("insert into product_images(product_id, image_url) values (?, 'a.png'), (?, 'b.png')", id, id);
        }
        return keyword;
    }

    private long statementsToSearch(String keyword, int expected) throws Exception {
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        try {
            statistics.clear();
            mvc.perform(get("/api/products/search").param("keyword", keyword)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(expected))
                    .andExpect(jsonPath("$[0].imageUrls.length()").value(2));
            return statistics.getPrepareStatementCount();
        } finally {
            statistics.setStatisticsEnabled(false);
        }
    }

    @Test
    void aLongerProductListNeedsNoMoreQueries() throws Exception {
        long forTwo = statementsToSearch(productsWithSharedKeyword(2), 2);
        long forTwelve = statementsToSearch(productsWithSharedKeyword(12), 12);

        assertThat(forTwelve).isEqualTo(forTwo);
    }

    private long callsOf(String command) {
        Properties stats = redis.execute(
                (org.springframework.data.redis.core.RedisCallback<Properties>) connection ->
                        connection.serverCommands().info("commandstats"));
        String line = stats.getProperty("cmdstat_" + command, "calls=0,");
        return Long.parseLong(line.replaceAll("^calls=(\\d+),.*$", "$1"));
    }

    @Test
    void clearingTheProductCacheDoesNotBlockRedisWithKeys() throws Exception {
        long product = product(5);
        mvc.perform(get("/api/products/{id}", product)).andExpect(status().isOk());
        assertThat(redis.hasKey("products::id:" + product)).isTrue();
        long keysCalls = callsOf("keys");

        checkout(register(), line(product, 1)).andExpect(status().isCreated());

        assertThat(redis.hasKey("products::id:" + product)).isFalse();
        assertThat(callsOf("keys")).isEqualTo(keysCalls);
    }
}

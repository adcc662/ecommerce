package com.example.ecommerce;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.endsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Rules every migration must keep. */
class SchemaIntegrationTest extends IntegrationTest {

    @Test
    void everyTimestampStoresItsTimeZone() {
        assertThat(db.queryForList("""
                select table_name || '.' || column_name from information_schema.columns
                where table_schema = 'public' and table_name <> 'flyway_schema_history'
                and data_type = 'timestamp without time zone'
                """, String.class)).isEmpty();
    }

    @Test
    void orderAndPaymentStatusAreRequired() {
        assertThat(db.queryForList("""
                select table_name || '.' || column_name from information_schema.columns
                where table_schema = 'public' and column_name in ('order_status', 'payment_status')
                and is_nullable = 'YES'
                """, String.class)).isEmpty();
    }

    @Test
    void noTwoIndexesCoverTheSameColumns() {
        assertThat(db.queryForList("""
                select string_agg(indexrelid::regclass::text, ' = ') from pg_index
                where indrelid in (select oid from pg_class where relnamespace = 'public'::regnamespace)
                and indexprs is null
                group by indrelid, indkey::text, coalesce(pg_get_expr(indpred, indrelid), '')
                having count(*) > 1
                """, String.class)).isEmpty();
    }

    @Test
    void apiTimestampsAreInUtc() throws Exception {
        long product = product(1);
        mvc.perform(get("/api/products/{id}", product)).andExpect(status().isOk())
                .andExpect(jsonPath("$.createdAt").value(endsWith("Z")));
        mvc.perform(get("/api/products/{id}", 0)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.timestamp").value(endsWith("Z")));
    }
}

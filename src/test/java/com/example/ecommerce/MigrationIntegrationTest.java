package com.example.ecommerce;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Upgrades a database that already holds data: every migration after V4 must keep what customers stored. */
class MigrationIntegrationTest extends IntegrationTest {

    private static final LocalDateTime PLACED = LocalDateTime.of(2026, 1, 15, 10, 0);

    @Autowired JdbcConnectionDetails connection;

    private String database;
    private DriverManagerDataSource legacySource;
    private JdbcTemplate legacy;

    /** A separate database at V4 with one customer, one paid order of two units, and one item. */
    @BeforeEach
    void createLegacyDatabase() {
        database = "legacy_" + UUID.randomUUID().toString().replace("-", "");
        db.execute("create database " + database);
        legacySource = new DriverManagerDataSource(
                connection.getJdbcUrl().replace("/checkout_test", "/" + database),
                connection.getUsername(), connection.getPassword());
        legacy = new JdbcTemplate(legacySource);
        migrateTo("4");
        legacy.update("""
                insert into users(id, email, password_hash, first_name, last_name, created_at, updated_at)
                values (1, 'Ana@Example.com', 'hash', 'Ana', 'Garcia', ?, ?)
                """, PLACED, PLACED);
        legacy.update("""
                insert into addresses(id, user_id, address_type, street_address, apartment, city, state_province,
                                      postal_code, country)
                values (1, 1, 'SHIPPING', '1 Main', '4B', 'Boston', 'MA', '02108', 'US'),
                       (2, 1, 'BILLING', '9 Side', null, 'Austin', 'TX', '73301', 'US')
                """);
        legacy.update("insert into categories(id, name, slug) values (1, 'Paper', 'paper')");
        legacy.update("insert into subcategories(id, category_id, name, slug) values (1, 1, 'Notebooks', 'notebooks')");
        legacy.update("""
                insert into products(id, subcategory_id, name, slug, sku, price, stock_quantity)
                values (1, 1, 'Notebook', 'notebook', 'NB-1', 10, 5)
                """);
        legacy.update("""
                insert into orders(id, user_id, order_number, order_status, subtotal, total_amount,
                                   shipping_address_id, billing_address_id, created_at, updated_at)
                values (1, 1, 'ORD-1', 'PROCESSING', 20, 20, 1, 2, ?, ?)
                """, PLACED, PLACED);
        legacy.update("insert into order_items(id, order_id, product_id, quantity, unit_price, subtotal) values (1, 1, 1, 2, 10, 20)");
        legacy.update("""
                insert into payments(id, order_id, payment_method_id, transaction_id, payment_status, amount, payment_date)
                values (1, 1, 1, 'MANUAL-1', 'COMPLETED', 20, ?)
                """, PLACED);
    }

    @AfterEach
    void dropLegacyDatabase() {
        db.execute("drop database " + database);
    }

    private void migrateTo(String version) {
        Flyway.configure().dataSource(legacySource).target(version).load().migrate();
    }

    private Instant instant(String sql) {
        return legacy.queryForObject(sql, Timestamp.class).toInstant();
    }

    @Test
    void timestampsKeepTheInstantTheyWereWrittenAt() {
        migrateTo("latest");

        Instant placed = PLACED.atZone(ZoneId.systemDefault()).toInstant();
        assertThat(instant("select created_at from orders")).isEqualTo(placed);
        assertThat(instant("select payment_date from payments")).isEqualTo(placed);
        assertThat(instant("select updated_at from orders")).isEqualTo(placed);
        assertThat(instant("select updated_at from users")).isEqualTo(placed);
    }

    @Test
    void emailsBecomeLowerCase() {
        migrateTo("latest");

        assertThat(legacy.queryForObject("select email from users where id = 1", String.class))
                .isEqualTo("ana@example.com");
    }

    @Test
    void existingAccountsAreMarkedVerifiedWithoutCountingAsUpdated() {
        migrateTo("latest");

        assertThat(instant("select email_verified_at from users where id = 1")).isNotNull();
        assertThat(instant("select updated_at from users where id = 1"))
                .isEqualTo(PLACED.atZone(ZoneId.systemDefault()).toInstant());
        // The trigger is enabled again
        legacy.update("update users set first_name = 'Anna' where id = 1");
        assertThat(instant("select updated_at from users where id = 1"))
                .isAfter(PLACED.atZone(ZoneId.systemDefault()).toInstant());
    }

    @Test
    void accountsThatDifferOnlyInCaseStopTheUpgradeWithoutChangingThem() {
        legacy.update("""
                insert into users(id, email, password_hash, first_name, last_name)
                values (7, 'ana@example.com', 'hash', 'Other', 'Ana')
                """);

        assertThatThrownBy(() -> migrateTo("latest"))
                .hasMessageContaining("Accounts 1, 7 have the same email in different letter case")
                .hasMessageNotContaining("ana@example.com");

        assertThat(legacy.queryForList("select email from users order by id", String.class))
                .containsExactly("Ana@Example.com", "ana@example.com");
    }

    @Test
    void existingOrdersCopyTheirAddressesAndProducts() {
        migrateTo("latest");

        assertThat(legacy.queryForList("""
                select concat_ws('|', shipping_street_address, shipping_apartment, shipping_city,
                                 shipping_state_province, shipping_postal_code, shipping_country)
                       || ' / ' ||
                       concat_ws('|', billing_street_address, coalesce(billing_apartment, 'none'), billing_city,
                                 billing_state_province, billing_postal_code, billing_country)
                from orders where id = 1
                """, String.class))
                .containsExactly("1 Main|4B|Boston|MA|02108|US / 9 Side|none|Austin|TX|73301|US");
        assertThat(legacy.queryForList("select product_name || '|' || product_sku from order_items", String.class))
                .containsExactly("Notebook|NB-1");
    }
}

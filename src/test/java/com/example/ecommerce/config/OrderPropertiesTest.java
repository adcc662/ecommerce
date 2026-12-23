package com.example.ecommerce.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class OrderPropertiesTest {

    @EnableConfigurationProperties(OrderProperties.class)
    static class Settings {
    }

    private final ApplicationContextRunner app = new ApplicationContextRunner()
            .withUserConfiguration(Settings.class)
            .withPropertyValues("app.orders.pending-ttl=30m", "app.orders.max-pending-per-user=3",
                    "app.orders.max-pending-units-per-user=100");

    @Test
    void theAppRefusesToStartWhenOfflineOrdersWouldExpireFirst() {
        app.withPropertyValues("app.orders.offline-pending-ttl=29m").run(context ->
                assertThat(context).getFailure().rootCause()
                        .hasMessage("app.orders.offline-pending-ttl cannot be shorter than app.orders.pending-ttl"));
    }

    @Test
    void bothLimitsMayBeTheSame() {
        app.withPropertyValues("app.orders.offline-pending-ttl=30m").run(context ->
                assertThat(context.getBean(OrderProperties.class).pendingTtl()).isEqualTo(Duration.ofMinutes(30)));
    }
}

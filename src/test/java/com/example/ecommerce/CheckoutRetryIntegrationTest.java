package com.example.ecommerce;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsStringIgnoringCase;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A client that got no answer can send the same checkout again with the same Idempotency-Key. */
class CheckoutRetryIntegrationTest extends IntegrationTest {

    private Customer customer;

    @BeforeEach
    void setUp() throws Exception {
        customer = register();
    }

    private long orders(Customer customer) {
        return scalar("select count(*) from orders where user_id = ?", customer.id());
    }

    private ResultActions checkoutWithKey(Customer customer, String key, String body) throws Exception {
        return send(customer, post("/api/orders").header("Idempotency-Key", key), body);
    }

    private long id(ResultActions response) throws Exception {
        return json.readTree(response.andReturn().getResponse().getContentAsString()).get("id").asLong();
    }

    @Test
    void aRetryReturnsTheOriginalOrderAndTakesNoMoreStock() throws Exception {
        long first = product(5);
        long second = product(5);
        String key = UUID.randomUUID().toString();
        long order = id(checkoutWithKey(customer, key, orderBody(customer, line(first, 2), line(second, 1)))
                .andExpect(status().isCreated()));

        // The same lines in another order are the same request
        checkoutWithKey(customer, key, orderBody(customer, line(second, 1), line(first, 2)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(order))
                .andExpect(jsonPath("$.items.length()").value(2));

        assertThat(orders(customer)).isOne();
        assertThat(stock(first)).isEqualTo(3);
        assertThat(stock(second)).isEqualTo(4);
    }

    @Test
    void aRetryWorksAtTheLimitOfUnpaidOrders() throws Exception {
        long product = product(10);
        String key = UUID.randomUUID().toString();
        String body = orderBody(customer, line(product, 1));
        long order = id(checkoutWithKey(customer, key, body).andExpect(status().isCreated()));
        placeOrder(customer, line(product, 1));
        placeOrder(customer, line(product, 1));

        checkoutWithKey(customer, key, body).andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(order));
        checkout(customer, line(product, 1)).andExpect(status().isConflict());

        assertThat(orders(customer)).isEqualTo(3);
    }

    @Test
    void twoSimultaneousRequestsWithOneKeyCreateOneOrder() throws Exception {
        long product = product(5);
        String key = UUID.randomUUID().toString();
        String body = orderBody(customer, line(product, 1));
        try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            var a = workers.submit(() -> id(checkoutWithKey(customer, key, body).andExpect(status().isCreated())));
            var b = workers.submit(() -> id(checkoutWithKey(customer, key, body).andExpect(status().isCreated())));

            assertThat(a.get(10, TimeUnit.SECONDS)).isEqualTo(b.get(10, TimeUnit.SECONDS));
        }
        assertThat(orders(customer)).isOne();
        assertThat(stock(product)).isEqualTo(4);
    }

    @Test
    void aKeyCannotBeReusedForADifferentOrder() throws Exception {
        long product = product(5);
        long otherAddress = scalar("""
                insert into addresses(user_id, address_type, street_address, city, state_province, postal_code, country)
                values (?, 'BOTH', '2 Main', 'Boston', 'MA', '02108', 'US') returning id
                """, customer.id());
        String key = UUID.randomUUID().toString();
        checkoutWithKey(customer, key, orderBody(customer, line(product, 1))).andExpect(status().isCreated());

        String otherQuantity = orderBody(customer, line(product, 2));
        String otherShipping = "{\"shippingAddressId\":%d,\"billingAddressId\":%d,\"items\":[%s]}"
                .formatted(otherAddress, customer.address(), line(product, 1));
        String otherBilling = "{\"shippingAddressId\":%d,\"billingAddressId\":%d,\"items\":[%s]}"
                .formatted(customer.address(), otherAddress, line(product, 1));
        for (String body : new String[]{otherQuantity, otherShipping, otherBilling}) {
            checkoutWithKey(customer, key, body).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.message").value("Idempotency-Key was already used for a different order"));
        }

        assertThat(orders(customer)).isOne();
        assertThat(stock(product)).isEqualTo(4);
    }

    @Test
    void anotherCustomerMayUseTheSameKey() throws Exception {
        Customer other = register();
        long product = product(5);
        String key = UUID.randomUUID().toString();

        checkoutWithKey(customer, key, orderBody(customer, line(product, 1))).andExpect(status().isCreated());
        checkoutWithKey(other, key, orderBody(other, line(product, 1))).andExpect(status().isCreated());

        assertThat(orders(customer)).isOne();
        assertThat(orders(other)).isOne();
    }

    @Test
    void aKeyHasOneToAHundredCharacters() throws Exception {
        long product = product(5);
        String body = orderBody(customer, line(product, 1));

        for (String key : new String[]{"", " ", "k".repeat(101)}) {
            checkoutWithKey(customer, key, body).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("Idempotency-Key must have 1 to 100 characters"));
        }
        checkoutWithKey(customer, "k".repeat(100), body).andExpect(status().isCreated());

        assertThat(orders(customer)).isOne();
    }

    @Test
    void browsersMaySendTheKey() throws Exception {
        mvc.perform(options("/api/orders").header("Origin", "http://localhost:3000")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "authorization, content-type, idempotency-key"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Headers", containsStringIgnoringCase("idempotency-key")));
    }
}

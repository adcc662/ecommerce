package com.example.ecommerce;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MyOrdersIntegrationTest extends IntegrationTest {

    private Customer customer;
    private long product;

    @BeforeEach
    void setUp() throws Exception {
        customer = register();
        product = product(10);
    }

    /** Copies one real order: placing a hundred would hit the limits on unpaid orders. */
    private void ordersOfTheLastDays(int count) throws Exception {
        long order = placeOrder(customer, line(product, 1));
        db.update("""
                insert into orders(user_id, order_number, order_status, subtotal, total_amount, shipping_address_id,
                    billing_address_id, created_at, shipping_street_address, shipping_city, shipping_state_province,
                    shipping_postal_code, shipping_country, billing_street_address, billing_city,
                    billing_state_province, billing_postal_code, billing_country)
                select user_id, order_number || '-' || n, 'DELIVERED', subtotal, total_amount, shipping_address_id,
                    billing_address_id, created_at - n * interval '1 day', shipping_street_address, shipping_city,
                    shipping_state_province, shipping_postal_code, shipping_country, billing_street_address,
                    billing_city, billing_state_province, billing_postal_code, billing_country
                from orders, generate_series(1, ?) as n where id = ?
                """, count - 1, order);
        db.update("""
                insert into order_items(order_id, product_id, product_name, quantity, unit_price, subtotal)
                select id, ?, 'Notebook', 1, 10, 10 from orders where user_id = ? and id <> ?
                """, product, customer.id(), order);
    }

    private String numberOfDaysAgo(int days) {
        return db.queryForObject("""
                select order_number from orders where user_id = ? order by created_at desc offset ? limit 1
                """, String.class, customer.id(), days);
    }

    @Test
    void withoutParametersTheNewestHundredAreListed() throws Exception {
        ordersOfTheLastDays(101);

        send(customer, get("/api/orders/my-orders")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(100))
                .andExpect(jsonPath("$[0].orderNumber").value(numberOfDaysAgo(0)))
                .andExpect(jsonPath("$[99].orderNumber").value(numberOfDaysAgo(99)))
                .andExpect(jsonPath("$[99].items.length()").value(1));
    }

    @Test
    void ordersCanBePagedNewestFirst() throws Exception {
        ordersOfTheLastDays(3);
        placeOrder(register(), line(product, 1));

        send(customer, get("/api/orders/my-orders").param("paginated", "true").param("page", "0").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.content[*].orderNumber",
                        contains(numberOfDaysAgo(0), numberOfDaysAgo(1))));
        send(customer, get("/api/orders/my-orders").param("paginated", "true").param("page", "1").param("size", "2"))
                .andExpect(jsonPath("$.content[*].orderNumber", contains(numberOfDaysAgo(2))))
                .andExpect(jsonPath("$.content[0].items[0].productName").value("Notebook"));
    }

    @Test
    void aPageHasTenOrdersByDefaultAndAtMostAHundred() throws Exception {
        send(customer, get("/api/orders/my-orders").param("paginated", "true")).andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.content").isEmpty());
        send(customer, get("/api/orders/my-orders").param("paginated", "true").param("size", "5000"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(100));
    }
}

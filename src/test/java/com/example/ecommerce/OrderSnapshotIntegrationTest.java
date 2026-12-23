package com.example.ecommerce;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A placed order keeps what was agreed at checkout, whatever is edited afterwards. */
class OrderSnapshotIntegrationTest extends IntegrationTest {

    private Customer ana;
    private long product;
    private String sku;
    private long order;

    /** Shipped to Boston, billed to Austin. */
    @BeforeEach
    void placeOrderWithTwoAddresses() throws Exception {
        ana = register();
        product = product(5);
        sku = db.queryForObject("select sku from products where id = ?", String.class, product);
        long billing = scalar("""
                insert into addresses(user_id, address_type, street_address, apartment, city, state_province,
                                      postal_code, country)
                values (?, 'BILLING', '9 Side', '4B', 'Austin', 'TX', '73301', 'US') returning id
                """, ana.id());
        String body = send(ana, post("/api/orders"), """
                {"shippingAddressId":%d,"billingAddressId":%d,"items":[%s]}
                """.formatted(ana.address(), billing, line(product, 2)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        order = json.readTree(body).get("id").asLong();
    }

    @Test
    void anOrderShowsBothAddressesAndTheProduct() throws Exception {
        send(ana, get("/api/orders/{id}", order)).andExpect(status().isOk())
                .andExpect(jsonPath("$.shippingAddress.streetAddress").value("1 Main"))
                .andExpect(jsonPath("$.shippingAddress.apartment").isEmpty())
                .andExpect(jsonPath("$.shippingAddress.city").value("Boston"))
                .andExpect(jsonPath("$.shippingAddress.stateProvince").value("MA"))
                .andExpect(jsonPath("$.shippingAddress.postalCode").value("02108"))
                .andExpect(jsonPath("$.shippingAddress.country").value("US"))
                .andExpect(jsonPath("$.billingAddress.streetAddress").value("9 Side"))
                .andExpect(jsonPath("$.billingAddress.apartment").value("4B"))
                .andExpect(jsonPath("$.billingAddress.city").value("Austin"))
                .andExpect(jsonPath("$.billingAddress.stateProvince").value("TX"))
                .andExpect(jsonPath("$.billingAddress.postalCode").value("73301"))
                .andExpect(jsonPath("$.items[0].productId").value(product))
                .andExpect(jsonPath("$.items[0].productName").value("Notebook"))
                .andExpect(jsonPath("$.items[0].productSku").value(sku));
    }

    @Test
    void editingAnAddressDoesNotChangePastOrders() throws Exception {
        send(ana, put("/api/addresses/{id}", ana.address()), """
                {"addressType":"BOTH","streetAddress":"5 New","city":"Denver","stateProvince":"CO",
                 "postalCode":"80201","country":"US"}
                """).andExpect(status().isOk());

        send(ana, get("/api/orders/{id}", order)).andExpect(status().isOk())
                .andExpect(jsonPath("$.shippingAddress.streetAddress").value("1 Main"))
                .andExpect(jsonPath("$.shippingAddress.city").value("Boston"));
    }

    @Test
    void renamingAProductDoesNotChangePastOrders() throws Exception {
        send(registerAdmin(), patch("/api/products/{id}", product), """
                {"name":"Renamed","sku":"NEW-%d"}
                """.formatted(product)).andExpect(status().isOk());

        send(ana, get("/api/orders/{id}", order)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].productName").value("Notebook"))
                .andExpect(jsonPath("$.items[0].productSku").value(sku));
        send(ana, get("/api/orders/my-orders")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].items[0].productName").value("Notebook"));
    }
}

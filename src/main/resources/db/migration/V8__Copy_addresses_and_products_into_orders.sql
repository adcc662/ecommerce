-- Orders only pointed at the customer's address and at the product, so editing an address or renaming a
-- product rewrote orders already placed. Each order now keeps its own copy, taken at checkout.
ALTER TABLE orders
    ADD COLUMN shipping_street_address VARCHAR(255),
    ADD COLUMN shipping_apartment VARCHAR(50),
    ADD COLUMN shipping_city VARCHAR(100),
    ADD COLUMN shipping_state_province VARCHAR(100),
    ADD COLUMN shipping_postal_code VARCHAR(20),
    ADD COLUMN shipping_country VARCHAR(100),
    ADD COLUMN billing_street_address VARCHAR(255),
    ADD COLUMN billing_apartment VARCHAR(50),
    ADD COLUMN billing_city VARCHAR(100),
    ADD COLUMN billing_state_province VARCHAR(100),
    ADD COLUMN billing_postal_code VARCHAR(20),
    ADD COLUMN billing_country VARCHAR(100);
ALTER TABLE order_items
    ADD COLUMN product_name VARCHAR(255),
    ADD COLUMN product_sku VARCHAR(100);

-- What existing orders looked like at checkout was never stored; today's data is the closest there is.
-- The trigger would mark every order as updated now.
ALTER TABLE orders DISABLE TRIGGER update_orders_updated_at;
UPDATE orders o
SET shipping_street_address = s.street_address,
    shipping_apartment = s.apartment,
    shipping_city = s.city,
    shipping_state_province = s.state_province,
    shipping_postal_code = s.postal_code,
    shipping_country = s.country,
    billing_street_address = b.street_address,
    billing_apartment = b.apartment,
    billing_city = b.city,
    billing_state_province = b.state_province,
    billing_postal_code = b.postal_code,
    billing_country = b.country
FROM addresses s, addresses b
WHERE s.id = o.shipping_address_id AND b.id = o.billing_address_id;
ALTER TABLE orders ENABLE TRIGGER update_orders_updated_at;

UPDATE order_items i
SET product_name = p.name, product_sku = p.sku
FROM products p
WHERE p.id = i.product_id;

-- apartment and sku stay optional, as they are for addresses and products
ALTER TABLE orders
    ALTER COLUMN shipping_street_address SET NOT NULL,
    ALTER COLUMN shipping_city SET NOT NULL,
    ALTER COLUMN shipping_state_province SET NOT NULL,
    ALTER COLUMN shipping_postal_code SET NOT NULL,
    ALTER COLUMN shipping_country SET NOT NULL,
    ALTER COLUMN billing_street_address SET NOT NULL,
    ALTER COLUMN billing_city SET NOT NULL,
    ALTER COLUMN billing_state_province SET NOT NULL,
    ALTER COLUMN billing_postal_code SET NOT NULL,
    ALTER COLUMN billing_country SET NOT NULL;
ALTER TABLE order_items ALTER COLUMN product_name SET NOT NULL;

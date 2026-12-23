-- A CHECK accepts NULL, so nothing stopped an order or payment without a status.
ALTER TABLE orders ALTER COLUMN order_status SET NOT NULL;
ALTER TABLE payments ALTER COLUMN payment_status SET NOT NULL;

-- Each of these columns is UNIQUE, which already creates the same index.
DROP INDEX idx_users_email;
DROP INDEX idx_categories_slug;
DROP INDEX idx_subcategories_slug;
DROP INDEX idx_products_slug;
DROP INDEX idx_products_sku;
DROP INDEX idx_orders_order_number;
DROP INDEX idx_payments_transaction_id;

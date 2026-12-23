-- A client that got no answer to a checkout can send it again with the same key. The index is the last guard
-- against a second order; the application already runs a customer's checkouts one at a time.
ALTER TABLE orders ADD COLUMN idempotency_key VARCHAR(100);
CREATE UNIQUE INDEX ux_orders_user_idempotency_key
    ON orders (user_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;

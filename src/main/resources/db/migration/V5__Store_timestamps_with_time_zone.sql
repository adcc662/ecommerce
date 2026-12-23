-- TIMESTAMP columns kept the server's local clock time, so their meaning changed with the server's zone and
-- a daylight-saving jump could make fresh unpaid orders look expired. TIMESTAMPTZ stores the exact instant.
--
-- Existing values are read in this session's time zone. The PostgreSQL driver sets it to the JVM's zone,
-- the one the application used to write them, so run this migration with the application's usual zone.
ALTER TABLE users
    ALTER COLUMN created_at TYPE TIMESTAMPTZ,
    ALTER COLUMN updated_at TYPE TIMESTAMPTZ;
ALTER TABLE addresses
    ALTER COLUMN created_at TYPE TIMESTAMPTZ;
ALTER TABLE categories
    ALTER COLUMN created_at TYPE TIMESTAMPTZ,
    ALTER COLUMN updated_at TYPE TIMESTAMPTZ;
ALTER TABLE subcategories
    ALTER COLUMN created_at TYPE TIMESTAMPTZ,
    ALTER COLUMN updated_at TYPE TIMESTAMPTZ;
ALTER TABLE products
    ALTER COLUMN created_at TYPE TIMESTAMPTZ,
    ALTER COLUMN updated_at TYPE TIMESTAMPTZ;
ALTER TABLE product_images
    ALTER COLUMN created_at TYPE TIMESTAMPTZ;
ALTER TABLE favorites
    ALTER COLUMN created_at TYPE TIMESTAMPTZ;
ALTER TABLE orders
    ALTER COLUMN created_at TYPE TIMESTAMPTZ,
    ALTER COLUMN updated_at TYPE TIMESTAMPTZ;
ALTER TABLE payments
    ALTER COLUMN payment_date TYPE TIMESTAMPTZ;
ALTER TABLE shopping_cart
    ALTER COLUMN created_at TYPE TIMESTAMPTZ,
    ALTER COLUMN updated_at TYPE TIMESTAMPTZ;
ALTER TABLE product_reviews
    ALTER COLUMN created_at TYPE TIMESTAMPTZ,
    ALTER COLUMN updated_at TYPE TIMESTAMPTZ;

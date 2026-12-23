-- A bank transfer or cash on delivery takes days, but unpaid orders were cancelled after 30 minutes.
-- The application gives orders waiting for an offline payment their own, longer limit.
ALTER TABLE payment_methods ADD COLUMN is_offline BOOLEAN NOT NULL DEFAULT FALSE;
UPDATE payment_methods SET is_offline = TRUE WHERE method_name IN ('bank_transfer', 'cash_on_delivery');

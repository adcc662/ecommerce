-- A refund is committed first and sent to the provider afterwards; until the provider confirms it, the payment waits
-- as REFUND_PENDING.
ALTER TABLE payments DROP CONSTRAINT payments_payment_status_check;
ALTER TABLE payments ADD CONSTRAINT payments_payment_status_check
    CHECK (payment_status IN ('PENDING', 'COMPLETED', 'FAILED', 'REFUND_PENDING', 'REFUNDED'));

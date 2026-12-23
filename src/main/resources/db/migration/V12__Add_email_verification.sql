-- Null means the customer has not proved they own the email address
ALTER TABLE users ADD COLUMN email_verified_at TIMESTAMPTZ;

-- Accounts created before verification existed keep working, so they are marked verified.
-- The trigger would mark every account as updated now.
ALTER TABLE users DISABLE TRIGGER update_users_updated_at;
UPDATE users SET email_verified_at = CURRENT_TIMESTAMP;
ALTER TABLE users ENABLE TRIGGER update_users_updated_at;

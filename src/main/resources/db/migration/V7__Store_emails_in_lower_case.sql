-- "Ana@x.com" and "ana@x.com" could be two accounts, and a login or password reset typed in another case
-- did not find the account. The application now stores and looks up emails in lower case.

-- Two accounts for one address need a person to decide which to keep, so stop before changing anything.
DO $$
DECLARE
    duplicates TEXT;
BEGIN
    SELECT string_agg(ids, '; ') INTO duplicates
    FROM (SELECT string_agg(id::TEXT, ', ' ORDER BY id) AS ids
          FROM users GROUP BY lower(trim(email)) HAVING count(*) > 1) AS repeated;
    IF duplicates IS NOT NULL THEN
        RAISE EXCEPTION 'Accounts % have the same email in different letter case. Change or remove the extra ones, then start the application again.', duplicates;
    END IF;
END $$;

-- The trigger would mark every changed account as updated now
ALTER TABLE users DISABLE TRIGGER update_users_updated_at;
UPDATE users SET email = lower(trim(email)) WHERE email <> lower(trim(email));
ALTER TABLE users ENABLE TRIGGER update_users_updated_at;

ALTER TABLE users ADD CONSTRAINT chk_users_email_lower_case CHECK (email = lower(email));

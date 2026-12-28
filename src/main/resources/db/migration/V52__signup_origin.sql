-- How an account came to be: the way it signed up, and what it signed up on.
--
-- Written once, when the account is made. Both are null where nobody knows.
ALTER TABLE users ADD COLUMN signup_method TEXT;
ALTER TABLE users ADD COLUMN signup_platform TEXT;

-- The method can be worked out for the accounts already here. A provider that made an
-- account was linked to it in the same moment; one linked later was added to an account
-- that already had a password. The platform was never recorded, so it stays null.
UPDATE users u
SET signup_method = (
    SELECT o.provider
    FROM oauth_identities o
    WHERE o.user_id = u.id
      AND o.created_at BETWEEN u.created_at - interval '10 seconds' AND u.created_at + interval '10 seconds'
    ORDER BY o.created_at
    LIMIT 1
);

UPDATE users
SET signup_method = 'email'
WHERE signup_method IS NULL
  AND password_hash IS NOT NULL;

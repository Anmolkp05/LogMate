-- V4: people log in with Google.

-- Links a login at Google to a LogMate user. It is separate from users, so one person
-- can later have a second way to log in without changing the users table.
CREATE TABLE user_identities (
    id          BIGSERIAL PRIMARY KEY,
    user_id     BIGINT       NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    provider    VARCHAR(20)  NOT NULL,          -- "google"
    subject     VARCHAR(255) NOT NULL,          -- Google's permanent id for the person. An email can change, this can't
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    -- The same Google account can never belong to two users, even if two first logins race.
    UNIQUE (provider, subject)
);

CREATE INDEX idx_user_identities_user ON user_identities (user_id);

-- There are no public pages, so nobody needs a public name.
ALTER TABLE users DROP COLUMN username;

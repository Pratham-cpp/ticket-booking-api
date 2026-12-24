CREATE TABLE refresh_tokens (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id    BIGINT NOT NULL REFERENCES users (id),
    -- Every token that descends from one login shares a family.
    family_id  UUID NOT NULL,
    -- Only a hash is stored, so a leaked database gives no usable tokens.
    token_hash TEXT NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    -- Set when the token is used, or when its whole family is cancelled.
    revoked_at TIMESTAMPTZ,
    CONSTRAINT uq_refresh_tokens_hash UNIQUE (token_hash)
);

CREATE INDEX ix_refresh_tokens_family_id ON refresh_tokens (family_id);

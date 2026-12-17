CREATE TABLE email_codes (
    id          UUID         PRIMARY KEY,
    email       VARCHAR(320) NOT NULL,
    purpose     VARCHAR(20)  NOT NULL,
    code_hash   VARCHAR(64)  NOT NULL,
    attempts    SMALLINT     NOT NULL DEFAULT 0,
    expires_at  TIMESTAMPTZ  NOT NULL,
    consumed_at TIMESTAMPTZ,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT email_codes_purpose CHECK (purpose IN ('login', 'reset_password', 'verify_email')),
    CONSTRAINT email_codes_attempts CHECK (attempts >= 0)
);

CREATE INDEX email_codes_lookup ON email_codes (email, purpose, created_at DESC);
CREATE INDEX email_codes_created ON email_codes (created_at);

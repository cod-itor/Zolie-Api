-- =====================================================================
-- Account, trust and admin: verified badge, temporary deactivation,
-- privacy extras, login activity, data downloads and the admin console.
-- =====================================================================

CREATE FUNCTION pg_temp.allow_values(tbl regclass, con text, col text, nullable boolean, extra text[]) RETURNS void AS $$
DECLARE
    allowed text;
BEGIN
    SELECT string_agg(quote_literal(v), ', ' ORDER BY v) INTO allowed
    FROM (SELECT (regexp_matches(pg_get_constraintdef(c.oid), '''([a-z_]+)''', 'g'))[1] AS v
          FROM pg_constraint c
          WHERE c.conrelid = tbl AND c.conname = con
          UNION
          SELECT unnest(extra)) s;
    EXECUTE format('ALTER TABLE %s DROP CONSTRAINT %I', tbl, con);
    EXECUTE format('ALTER TABLE %s ADD CONSTRAINT %I CHECK (%s%I IN (%s))', tbl, con,
                   CASE WHEN nullable THEN format('%I IS NULL OR ', col) ELSE '' END, col, allowed);
END;
$$ LANGUAGE plpgsql;

-- ---------------------------------------------------------------------
-- Users: verified badge, deactivation, privacy extras
-- ---------------------------------------------------------------------
ALTER TABLE users
    ADD COLUMN verified               BOOLEAN     NOT NULL DEFAULT FALSE,
    ADD COLUMN verified_at            TIMESTAMPTZ,
    ADD COLUMN deactivated_at         TIMESTAMPTZ,
    ADD COLUMN who_can_see_followers  VARCHAR(10) NOT NULL DEFAULT 'everyone',
    ADD COLUMN who_can_tag_me         VARCHAR(10) NOT NULL DEFAULT 'everyone',
    ADD CONSTRAINT users_who_can_see_followers CHECK (who_can_see_followers IN ('everyone','followers','nobody')),
    ADD CONSTRAINT users_who_can_tag_me        CHECK (who_can_tag_me        IN ('everyone','followers','nobody'));
SELECT pg_temp.allow_values('users', 'users_status', 'status', false, ARRAY['deactivated']);

CREATE INDEX users_created_idx     ON users (created_at DESC, id DESC);
CREATE INDEX users_last_active_idx ON users (last_active_at);
CREATE INDEX users_email_trgm_idx  ON users USING GIN (email gin_trgm_ops);
CREATE INDEX posts_created_idx     ON posts (created_at);

COMMENT ON COLUMN users.deactivated_at IS 'Set with status = deactivated: the owner hid the account. Logging in again and calling /me, /me/sync or /me/reactivate brings it back.';
COMMENT ON COLUMN users.who_can_tag_me IS 'Who can tag this account in posts and Reels (taggedUserIds). @mentions in text follow who_can_mention.';

-- ---------------------------------------------------------------------
-- Moderation log and notifications
-- ---------------------------------------------------------------------
SELECT pg_temp.allow_values('moderation_actions', 'moderation_action', 'action', false,
                            ARRAY['verify_user','unverify_user','force_logout']);
CREATE INDEX moderation_actions_created_idx ON moderation_actions (created_at DESC, id DESC);

SELECT pg_temp.allow_values('notifications', 'notifications_type', 'type', false,
                            ARRAY['login_alert','data_export_ready','account_verified','account_restored']);
SELECT pg_temp.allow_values('notifications', 'notifications_target', 'target_type', true,
                            ARRAY['login','data_export']);

-- ---------------------------------------------------------------------
-- Login activity
-- ---------------------------------------------------------------------
CREATE TABLE login_events (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id             UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    method              VARCHAR(12)  NOT NULL,
    device_key          VARCHAR(64)  NOT NULL,
    device_name         VARCHAR(100) NOT NULL,
    platform            VARCHAR(10)  NOT NULL,
    network             VARCHAR(60)  NOT NULL,
    new_device          BOOLEAN      NOT NULL DEFAULT FALSE,
    alerted             BOOLEAN      NOT NULL DEFAULT FALSE,
    not_me_token_hash   VARCHAR(64),
    disowned_at         TIMESTAMPTZ,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT login_events_method   CHECK (method IN ('password','email_code','device')),
    CONSTRAINT login_events_platform CHECK (platform IN ('android','ios','web','unknown'))
);
CREATE INDEX login_events_user_idx   ON login_events (user_id, created_at DESC, id DESC);
CREATE INDEX login_events_device_idx ON login_events (user_id, device_key);
CREATE UNIQUE INDEX login_events_not_me_uq ON login_events (not_me_token_hash) WHERE not_me_token_hash IS NOT NULL;
CREATE INDEX login_events_created_idx ON login_events (created_at);
COMMENT ON TABLE login_events IS 'Sign-ins shown on the Login activity screen. Only a masked network is kept, never the full IP address.';
COMMENT ON COLUMN login_events.not_me_token_hash IS 'SHA-256 of the "That wasn''t me" link token sent in the new-login email.';

-- ---------------------------------------------------------------------
-- Download my data
-- ---------------------------------------------------------------------
CREATE TABLE data_exports (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id       UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    status        VARCHAR(10)  NOT NULL DEFAULT 'queued',
    object_key    VARCHAR(512),
    size_bytes    BIGINT,
    attempts      SMALLINT     NOT NULL DEFAULT 0,
    error         VARCHAR(500),
    requested_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    started_at    TIMESTAMPTZ,
    completed_at  TIMESTAMPTZ,
    expires_at    TIMESTAMPTZ,
    CONSTRAINT data_exports_status CHECK (status IN ('queued','running','ready','failed','expired'))
);
CREATE INDEX data_exports_user_idx    ON data_exports (user_id, requested_at DESC);
CREATE INDEX data_exports_pending_idx ON data_exports (requested_at) WHERE status IN ('queued','running');
CREATE INDEX data_exports_expiry_idx  ON data_exports (expires_at) WHERE status = 'ready';
COMMENT ON TABLE data_exports IS 'ZIP downloads of a user''s data. The file is deleted from storage when the link expires (48 h).';

CREATE FUNCTION data_exports_queue_delete() RETURNS trigger AS $$
BEGIN
    IF OLD.object_key IS NOT NULL THEN
        INSERT INTO media_deletion_queue (object_key) VALUES (OLD.object_key);
    END IF;
    RETURN OLD;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER data_exports_queue_delete
    AFTER DELETE ON data_exports
    FOR EACH ROW EXECUTE FUNCTION data_exports_queue_delete();

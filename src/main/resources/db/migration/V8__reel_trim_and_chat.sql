ALTER TABLE reels
    ADD COLUMN trim_start_ms  INTEGER,
    ADD COLUMN trim_end_ms    INTEGER,
    ADD COLUMN cover_time_ms  INTEGER,
    ADD CONSTRAINT reels_trim CHECK (
        (trim_start_ms IS NULL OR trim_start_ms >= 0) AND
        (trim_start_ms IS NULL OR trim_end_ms IS NULL OR trim_end_ms > trim_start_ms) AND
        (cover_time_ms IS NULL OR cover_time_ms >= 0));

ALTER TABLE messages
    ADD COLUMN reply_to_message_id  UUID REFERENCES messages(id) ON DELETE SET NULL,
    ADD COLUMN edited_at            TIMESTAMPTZ,
    ADD COLUMN unsent_at            TIMESTAMPTZ,
    ADD COLUMN forwarded            BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN link_url             VARCHAR(2048),
    ADD COLUMN link_title           VARCHAR(300),
    ADD COLUMN link_description     VARCHAR(500),
    ADD COLUMN link_image_url       VARCHAR(2048);
DO $$
DECLARE
    definition TEXT;
BEGIN
    SELECT pg_get_constraintdef(oid) INTO definition FROM pg_constraint
    WHERE conname = 'messages_content' AND conrelid = 'messages'::regclass;
    IF definition IS NOT NULL AND position('unsent_at' IN definition) = 0 THEN
        EXECUTE 'ALTER TABLE messages DROP CONSTRAINT messages_content';
        EXECUTE 'ALTER TABLE messages ADD CONSTRAINT messages_content '
            || regexp_replace(definition, '^CHECK \((.*)\)$', 'CHECK ((\1) OR unsent_at IS NOT NULL)');
    END IF;
END $$;
CREATE INDEX messages_reply_idx ON messages (reply_to_message_id) WHERE reply_to_message_id IS NOT NULL;
CREATE INDEX messages_text_trgm_idx ON messages USING gin (text gin_trgm_ops);

CREATE TABLE message_hides (
    message_id  UUID NOT NULL REFERENCES messages(id) ON DELETE CASCADE,
    user_id     UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, message_id)
);
CREATE INDEX message_hides_message_idx ON message_hides (message_id);

ALTER TABLE conversation_participants
    ADD COLUMN pinned_at             TIMESTAMPTZ,
    ADD COLUMN last_read_message_id  UUID REFERENCES messages(id) ON DELETE SET NULL,
    ADD COLUMN delivered_at          TIMESTAMPTZ;
CREATE INDEX conversation_participants_pinned_idx ON conversation_participants (user_id) WHERE pinned_at IS NOT NULL;

DO $$
DECLARE
    definition TEXT;
BEGIN
    SELECT pg_get_constraintdef(oid) INTO definition FROM pg_constraint
    WHERE conname = 'media_reel_len' AND conrelid = 'media_assets'::regclass;
    IF definition IS NOT NULL AND definition ~ '\m90000\M' THEN
        EXECUTE 'ALTER TABLE media_assets DROP CONSTRAINT media_reel_len';
        EXECUTE 'ALTER TABLE media_assets ADD CONSTRAINT media_reel_len '
            || regexp_replace(definition, '\m90000\M', '600000');
    END IF;
END $$;

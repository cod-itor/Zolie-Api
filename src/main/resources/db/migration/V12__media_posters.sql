ALTER TABLE media_assets
    ADD COLUMN poster_key      VARCHAR(512),
    ADD COLUMN poster_attempts SMALLINT NOT NULL DEFAULT 0;

CREATE INDEX media_assets_needs_poster ON media_assets (created_at DESC)
    WHERE kind = 'video' AND purpose IN ('post', 'story') AND status = 'ready' AND poster_key IS NULL;

CREATE OR REPLACE FUNCTION media_assets_queue_delete() RETURNS trigger AS $$
BEGIN
    INSERT INTO media_deletion_queue (object_key) VALUES (OLD.object_key);
    IF OLD.poster_key IS NOT NULL THEN
        INSERT INTO media_deletion_queue (object_key) VALUES (OLD.poster_key);
    END IF;
    RETURN OLD;
END;
$$ LANGUAGE plpgsql;

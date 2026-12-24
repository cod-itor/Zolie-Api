ALTER TABLE media_assets
    ADD COLUMN optimized_at      TIMESTAMPTZ,
    ADD COLUMN optimize_attempts SMALLINT NOT NULL DEFAULT 0;

CREATE INDEX media_assets_needs_optimizing ON media_assets (created_at DESC)
    WHERE kind = 'video' AND purpose IN ('post', 'story') AND status = 'ready' AND optimized_at IS NULL;

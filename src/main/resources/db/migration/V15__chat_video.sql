ALTER TABLE messages DROP CONSTRAINT messages_type;
ALTER TABLE messages ADD CONSTRAINT messages_type
    CHECK (type IN ('text','image','voice','video','intro','story_reply','post_share','reel_share','system'));

CREATE INDEX media_assets_chat_needs_optimizing ON media_assets (created_at DESC)
    WHERE kind = 'video' AND purpose = 'chat' AND status = 'ready' AND optimized_at IS NULL;

-- =====================================================================
-- Zolie — V9: social extras
-- story reactions, story archive and highlights, more story stickers,
-- Reels shared to stories, comment edit / pin / review, hidden words,
-- mute, restrict, media alt text
-- =====================================================================

-- Widens a CHECK constraint by OR-ing a new condition onto whatever it allows now,
-- so values added by other migrations are kept whatever order they run in.
CREATE OR REPLACE FUNCTION pg_temp.widen_check(target regclass, constraint_name text, extra text) RETURNS void AS $$
DECLARE
    current_check text;
BEGIN
    SELECT substring(pg_get_constraintdef(c.oid) FROM 7) INTO current_check
    FROM pg_constraint c WHERE c.conrelid = target AND c.conname = constraint_name;
    IF current_check IS NULL THEN
        RAISE EXCEPTION 'constraint % not found on %', constraint_name, target;
    END IF;
    EXECUTE format('ALTER TABLE %s DROP CONSTRAINT %I', target, constraint_name);
    EXECUTE format('ALTER TABLE %s ADD CONSTRAINT %I CHECK ((%s) OR (%s))', target, constraint_name, current_check, extra);
END;
$$ LANGUAGE plpgsql;

-- ---------------------------------------------------------------------
-- Stories: reactions, Reels shared as a story, archive paging
-- ---------------------------------------------------------------------
CREATE TABLE story_reactions (
    story_id    UUID NOT NULL REFERENCES stories(id) ON DELETE CASCADE,
    user_id     UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    reaction    VARCHAR(16) NOT NULL,
    message_id  UUID REFERENCES messages(id) ON DELETE SET NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (story_id, user_id)
);
CREATE INDEX story_reactions_user_idx ON story_reactions (user_id);
COMMENT ON TABLE story_reactions IS 'One quick reaction per viewer per story. Also delivered to the author as a story_reply message.';

ALTER TABLE messages ADD COLUMN story_reaction VARCHAR(16);
COMMENT ON COLUMN messages.story_reaction IS 'Set when a story_reply message is a quick reaction to the story.';

ALTER TABLE stories ADD COLUMN shared_reel_id UUID REFERENCES reels(id) ON DELETE CASCADE;
SELECT pg_temp.widen_check('stories', 'stories_content', 'shared_reel_id IS NOT NULL');
CREATE INDEX stories_shared_reel_idx ON stories (shared_reel_id) WHERE shared_reel_id IS NOT NULL;
CREATE INDEX stories_shared_post_idx ON stories (shared_post_id) WHERE shared_post_id IS NOT NULL;
CREATE INDEX stories_archive_idx     ON stories (author_id, created_at DESC, id DESC);
COMMENT ON COLUMN stories.expires_at IS 'After this time the story leaves the rings and stays in the author''s archive until they delete it.';

-- ---------------------------------------------------------------------
-- Highlights: stories kept on the profile
-- ---------------------------------------------------------------------
CREATE TABLE highlights (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    owner_id        UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    title           VARCHAR(40) NOT NULL,
    cover_media_id  UUID UNIQUE REFERENCES media_assets(id) ON DELETE SET NULL,
    cover_story_id  UUID REFERENCES stories(id) ON DELETE SET NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX highlights_owner_idx       ON highlights (owner_id, updated_at DESC, id DESC);
CREATE INDEX highlights_cover_story_idx ON highlights (cover_story_id) WHERE cover_story_id IS NOT NULL;

CREATE TABLE highlight_stories (
    highlight_id  UUID NOT NULL REFERENCES highlights(id) ON DELETE CASCADE,
    story_id      UUID NOT NULL REFERENCES stories(id) ON DELETE CASCADE,
    added_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (highlight_id, story_id)
);
CREATE INDEX highlight_stories_story_idx ON highlight_stories (story_id);
COMMENT ON TABLE highlight_stories IS 'Each story keeps its own audience: close_friends stories in a highlight are only shown to Close Friends.';

-- ---------------------------------------------------------------------
-- Story stickers: poll, quiz, link, mention
-- ---------------------------------------------------------------------
ALTER TABLE story_stickers
    DROP CONSTRAINT IF EXISTS story_stickers_story_id_type_key,
    ADD COLUMN correct_option     SMALLINT,
    ADD COLUMN link_url           VARCHAR(500),
    ADD COLUMN mentioned_user_id  UUID REFERENCES users(id) ON DELETE CASCADE;
SELECT pg_temp.widen_check('story_stickers', 'stickers_type', $c$type IN ('poll','quiz','link','mention')$c$);
SELECT pg_temp.widen_check('story_stickers', 'stickers_fields', $c$
    (type = 'poll') OR
    (type = 'quiz'    AND prompt IS NOT NULL AND correct_option IS NOT NULL) OR
    (type = 'link'    AND link_url IS NOT NULL) OR
    (type = 'mention' AND mentioned_user_id IS NOT NULL)$c$);
CREATE UNIQUE INDEX IF NOT EXISTS story_stickers_one_per_type_uq ON story_stickers (story_id, type) WHERE type <> 'mention';
CREATE INDEX IF NOT EXISTS story_stickers_mentioned_idx ON story_stickers (mentioned_user_id) WHERE mentioned_user_id IS NOT NULL;

CREATE TABLE story_sticker_options (
    sticker_id  UUID NOT NULL REFERENCES story_stickers(id) ON DELETE CASCADE,
    position    SMALLINT    NOT NULL,
    text        VARCHAR(40) NOT NULL,
    vote_count  INTEGER     NOT NULL DEFAULT 0,
    PRIMARY KEY (sticker_id, position),
    CONSTRAINT sticker_options_position CHECK (position BETWEEN 0 AND 3)
);
COMMENT ON TABLE story_sticker_options IS 'Choices of a poll or quiz sticker (2 to 4).';

ALTER TABLE story_sticker_responses ADD COLUMN option_index SMALLINT;
SELECT pg_temp.widen_check('story_sticker_responses', 'sticker_responses_value', 'option_index IS NOT NULL');

-- ---------------------------------------------------------------------
-- Comments: edits, review (hidden words, restricted accounts), pins
-- ---------------------------------------------------------------------
ALTER TABLE comments
    ADD COLUMN edited_at      TIMESTAMPTZ,
    ADD COLUMN hidden_reason  VARCHAR(15),
    ADD CONSTRAINT comments_hidden_reason CHECK (hidden_reason IS NULL OR hidden_reason IN ('hidden_words','restricted'));
CREATE INDEX comments_post_review_idx ON comments (post_id, created_at DESC)
    WHERE hidden_reason IS NOT NULL AND deleted_at IS NULL AND post_id IS NOT NULL;
CREATE INDEX comments_reel_review_idx ON comments (reel_id, created_at DESC)
    WHERE hidden_reason IS NOT NULL AND deleted_at IS NULL AND reel_id IS NOT NULL;
COMMENT ON COLUMN comments.hidden_reason IS 'hidden_words: only the commenter sees it. restricted: only the commenter and the content owner see it until the owner approves.';

ALTER TABLE posts ADD COLUMN pinned_comment_id UUID REFERENCES comments(id) ON DELETE SET NULL;
ALTER TABLE reels ADD COLUMN pinned_comment_id UUID REFERENCES comments(id) ON DELETE SET NULL;

-- ---------------------------------------------------------------------
-- Hidden words
-- ---------------------------------------------------------------------
CREATE TABLE hidden_words (
    user_id     UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    word        VARCHAR(50) NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, word)
);
ALTER TABLE users ADD COLUMN hide_offensive_words BOOLEAN NOT NULL DEFAULT TRUE;
COMMENT ON TABLE hidden_words IS 'Words, phrases or emojis a user hides from comments on their content and from message requests.';

ALTER TABLE conversation_participants ADD COLUMN hidden_request BOOLEAN NOT NULL DEFAULT FALSE;
COMMENT ON COLUMN conversation_participants.hidden_request IS 'A message request that contains this user''s hidden words. Shown in the hidden_requests folder.';

-- ---------------------------------------------------------------------
-- Mute and restrict
-- ---------------------------------------------------------------------
CREATE TABLE mutes (
    muter_id      UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    muted_id      UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    mute_posts    BOOLEAN NOT NULL DEFAULT FALSE,
    mute_stories  BOOLEAN NOT NULL DEFAULT FALSE,
    mute_notes    BOOLEAN NOT NULL DEFAULT FALSE,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (muter_id, muted_id),
    CONSTRAINT mutes_not_self  CHECK (muter_id <> muted_id),
    CONSTRAINT mutes_something CHECK (mute_posts OR mute_stories OR mute_notes)
);
CREATE INDEX mutes_muted_idx ON mutes (muted_id);
COMMENT ON TABLE mutes IS 'Private to the muter. Hides the muted account from the muter''s feed, story rings and notes, never from their profile.';

CREATE TABLE restrictions (
    restricter_id  UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    restricted_id  UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (restricter_id, restricted_id),
    CONSTRAINT restrictions_not_self CHECK (restricter_id <> restricted_id)
);
CREATE INDEX restrictions_restricted_idx ON restrictions (restricted_id);
COMMENT ON TABLE restrictions IS 'Private to the restricter. New comments need approval, chats go to requests, online and read status are hidden.';

-- ---------------------------------------------------------------------
-- Media: alt text
-- ---------------------------------------------------------------------
ALTER TABLE media_assets ADD COLUMN alt_text VARCHAR(300);

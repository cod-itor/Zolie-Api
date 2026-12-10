-- =====================================================================
-- Zolie — V5: group chats
-- A group conversation has a title and any number of participants.
-- One-to-one chats (regular, dating) keep user_a_id / user_b_id.
-- =====================================================================
ALTER TABLE conversations DROP CONSTRAINT conversations_type;
ALTER TABLE conversations
    ALTER COLUMN user_a_id DROP NOT NULL,
    ALTER COLUMN user_b_id DROP NOT NULL,
    ADD COLUMN title            VARCHAR(80),
    ADD COLUMN avatar_media_id  UUID REFERENCES media_assets(id) ON DELETE SET NULL,
    ADD COLUMN created_by       UUID REFERENCES users(id) ON DELETE SET NULL,
    ADD CONSTRAINT conversations_type  CHECK (type IN ('regular','dating','group')),
    ADD CONSTRAINT conversations_shape CHECK (
        (type = 'group' AND user_a_id IS NULL AND user_b_id IS NULL AND title IS NOT NULL) OR
        (type <> 'group' AND user_a_id IS NOT NULL AND user_b_id IS NOT NULL AND title IS NULL));

ALTER TABLE conversation_participants
    ADD COLUMN role       VARCHAR(10) NOT NULL DEFAULT 'member',
    ADD COLUMN joined_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    ADD CONSTRAINT participants_role CHECK (role IN ('owner','admin','member'));
CREATE INDEX conversation_participants_joined_idx ON conversation_participants (conversation_id, joined_at);

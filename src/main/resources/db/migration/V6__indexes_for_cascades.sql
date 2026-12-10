-- =====================================================================
-- Zolie — V6: indexes on foreign keys used by cascading deletes and hot queries
-- =====================================================================
CREATE INDEX comments_author_idx            ON comments (author_id);
CREATE INDEX comments_parent_idx            ON comments (parent_id) WHERE parent_id IS NOT NULL;
CREATE INDEX comment_likes_user_idx         ON comment_likes (user_id);
CREATE INDEX messages_media_fk_idx          ON messages (media_id) WHERE media_id IS NOT NULL;
CREATE INDEX messages_story_idx             ON messages (reply_to_story_id) WHERE reply_to_story_id IS NOT NULL;
CREATE INDEX messages_shared_post_idx       ON messages (shared_post_id) WHERE shared_post_id IS NOT NULL;
CREATE INDEX messages_shared_reel_idx       ON messages (shared_reel_id) WHERE shared_reel_id IS NOT NULL;
CREATE INDEX messages_sender_idx            ON messages (sender_id);
CREATE INDEX notifications_actor_idx        ON notifications (actor_id) WHERE actor_id IS NOT NULL;
CREATE INDEX notifications_created_idx      ON notifications (created_at);
CREATE INDEX mentions_author_idx            ON mentions (author_id);
CREATE INDEX mentions_post_idx              ON mentions (post_id) WHERE post_id IS NOT NULL;
CREATE INDEX mentions_reel_idx              ON mentions (reel_id) WHERE reel_id IS NOT NULL;
CREATE INDEX mentions_comment_idx           ON mentions (comment_id) WHERE comment_id IS NOT NULL;
CREATE INDEX story_views_viewer_idx         ON story_views (viewer_id);
CREATE INDEX poll_votes_user_idx            ON poll_votes (user_id);
CREATE INDEX poll_votes_option_idx          ON poll_votes (option_id);
CREATE INDEX saved_posts_post_idx           ON saved_posts (post_id);
CREATE INDEX saved_reels_reel_idx           ON saved_reels (reel_id);
CREATE INDEX collection_items_post_idx      ON collection_items (post_id) WHERE post_id IS NOT NULL;
CREATE INDEX collection_items_reel_idx      ON collection_items (reel_id) WHERE reel_id IS NOT NULL;
CREATE INDEX conversations_user_a_idx       ON conversations (user_a_id) WHERE user_a_id IS NOT NULL;
CREATE INDEX conversations_user_b_idx       ON conversations (user_b_id) WHERE user_b_id IS NOT NULL;
CREATE INDEX sticker_responses_responder_idx ON story_sticker_responses (responder_id);
CREATE INDEX reports_reporter_idx           ON reports (reporter_id);
CREATE INDEX post_views_viewer_idx          ON post_views (viewer_id);
CREATE INDEX profile_visits_visitor_idx     ON profile_visits (visitor_id);
CREATE INDEX hidden_posts_post_idx          ON hidden_posts (post_id);
CREATE INDEX dating_passes_to_idx           ON dating_passes (to_user_id);
CREATE INDEX event_rsvps_event_status_idx   ON event_rsvps (event_id, status);
CREATE INDEX posts_sound_idx                ON posts (sound_id) WHERE sound_id IS NOT NULL;
CREATE INDEX posts_place_idx                ON posts (place_id) WHERE place_id IS NOT NULL;
CREATE INDEX reels_place_idx                ON reels (place_id) WHERE place_id IS NOT NULL;

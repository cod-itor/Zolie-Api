-- =====================================================================
-- Zolie — V11: discovery and onboarding
-- ranked home and Clips feeds, Explore, suggested people, followed
-- hashtags, saved places, Clip watch time
-- =====================================================================

-- ---------------------------------------------------------------------
-- Hashtags that belong to an interest, so posts can be matched to the
-- interests a user picked at onboarding.
-- ---------------------------------------------------------------------
CREATE TABLE interest_hashtags (
    interest_id  SMALLINT     NOT NULL REFERENCES interests(id) ON DELETE CASCADE,
    tag          VARCHAR(100) NOT NULL,
    PRIMARY KEY (interest_id, tag)
);
CREATE INDEX interest_hashtags_tag_idx ON interest_hashtags (tag);

INSERT INTO interest_hashtags (interest_id, tag)
SELECT i.id, t.tag
FROM interests i
JOIN (VALUES
    ('Music', 'music'), ('Music', 'khmermusic'), ('Music', 'song'), ('Music', 'concert'), ('Music', 'livemusic'),
    ('Music', 'kpop'), ('Music', 'guitar'),
    ('Travel', 'travel'), ('Travel', 'cambodia'), ('Travel', 'visitcambodia'), ('Travel', 'trip'), ('Travel', 'beach'),
    ('Travel', 'angkorwat'), ('Travel', 'kohrong'), ('Travel', 'wanderlust'),
    ('Food', 'food'), ('Food', 'streetfood'), ('Food', 'khmerfood'), ('Food', 'foodie'), ('Food', 'delicious'),
    ('Food', 'yummy'), ('Food', 'dessert'),
    ('Coffee', 'coffee'), ('Coffee', 'cafe'), ('Coffee', 'icedcoffee'), ('Coffee', 'coffeeshop'), ('Coffee', 'latte'),
    ('Movies', 'movies'), ('Movies', 'movie'), ('Movies', 'cinema'), ('Movies', 'film'), ('Movies', 'netflix'),
    ('Photography', 'photography'), ('Photography', 'photo'), ('Photography', 'photooftheday'),
    ('Photography', 'sunset'), ('Photography', 'portrait'),
    ('Sports', 'sports'), ('Sports', 'sport'), ('Sports', 'running'), ('Sports', 'volleyball'), ('Sports', 'badminton'),
    ('Sports', 'kunkhmer'),
    ('Football', 'football'), ('Football', 'soccer'), ('Football', 'futsal'),
    ('Fitness', 'fitness'), ('Fitness', 'gym'), ('Fitness', 'workout'), ('Fitness', 'yoga'), ('Fitness', 'health'),
    ('Reading', 'reading'), ('Reading', 'books'), ('Reading', 'book'), ('Reading', 'bookstagram'),
    ('Gaming', 'gaming'), ('Gaming', 'games'), ('Gaming', 'mobilelegends'), ('Gaming', 'pubg'), ('Gaming', 'esports'),
    ('Art', 'art'), ('Art', 'drawing'), ('Art', 'painting'), ('Art', 'design'), ('Art', 'illustration'),
    ('Dancing', 'dance'), ('Dancing', 'dancing'), ('Dancing', 'apsara'), ('Dancing', 'dancechallenge'),
    ('Cooking', 'cooking'), ('Cooking', 'recipe'), ('Cooking', 'homemade'), ('Cooking', 'baking'),
    ('Technology', 'tech'), ('Technology', 'technology'), ('Technology', 'coding'), ('Technology', 'programming'),
    ('Technology', 'ai'), ('Technology', 'startup'),
    ('Fashion', 'fashion'), ('Fashion', 'style'), ('Fashion', 'ootd'), ('Fashion', 'outfit'), ('Fashion', 'beauty'),
    ('Nature', 'nature'), ('Nature', 'mountains'), ('Nature', 'river'), ('Nature', 'forest'), ('Nature', 'mondulkiri'),
    ('Pets', 'pets'), ('Pets', 'dog'), ('Pets', 'cat'), ('Pets', 'puppy'), ('Pets', 'catsofinstagram'),
    ('Volunteering', 'volunteer'), ('Volunteering', 'volunteering'), ('Volunteering', 'charity'),
    ('Volunteering', 'community'),
    ('Business', 'business'), ('Business', 'smallbusiness'), ('Business', 'entrepreneur'), ('Business', 'marketing'),
    ('Business', 'onlineshop')
) AS t(name, tag) ON t.name = i.name_en;

INSERT INTO interest_hashtags (interest_id, tag)
SELECT id, lower(replace(name_km, ' ', '')) FROM interests
ON CONFLICT DO NOTHING;

-- ---------------------------------------------------------------------
-- Followed hashtags (PUT /hashtags/{tag}/follow)
-- ---------------------------------------------------------------------
CREATE TABLE hashtag_follows (
    user_id     UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    hashtag_id  UUID NOT NULL REFERENCES hashtags(id) ON DELETE CASCADE,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, hashtag_id)
);
CREATE INDEX hashtag_follows_hashtag_idx ON hashtag_follows (hashtag_id);

-- ---------------------------------------------------------------------
-- Saved places (PUT /places/{id}/save). Separate from the 6 "Places I love"
-- shown on a profile.
-- ---------------------------------------------------------------------
CREATE TABLE saved_places (
    user_id     UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    place_id    UUID NOT NULL REFERENCES places(id) ON DELETE CASCADE,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, place_id)
);
CREATE INDEX saved_places_place_idx ON saved_places (place_id);
CREATE INDEX saved_places_user_idx  ON saved_places (user_id, created_at DESC);

-- ---------------------------------------------------------------------
-- Clip watch time: one row per viewer and Clip, longest watch kept.
-- ---------------------------------------------------------------------
CREATE TABLE reel_views (
    reel_id          UUID    NOT NULL REFERENCES reels(id) ON DELETE CASCADE,
    viewer_id        UUID    NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    watched_ms       INTEGER NOT NULL,
    completed        BOOLEAN NOT NULL DEFAULT FALSE,
    first_viewed_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_viewed_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (reel_id, viewer_id),
    CONSTRAINT reel_views_watched CHECK (watched_ms >= 0)
);
CREATE INDEX reel_views_viewer_idx ON reel_views (viewer_id, first_viewed_at DESC);
CREATE INDEX reel_views_last_idx   ON reel_views (last_viewed_at);

-- ---------------------------------------------------------------------
-- Precomputed ranking scores, refreshed by a scheduled job every few
-- minutes for content from the last 30 days plus the most engaging
-- older public content.
--   engagement = likes + 3*comments + 4*saves + 5*shares + 0.2*views (Clips: 0.05*views)
--   velocity   = the same over the last 48 hours (no shares, they have no time)
--   score      = ln(1+engagement) * exp(-age/72h) + ln(1+velocity)
--                (Clips: multiplied by watch quality = 0.5 + watch_ratio + completion_rate)
-- ---------------------------------------------------------------------
CREATE TABLE post_scores (
    post_id       UUID PRIMARY KEY REFERENCES posts(id) ON DELETE CASCADE,
    author_id     UUID NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL,
    is_public     BOOLEAN NOT NULL,
    place_id      UUID,
    interest_ids  SMALLINT[] NOT NULL DEFAULT '{}',
    engagement    DOUBLE PRECISION NOT NULL DEFAULT 0,
    velocity      DOUBLE PRECISION NOT NULL DEFAULT 0,
    score         DOUBLE PRECISION NOT NULL DEFAULT 0,
    updated_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX post_scores_score_idx      ON post_scores (score DESC) WHERE is_public;
CREATE INDEX post_scores_engagement_idx ON post_scores (engagement DESC) WHERE is_public;
CREATE INDEX post_scores_velocity_idx   ON post_scores (velocity DESC, score DESC) WHERE is_public;
CREATE INDEX post_scores_interests_idx  ON post_scores USING GIN (interest_ids);
CREATE INDEX post_scores_place_idx      ON post_scores (place_id) WHERE place_id IS NOT NULL;

CREATE TABLE reel_scores (
    reel_id          UUID PRIMARY KEY REFERENCES reels(id) ON DELETE CASCADE,
    author_id        UUID NOT NULL,
    created_at       TIMESTAMPTZ NOT NULL,
    is_public        BOOLEAN NOT NULL,
    interest_ids     SMALLINT[] NOT NULL DEFAULT '{}',
    engagement       DOUBLE PRECISION NOT NULL DEFAULT 0,
    velocity         DOUBLE PRECISION NOT NULL DEFAULT 0,
    watch_ratio      DOUBLE PRECISION NOT NULL DEFAULT 0,
    completion_rate  DOUBLE PRECISION NOT NULL DEFAULT 0,
    score            DOUBLE PRECISION NOT NULL DEFAULT 0,
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX reel_scores_score_idx      ON reel_scores (score DESC) WHERE is_public;
CREATE INDEX reel_scores_engagement_idx ON reel_scores (engagement DESC) WHERE is_public;
CREATE INDEX reel_scores_velocity_idx   ON reel_scores (velocity DESC, score DESC) WHERE is_public;
CREATE INDEX reel_scores_interests_idx  ON reel_scores USING GIN (interest_ids);

-- ---------------------------------------------------------------------
-- Indexes for the score job, nearby and suggestions
-- ---------------------------------------------------------------------
CREATE INDEX post_likes_created_idx     ON post_likes (created_at);
CREATE INDEX reel_likes_created_idx     ON reel_likes (created_at);
CREATE INDEX comments_created_idx       ON comments (created_at);
CREATE INDEX places_location_idx        ON places USING GIST (location);
CREATE INDEX users_city_idx             ON users (lower(city)) WHERE city IS NOT NULL;
CREATE INDEX users_popular_idx          ON users (follower_count DESC) WHERE status = 'active' AND deleted_at IS NULL;
CREATE INDEX user_interests_interest_idx ON user_interests (interest_id);

-- AI DJ Studio schema. Portable across H2 (PostgreSQL mode) and PostgreSQL.
-- All timestamps are epoch milliseconds (BIGINT) to keep R2DBC mapping simple.

CREATE TABLE IF NOT EXISTS users (
    id                VARCHAR(64)  PRIMARY KEY,
    email             VARCHAR(320) NOT NULL UNIQUE,
    display_name      VARCHAR(80)  NOT NULL,
    password_hash     VARCHAR(120) NOT NULL,
    role              VARCHAR(20)  NOT NULL,
    preferences_json  TEXT,
    created_at        BIGINT       NOT NULL
);

CREATE TABLE IF NOT EXISTS tracks (
    id                VARCHAR(64)   PRIMARY KEY,
    title             VARCHAR(200)  NOT NULL,
    artist            VARCHAR(200)  NOT NULL,
    duration_seconds  INT           NOT NULL,
    audio_asset_url   VARCHAR(500),
    bpm               DOUBLE PRECISION NOT NULL,
    camelot_key       VARCHAR(4)    NOT NULL,
    energy            DOUBLE PRECISION NOT NULL,
    valence           DOUBLE PRECISION NOT NULL,
    genre             VARCHAR(80),
    created_at        BIGINT        NOT NULL
);

CREATE TABLE IF NOT EXISTS track_timeline_events (
    id           VARCHAR(64)  PRIMARY KEY,
    track_id     VARCHAR(64)  NOT NULL,
    ts_seconds   INT          NOT NULL,
    event_type   VARCHAR(40)  NOT NULL,
    text_content TEXT         NOT NULL,
    source_ref   VARCHAR(120),
    CONSTRAINT fk_timeline_track FOREIGN KEY (track_id) REFERENCES tracks(id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_timeline_track ON track_timeline_events(track_id);

CREATE TABLE IF NOT EXISTS dj_lounges (
    id                        VARCHAR(64)  PRIMARY KEY,
    host_user_id              VARCHAR(64)  NOT NULL,
    invite_code               VARCHAR(16)  NOT NULL UNIQUE,
    vibe_profile              VARCHAR(80)  NOT NULL,
    current_track_id          VARCHAR(64),
    current_track_started_at  BIGINT,
    status                    VARCHAR(20)  NOT NULL,
    bpm_tolerance_pct         DOUBLE PRECISION NOT NULL,
    soundclash_enabled        BOOLEAN      NOT NULL,
    ai_verbosity              VARCHAR(20)  NOT NULL,
    max_participants          INT          NOT NULL,
    peak_participants         INT          NOT NULL DEFAULT 0,
    locked                    BOOLEAN      NOT NULL DEFAULT FALSE,
    auto_dj                   BOOLEAN      NOT NULL DEFAULT TRUE,
    host_disconnected         BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at                BIGINT       NOT NULL,
    ended_at                  BIGINT,
    CONSTRAINT fk_lounge_host FOREIGN KEY (host_user_id) REFERENCES users(id),
    CONSTRAINT fk_lounge_track FOREIGN KEY (current_track_id) REFERENCES tracks(id)
);
CREATE INDEX IF NOT EXISTS idx_lounge_status ON dj_lounges(status);
CREATE INDEX IF NOT EXISTS idx_lounge_host ON dj_lounges(host_user_id);

CREATE TABLE IF NOT EXISTS lounge_members (
    id         VARCHAR(64) PRIMARY KEY,
    lounge_id  VARCHAR(64) NOT NULL,
    user_id    VARCHAR(64) NOT NULL,
    role       VARCHAR(20) NOT NULL,
    active     BOOLEAN     NOT NULL DEFAULT TRUE,
    joined_at  BIGINT      NOT NULL,
    left_at    BIGINT,
    CONSTRAINT fk_member_lounge FOREIGN KEY (lounge_id) REFERENCES dj_lounges(id) ON DELETE CASCADE,
    CONSTRAINT fk_member_user FOREIGN KEY (user_id) REFERENCES users(id),
    CONSTRAINT uq_member UNIQUE (lounge_id, user_id)
);
CREATE INDEX IF NOT EXISTS idx_member_user ON lounge_members(user_id);

CREATE TABLE IF NOT EXISTS queue_entries (
    id                VARCHAR(64) PRIMARY KEY,
    lounge_id         VARCHAR(64) NOT NULL,
    track_id          VARCHAR(64) NOT NULL,
    queue_position    BIGINT      NOT NULL,
    vote_count        INT         NOT NULL DEFAULT 0,
    added_by_user_id  VARCHAR(64),
    created_at        BIGINT      NOT NULL,
    CONSTRAINT fk_queue_lounge FOREIGN KEY (lounge_id) REFERENCES dj_lounges(id) ON DELETE CASCADE,
    CONSTRAINT fk_queue_track FOREIGN KEY (track_id) REFERENCES tracks(id),
    CONSTRAINT uq_queue_track UNIQUE (lounge_id, track_id)
);
CREATE INDEX IF NOT EXISTS idx_queue_lounge ON queue_entries(lounge_id, queue_position);

CREATE TABLE IF NOT EXISTS soundclash_battles (
    id                 VARCHAR(64) PRIMARY KEY,
    lounge_id          VARCHAR(64) NOT NULL,
    opened_at          BIGINT      NOT NULL,
    closes_at          BIGINT      NOT NULL,
    status             VARCHAR(20) NOT NULL,
    winning_track_id   VARCHAR(64),
    opened_by_user_id  VARCHAR(64),
    resolved_at        BIGINT,
    CONSTRAINT fk_battle_lounge FOREIGN KEY (lounge_id) REFERENCES dj_lounges(id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_battle_lounge ON soundclash_battles(lounge_id, status);

CREATE TABLE IF NOT EXISTS soundclash_candidates (
    id                  VARCHAR(64) PRIMARY KEY,
    battle_id           VARCHAR(64) NOT NULL,
    track_id            VARCHAR(64) NOT NULL,
    submitted_by_user_id VARCHAR(64),
    vote_count          INT         NOT NULL DEFAULT 0,
    CONSTRAINT fk_candidate_battle FOREIGN KEY (battle_id) REFERENCES soundclash_battles(id) ON DELETE CASCADE,
    CONSTRAINT fk_candidate_track FOREIGN KEY (track_id) REFERENCES tracks(id),
    CONSTRAINT uq_candidate UNIQUE (battle_id, track_id)
);

CREATE TABLE IF NOT EXISTS chat_messages (
    id                VARCHAR(64) PRIMARY KEY,
    lounge_id         VARCHAR(64) NOT NULL,
    user_id           VARCHAR(64),
    msg_type          VARCHAR(24) NOT NULL,
    body              TEXT        NOT NULL,
    sentiment_score   DOUBLE PRECISION NOT NULL DEFAULT 0,
    sentiment_bucket  VARCHAR(16) NOT NULL DEFAULT 'neutral',
    ts_seconds        DOUBLE PRECISION NOT NULL DEFAULT 0,
    created_at        BIGINT      NOT NULL,
    CONSTRAINT fk_chat_lounge FOREIGN KEY (lounge_id) REFERENCES dj_lounges(id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_chat_lounge ON chat_messages(lounge_id, created_at);

CREATE TABLE IF NOT EXISTS chat_reactions (
    id          VARCHAR(64) PRIMARY KEY,
    message_id  VARCHAR(64) NOT NULL,
    user_id     VARCHAR(64) NOT NULL,
    emoji       VARCHAR(16) NOT NULL,
    created_at  BIGINT      NOT NULL,
    CONSTRAINT fk_reaction_message FOREIGN KEY (message_id) REFERENCES chat_messages(id) ON DELETE CASCADE,
    CONSTRAINT uq_reaction UNIQUE (message_id, user_id, emoji)
);

CREATE TABLE IF NOT EXISTS interactions (
    id             VARCHAR(64) PRIMARY KEY,
    user_id        VARCHAR(64) NOT NULL,
    track_id       VARCHAR(64) NOT NULL,
    lounge_id      VARCHAR(64),
    played_seconds INT         NOT NULL DEFAULT 0,
    completed      BOOLEAN     NOT NULL DEFAULT FALSE,
    liked          BOOLEAN     NOT NULL DEFAULT FALSE,
    created_at     BIGINT      NOT NULL,
    CONSTRAINT fk_interaction_user FOREIGN KEY (user_id) REFERENCES users(id),
    CONSTRAINT fk_interaction_track FOREIGN KEY (track_id) REFERENCES tracks(id)
);
CREATE INDEX IF NOT EXISTS idx_interaction_user ON interactions(user_id);
CREATE INDEX IF NOT EXISTS idx_interaction_track ON interactions(track_id);
CREATE INDEX IF NOT EXISTS idx_interaction_lounge ON interactions(lounge_id);

CREATE TABLE IF NOT EXISTS queue_events (
    id           VARCHAR(64) PRIMARY KEY,
    lounge_id    VARCHAR(64) NOT NULL,
    user_id      VARCHAR(64),
    event_type   VARCHAR(40) NOT NULL,
    payload_json TEXT,
    created_at   BIGINT      NOT NULL,
    CONSTRAINT fk_event_lounge FOREIGN KEY (lounge_id) REFERENCES dj_lounges(id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_event_lounge ON queue_events(lounge_id, created_at);

CREATE TABLE IF NOT EXISTS refresh_tokens (
    id          VARCHAR(64) PRIMARY KEY,
    user_id     VARCHAR(64) NOT NULL,
    token_hash  VARCHAR(128) NOT NULL UNIQUE,
    expires_at  BIGINT      NOT NULL,
    revoked     BOOLEAN     NOT NULL DEFAULT FALSE,
    created_at  BIGINT      NOT NULL,
    CONSTRAINT fk_refresh_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_refresh_user ON refresh_tokens(user_id);

-- Optimistic-lock version columns. A null version marks an entity as new, so
-- client-assigned string IDs are INSERTed instead of being treated as existing rows.
ALTER TABLE users ADD COLUMN IF NOT EXISTS version BIGINT;
ALTER TABLE tracks ADD COLUMN IF NOT EXISTS version BIGINT;
ALTER TABLE track_timeline_events ADD COLUMN IF NOT EXISTS version BIGINT;
ALTER TABLE dj_lounges ADD COLUMN IF NOT EXISTS version BIGINT;
ALTER TABLE lounge_members ADD COLUMN IF NOT EXISTS version BIGINT;
ALTER TABLE queue_entries ADD COLUMN IF NOT EXISTS version BIGINT;
ALTER TABLE soundclash_battles ADD COLUMN IF NOT EXISTS version BIGINT;
ALTER TABLE soundclash_candidates ADD COLUMN IF NOT EXISTS version BIGINT;
ALTER TABLE chat_messages ADD COLUMN IF NOT EXISTS version BIGINT;
ALTER TABLE chat_reactions ADD COLUMN IF NOT EXISTS version BIGINT;
ALTER TABLE interactions ADD COLUMN IF NOT EXISTS version BIGINT;
ALTER TABLE queue_events ADD COLUMN IF NOT EXISTS version BIGINT;
ALTER TABLE refresh_tokens ADD COLUMN IF NOT EXISTS version BIGINT;

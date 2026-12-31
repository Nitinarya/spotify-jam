CREATE TABLE IF NOT EXISTS library_tracks (
  id            TEXT PRIMARY KEY,
  owner_uid     TEXT NOT NULL,
  track_name    TEXT NOT NULL,
  artist_name   TEXT NOT NULL DEFAULT 'Me',
  duration_ms   BIGINT NOT NULL DEFAULT 0,
  object_key    TEXT NOT NULL,
  remote_url    TEXT NOT NULL,
  thumbnail_url TEXT NOT NULL DEFAULT '',
  created_at    TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at    TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_library_tracks_owner
  ON library_tracks (owner_uid, created_at DESC);

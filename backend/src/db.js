import fs from "fs";
import path from "path";
import { fileURLToPath } from "url";
import pg from "pg";

const { Pool } = pg;
const __dirname = path.dirname(fileURLToPath(import.meta.url));
const jsonDbPath = path.join(__dirname, "..", "data", "library-tracks.json");

const databaseUrl = (process.env.DATABASE_URL || "").trim();
const looksPlaceholder =
  !databaseUrl ||
  /PASSWORD|HOST|YOUR_/i.test(databaseUrl) ||
  databaseUrl.includes("://:");

let mode = "json";
/** @type {import('pg').Pool | null} */
let pool = null;

if (!looksPlaceholder) {
  try {
    // Validate URL early so we don't crash later on first query.
    // eslint-disable-next-line no-new
    new URL(databaseUrl);
    pool = new Pool({
      connectionString: databaseUrl,
      ssl: { rejectUnauthorized: false },
    });
    pool.on("error", (err) => {
      console.warn("Postgres pool error:", err.message);
    });
    mode = "postgres";
  } catch (e) {
    console.warn(
      `DATABASE_URL invalid (${e.message}). Falling back to local JSON metadata store.`,
    );
  }
} else {
  console.warn(
    "DATABASE_URL missing/placeholder. Using local JSON metadata store at backend/data/library-tracks.json",
  );
}

function ensureJsonDb() {
  const dir = path.dirname(jsonDbPath);
  if (!fs.existsSync(dir)) fs.mkdirSync(dir, { recursive: true });
  if (!fs.existsSync(jsonDbPath)) {
    fs.writeFileSync(jsonDbPath, "[]", "utf8");
  }
}

function readJsonTracks() {
  ensureJsonDb();
  try {
    const raw = fs.readFileSync(jsonDbPath, "utf8");
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? parsed : [];
  } catch {
    return [];
  }
}

function writeJsonTracks(tracks) {
  ensureJsonDb();
  fs.writeFileSync(jsonDbPath, JSON.stringify(tracks, null, 2), "utf8");
}

export async function listTracks(ownerUid) {
  if (mode === "postgres") {
    const { rows } = await pool.query(
      `SELECT id, owner_uid, track_name, artist_name, duration_ms,
              object_key, remote_url, thumbnail_url, created_at, updated_at
       FROM library_tracks
       WHERE owner_uid = $1
       ORDER BY created_at DESC`,
      [ownerUid],
    );
    return rows.map(mapRow);
  }
  return readJsonTracks()
    .filter((t) => t.ownerUid === ownerUid)
    .sort((a, b) => String(b.createdAt).localeCompare(String(a.createdAt)));
}

export async function upsertTrack(track) {
  if (mode === "postgres") {
    const { rows } = await pool.query(
      `INSERT INTO library_tracks (
          id, owner_uid, track_name, artist_name, duration_ms,
          object_key, remote_url, thumbnail_url, updated_at
       ) VALUES ($1,$2,$3,$4,$5,$6,$7,$8,NOW())
       ON CONFLICT (id) DO UPDATE SET
          track_name = EXCLUDED.track_name,
          artist_name = EXCLUDED.artist_name,
          duration_ms = EXCLUDED.duration_ms,
          object_key = EXCLUDED.object_key,
          remote_url = EXCLUDED.remote_url,
          thumbnail_url = EXCLUDED.thumbnail_url,
          updated_at = NOW()
       RETURNING *`,
      [
        track.id,
        track.ownerUid,
        track.trackName,
        track.artistName,
        track.durationMs,
        track.objectKey,
        track.remoteUrl,
        track.thumbnailUrl || "",
      ],
    );
    return mapRow(rows[0]);
  }

  const now = new Date().toISOString();
  const tracks = readJsonTracks();
  const next = {
    id: track.id,
    ownerUid: track.ownerUid,
    trackName: track.trackName,
    artistName: track.artistName,
    durationMs: Number(track.durationMs) || 0,
    objectKey: track.objectKey,
    remoteUrl: track.remoteUrl,
    thumbnailUrl: track.thumbnailUrl || "",
    createdAt: now,
    updatedAt: now,
  };
  const idx = tracks.findIndex((t) => t.id === track.id);
  if (idx >= 0) {
    next.createdAt = tracks[idx].createdAt || now;
    tracks[idx] = next;
  } else {
    tracks.push(next);
  }
  writeJsonTracks(tracks);
  return next;
}

export async function getTrack(ownerUid, trackId) {
  if (mode === "postgres") {
    const { rows } = await pool.query(
      `SELECT * FROM library_tracks WHERE id = $1 AND owner_uid = $2`,
      [trackId, ownerUid],
    );
    return rows[0] ? mapRow(rows[0]) : null;
  }
  return (
    readJsonTracks().find((t) => t.id === trackId && t.ownerUid === ownerUid) ||
    null
  );
}

export async function deleteTrack(ownerUid, trackId) {
  const existing = await getTrack(ownerUid, trackId);
  if (!existing) return null;
  if (mode === "postgres") {
    await pool.query(
      `DELETE FROM library_tracks WHERE id = $1 AND owner_uid = $2`,
      [trackId, ownerUid],
    );
    return existing;
  }
  writeJsonTracks(
    readJsonTracks().filter(
      (t) => !(t.id === trackId && t.ownerUid === ownerUid),
    ),
  );
  return existing;
}

function mapRow(row) {
  return {
    id: row.id,
    ownerUid: row.owner_uid,
    trackName: row.track_name,
    artistName: row.artist_name,
    durationMs: Number(row.duration_ms) || 0,
    objectKey: row.object_key,
    remoteUrl: row.remote_url,
    thumbnailUrl: row.thumbnail_url || "",
    createdAt: row.created_at,
    updatedAt: row.updated_at,
  };
}

console.log(`Library metadata store: ${mode}`);

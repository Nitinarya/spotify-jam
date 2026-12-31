import "dotenv/config";
import cors from "cors";
import express from "express";
import { requireUser } from "./auth.js";
import * as db from "./db.js";
import * as drive from "./drive.js";

const app = express();
const port = Number(process.env.PORT || 8787);

app.use(cors());
app.use(express.json({ limit: "1mb" }));

app.get("/health", (_req, res) => {
  res.json({
    ok: true,
    service: "jam-library-api",
    storage: "google-drive",
    folderId: process.env.GOOGLE_DRIVE_FOLDER_ID || null,
  });
});

app.post("/v1/library/presign", requireUser, async (req, res) => {
  try {
    const trackId = String(req.body.trackId || "").trim();
    const fileName = String(req.body.fileName || "audio.mp3").trim();
    const contentType = String(req.body.contentType || "audio/mpeg").trim();
    if (!trackId) return res.status(400).json({ error: "trackId required" });

    const signed = await drive.createUploadUrl(
      req.user.uid,
      trackId,
      fileName,
      contentType,
    );

    res.json({
      uploadUrl: signed.uploadUrl,
      objectKey: signed.objectKey,
      contentType: signed.contentType,
      remoteUrl: "",
    });
  } catch (e) {
    console.error(e);
    res.status(500).json({ error: e.message || "presign failed" });
  }
});

app.get("/v1/library/tracks", requireUser, async (req, res) => {
  try {
    const tracks = await db.listTracks(req.user.uid);
    res.json({ tracks });
  } catch (e) {
    console.error(e);
    res.status(500).json({ error: e.message || "list failed" });
  }
});

/** Search songs in the shared Google Drive jam folder by file name. */
app.get("/v1/library/search", requireUser, async (req, res) => {
  try {
    const q = String(req.query.q || "").trim();
    if (q.length < 1) {
      return res.json({ tracks: [], query: q });
    }
    const tracks = await drive.searchFolderByName(q, { limit: 25 });
    res.json({ tracks, query: q });
  } catch (e) {
    console.error(e);
    res.status(500).json({ error: e.message || "drive search failed" });
  }
});

app.post("/v1/library/tracks", requireUser, async (req, res) => {
  try {
    const id = String(req.body.id || req.body.trackId || "").trim();
    const trackName = String(req.body.trackName || "").trim();
    const artistName = String(req.body.artistName || "Me").trim() || "Me";
    const durationMs = Number(req.body.durationMs || 0);
    const objectKey = String(req.body.objectKey || "").trim();
    const thumbnailUrl = String(req.body.thumbnailUrl || "").trim();

    if (!id || !trackName || !objectKey) {
      return res.status(400).json({ error: "id, trackName, objectKey required" });
    }

    if (objectKey.startsWith("pending/")) {
      return res.status(400).json({
        error: "Upload incomplete — objectKey must be the Google Drive file id from the upload response",
      });
    }

    await drive.assertOwnedFile(objectKey, req.user.uid);
    const remoteUrl = await drive.createPlayUrl(objectKey);
    const saved = await db.upsertTrack({
      id,
      ownerUid: req.user.uid,
      trackName,
      artistName,
      durationMs,
      objectKey,
      remoteUrl,
      thumbnailUrl,
    });
    res.json({ track: saved });
  } catch (e) {
    console.error(e);
    const status = e.status || 500;
    res.status(status).json({ error: e.message || "save failed" });
  }
});

app.delete("/v1/library/tracks/:id", requireUser, async (req, res) => {
  try {
    const existing = await db.deleteTrack(req.user.uid, req.params.id);
    if (!existing) return res.status(404).json({ error: "Not found" });
    await drive.deleteObject(existing.objectKey).catch((err) => {
      console.warn("Drive delete failed", err.message);
    });
    res.json({ ok: true });
  } catch (e) {
    console.error(e);
    res.status(500).json({ error: e.message || "delete failed" });
  }
});

/** Public-ish stream used as jam play URL (file ids are unguessable). */
app.get("/v1/library/stream/:fileId", async (req, res) => {
  try {
    const fileId = String(req.params.fileId || "").trim();
    if (!fileId || fileId.startsWith("pending/")) {
      return res.status(400).json({ error: "invalid fileId" });
    }
    await drive.streamFile(fileId, req, res);
  } catch (e) {
    console.error(e);
    if (!res.headersSent) {
      res.status(500).json({ error: e.message || "stream failed" });
    }
  }
});

// Bind IPv4 explicitly so physical phones can reach the Mac LAN IP.
app.listen(port, "0.0.0.0", () => {
  console.log(`Library API listening on http://0.0.0.0:${port} (Google Drive storage)`);
});

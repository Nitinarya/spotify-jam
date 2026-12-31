import { google } from "googleapis";
import { Readable } from "stream";

const clientId = process.env.GOOGLE_OAUTH_CLIENT_ID;
const clientSecret = process.env.GOOGLE_OAUTH_CLIENT_SECRET;
const refreshToken = process.env.GOOGLE_DRIVE_REFRESH_TOKEN;
const folderId = process.env.GOOGLE_DRIVE_FOLDER_ID;
const publicApiBase = (process.env.PUBLIC_API_BASE_URL || "").replace(/\/$/, "");

if (!clientId || !clientSecret || !refreshToken) {
  throw new Error(
    "GOOGLE_OAUTH_CLIENT_ID, GOOGLE_OAUTH_CLIENT_SECRET, and GOOGLE_DRIVE_REFRESH_TOKEN are required. Run: npm run drive:auth",
  );
}

if (!folderId) {
  throw new Error(
    "GOOGLE_DRIVE_FOLDER_ID is required (created by npm run drive:auth into your Gmail Drive).",
  );
}

const quotaProject = process.env.GOOGLE_CLOUD_QUOTA_PROJECT || "";

const oauth2 = new google.auth.OAuth2(clientId, clientSecret);
oauth2.setCredentials({ refresh_token: refreshToken });
if (quotaProject) {
  oauth2.quotaProjectId = quotaProject;
}

export const drive = google.drive({ version: "v3", auth: oauth2 });

export function objectKeyFor(ownerUid, trackId, fileName) {
  // Placeholder until the Drive file id is known after upload.
  const safeName = String(fileName || "audio.mp3")
    .replace(/[^a-zA-Z0-9._-]/g, "_")
    .slice(0, 120);
  return `pending/${ownerUid}/${trackId}/${safeName}`;
}

/** Human-readable Drive name — track id / owner live in appProperties. */
function driveFileName(fileName) {
  const raw = String(fileName || "audio.mp3").trim() || "audio.mp3";
  const safeName = raw
    .replace(/[\\/:*?"<>|]/g, "_")
    .replace(/\s+/g, " ")
    .trim()
    .slice(0, 200);
  return safeName || "audio.mp3";
}

async function getAccessToken() {
  const token = await oauth2.getAccessToken();
  const accessToken = typeof token === "string" ? token : token?.token;
  if (!accessToken) throw new Error("Failed to refresh Google Drive access token");
  return accessToken;
}

/**
 * Start a Drive resumable upload session. The Android app PUTs bytes to uploadUrl
 * (same shape as the old S3 presign flow). Response body contains the Drive file id.
 */
export async function createUploadUrl(ownerUid, trackId, fileName, contentType) {
  const mimeType = contentType || "audio/mpeg";
  const accessToken = await getAccessToken();
  const metadata = {
    name: driveFileName(fileName),
    parents: [folderId],
    mimeType,
    appProperties: {
      ownerUid: String(ownerUid),
      trackId: String(trackId),
      source: "jamendo-jam",
    },
  };

  const initHeaders = {
    Authorization: `Bearer ${accessToken}`,
    "Content-Type": "application/json; charset=UTF-8",
    "X-Upload-Content-Type": mimeType,
  };
  if (quotaProject) initHeaders["X-Goog-User-Project"] = quotaProject;

  const initRes = await fetch(
    "https://www.googleapis.com/upload/drive/v3/files?uploadType=resumable&fields=id,name,webContentLink,webViewLink",
    {
      method: "POST",
      headers: initHeaders,
      body: JSON.stringify(metadata),
    },
  );

  if (!initRes.ok) {
    const errText = await initRes.text();
    throw new Error(`Drive resumable init failed (${initRes.status}): ${errText}`);
  }

  const uploadUrl = initRes.headers.get("location");
  if (!uploadUrl) {
    throw new Error("Drive did not return a resumable upload URL");
  }

  return {
    uploadUrl,
    objectKey: objectKeyFor(ownerUid, trackId, fileName),
    contentType: mimeType,
  };
}

export async function assertOwnedFile(fileId, ownerUid) {
  const meta = await drive.files.get({
    fileId,
    fields: "id,name,appProperties,parents",
  });
  const props = meta.data.appProperties || {};
  if (props.ownerUid && props.ownerUid !== ownerUid) {
    const err = new Error("Drive file does not belong to this user");
    err.status = 403;
    throw err;
  }
  const parents = meta.data.parents || [];
  if (folderId && parents.length && !parents.includes(folderId)) {
    const err = new Error("Drive file is outside the Jam folder");
    err.status = 403;
    throw err;
  }
  return meta.data;
}

export async function makePublicReadable(fileId) {
  try {
    await drive.permissions.create({
      fileId,
      requestBody: {
        role: "reader",
        type: "anyone",
      },
    });
  } catch (e) {
    if (!String(e.message || e).toLowerCase().includes("already")) {
      console.warn("Drive permission warn:", e.message || e);
    }
  }
}

export function publicOrSignedPlayUrl(fileId) {
  if (publicApiBase && fileId && !String(fileId).startsWith("pending/")) {
    return `${publicApiBase}/v1/library/stream/${fileId}`;
  }
  if (fileId && !String(fileId).startsWith("pending/")) {
    return `https://drive.google.com/uc?export=download&confirm=t&id=${fileId}`;
  }
  return null;
}

export async function createPlayUrl(fileId) {
  await makePublicReadable(fileId);
  const fromPublic = publicOrSignedPlayUrl(fileId);
  if (fromPublic) return fromPublic;
  return `https://drive.google.com/uc?export=download&confirm=t&id=${fileId}`;
}

export async function deleteObject(fileId) {
  if (!fileId || String(fileId).startsWith("pending/")) return;
  await drive.files.delete({ fileId });
}

/**
 * Search audio files in the Jam Drive folder by name (case-insensitive contains).
 * Returns jam-ready tracks with stream URLs both listeners can play.
 */
export async function searchFolderByName(query, { limit = 25 } = {}) {
  const q = String(query || "").trim();
  if (q.length < 1) return [];

  const escaped = q.replace(/\\/g, "\\\\").replace(/'/g, "\\'");
  const driveQuery = [
    `'${folderId}' in parents`,
    "trashed = false",
    `name contains '${escaped}'`,
  ].join(" and ");

  const listed = await drive.files.list({
    q: driveQuery,
    spaces: "drive",
    pageSize: Math.min(Math.max(Number(limit) || 25, 1), 50),
    fields: "files(id,name,mimeType,size,appProperties)",
    orderBy: "modifiedTime desc",
  });

  const files = listed.data.files || [];
  const audioish = files.filter((f) => {
    const mime = String(f.mimeType || "").toLowerCase();
    const name = String(f.name || "").toLowerCase();
    if (mime.startsWith("audio/")) return true;
    return /\.(mp3|m4a|aac|wav|ogg|flac|opus)$/i.test(name);
  });

  return Promise.all(
    audioish.map(async (f) => {
      const fileId = f.id;
      const remoteUrl = await createPlayUrl(fileId);
      const props = f.appProperties || {};
      const baseName = String(f.name || "Untitled").replace(/\.[^.]+$/, "") || String(f.name);
      return {
        id: `drive_${fileId}`,
        trackName: baseName,
        artistName: "Google Drive",
        durationMs: 0,
        objectKey: fileId,
        remoteUrl,
        thumbnailUrl: "",
        source: "google-drive",
        ownerUid: props.ownerUid || null,
        sourceFileName: f.name || baseName,
      };
    }),
  );
}

/**
 * Stream a Drive file to the HTTP response (supports Range for ExoPlayer seek).
 */
export async function streamFile(fileId, req, res) {
  const accessToken = await getAccessToken();
  const range = req.headers.range;

  const meta = await drive.files.get({
    fileId,
    fields: "id,name,mimeType,size",
  });
  const mimeType = meta.data.mimeType || "audio/mpeg";
  const size = meta.data.size ? Number(meta.data.size) : undefined;

  const headers = { Authorization: `Bearer ${accessToken}` };
  if (quotaProject) headers["X-Goog-User-Project"] = quotaProject;
  if (range) headers.Range = range;

  const driveRes = await fetch(
    `https://www.googleapis.com/drive/v3/files/${encodeURIComponent(fileId)}?alt=media`,
    { headers },
  );

  if (!(driveRes.status === 200 || driveRes.status === 206)) {
    const errText = await driveRes.text();
    throw new Error(`Drive stream failed (${driveRes.status}): ${errText.slice(0, 300)}`);
  }

  res.status(driveRes.status);
  res.setHeader("Content-Type", mimeType);
  res.setHeader("Accept-Ranges", "bytes");
  res.setHeader("Cache-Control", "private, max-age=3600");
  if (size != null && !range) {
    res.setHeader("Content-Length", String(size));
  }
  const contentRange = driveRes.headers.get("content-range");
  if (contentRange) res.setHeader("Content-Range", contentRange);
  const contentLength = driveRes.headers.get("content-length");
  if (contentLength) res.setHeader("Content-Length", contentLength);

  if (!driveRes.body) {
    res.end();
    return;
  }

  Readable.fromWeb(driveRes.body).pipe(res);
}

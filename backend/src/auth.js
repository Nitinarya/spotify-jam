import admin from "firebase-admin";
import fs from "fs";

const skipAuth =
  String(process.env.DEV_SKIP_AUTH || "false").toLowerCase() === "true";

let initialized = false;

function decodeJwtUid(token) {
  try {
    const payload = token.split(".")[1];
    if (!payload) return "";
    const json = Buffer.from(payload, "base64url").toString("utf8");
    const data = JSON.parse(json);
    return String(data.user_id || data.sub || "").trim();
  } catch {
    return "";
  }
}

function initFirebase() {
  if (initialized || skipAuth) return;

  const credPath = process.env.GOOGLE_APPLICATION_CREDENTIALS;
  if (credPath && fs.existsSync(credPath)) {
    admin.initializeApp({
      credential: admin.credential.cert(
        JSON.parse(fs.readFileSync(credPath, "utf8")),
      ),
    });
    initialized = true;
    return;
  }

  // Missing service-account file: do NOT call applicationDefault() while
  // GOOGLE_APPLICATION_CREDENTIALS points at a missing path (crashes Node).
  if (credPath) {
    delete process.env.GOOGLE_APPLICATION_CREDENTIALS;
  }
  throw new Error(
    "Firebase service account JSON missing. Add backend/firebase-service-account.json or set DEV_SKIP_AUTH=true",
  );
}

export async function requireUser(req, res, next) {
  try {
    const header = req.header("authorization") || "";
    const token = header.startsWith("Bearer ") ? header.slice(7) : "";

    if (skipAuth) {
      const uid =
        decodeJwtUid(token) ||
        req.header("x-dev-uid") ||
        "dev-user";
      req.user = { uid };
      return next();
    }

    initFirebase();
    if (!token) {
      return res.status(401).json({ error: "Missing Bearer Firebase ID token" });
    }
    const decoded = await admin.auth().verifyIdToken(token);
    req.user = { uid: decoded.uid };
    return next();
  } catch (e) {
    return res.status(401).json({ error: e.message || "Invalid token" });
  }
}

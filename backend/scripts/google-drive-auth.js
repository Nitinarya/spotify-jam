/**
 * One-time Google Drive OAuth for nitinjam036@gmail.com (or any Gmail).
 *
 * Prerequisites:
 * 1. Google Cloud Console → create/select a project
 * 2. Enable "Google Drive API"
 * 3. Configure OAuth consent screen (External / Testing is fine; add your Gmail as a test user)
 * 4. APIs & Services → Credentials → Create OAuth client ID → Desktop app
 * 5. Under the client, add authorized redirect URI:
 *      http://127.0.0.1:53682/oauth2callback
 * 6. Copy Client ID + Client Secret into backend/.env:
 *      GOOGLE_OAUTH_CLIENT_ID=...
 *      GOOGLE_OAUTH_CLIENT_SECRET=...
 *
 * Then run: npm run drive:auth
 * Sign in with the Gmail that should own the songs folder (nitinjam036@gmail.com).
 */
import "dotenv/config";
import http from "http";
import { URL } from "url";
import { google } from "googleapis";
import fs from "fs";
import path from "path";
import { fileURLToPath } from "url";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const envPath = path.resolve(__dirname, "../.env");

const clientId = process.env.GOOGLE_OAUTH_CLIENT_ID;
const clientSecret = process.env.GOOGLE_OAUTH_CLIENT_SECRET;
const expectedEmail = (process.env.GOOGLE_DRIVE_OWNER_EMAIL || "nitinjam036@gmail.com")
  .trim()
  .toLowerCase();
const folderName = process.env.GOOGLE_DRIVE_FOLDER_NAME || "JamendoJam Songs";

if (!clientId || !clientSecret) {
  console.error(
    "Missing GOOGLE_OAUTH_CLIENT_ID / GOOGLE_OAUTH_CLIENT_SECRET in backend/.env",
  );
  process.exit(1);
}

const REDIRECT_PORT = 53682;
const REDIRECT_URI = `http://127.0.0.1:${REDIRECT_PORT}/oauth2callback`;
const SCOPES = [
  // Full drive so files uploaded in the Drive UI (not only via this app) are visible.
  "https://www.googleapis.com/auth/drive",
  "https://www.googleapis.com/auth/userinfo.email",
];

const oauth2 = new google.auth.OAuth2(clientId, clientSecret, REDIRECT_URI);

function upsertEnv(key, value) {
  let text = "";
  if (fs.existsSync(envPath)) {
    text = fs.readFileSync(envPath, "utf8");
  }
  const line = `${key}=${value}`;
  const re = new RegExp(`^${key}=.*$`, "m");
  if (re.test(text)) {
    text = text.replace(re, line);
  } else {
    text = `${text.trimEnd()}\n${line}\n`;
  }
  fs.writeFileSync(envPath, text, "utf8");
}

async function ensureFolder(auth) {
  const drive = google.drive({ version: "v3", auth });
  const existing = await drive.files.list({
    q: `name='${folderName.replace(/'/g, "\\'")}' and mimeType='application/vnd.google-apps.folder' and trashed=false`,
    fields: "files(id,name)",
    spaces: "drive",
    pageSize: 5,
  });
  if (existing.data.files?.length) {
    return existing.data.files[0].id;
  }
  const created = await drive.files.create({
    requestBody: {
      name: folderName,
      mimeType: "application/vnd.google-apps.folder",
    },
    fields: "id,name",
  });
  return created.data.id;
}

async function main() {
  const authUrl = oauth2.generateAuthUrl({
    access_type: "offline",
    prompt: "consent",
    scope: SCOPES,
    include_granted_scopes: true,
  });

  console.log("\n=== Google Drive setup for Jamendo Jam ===");
  console.log(`Expected account: ${expectedEmail}`);
  console.log(`Folder name:     ${folderName}`);
  console.log("\n1) Open this URL in your browser and sign in:\n");
  console.log(authUrl);
  console.log(`\n2) Waiting for OAuth callback on ${REDIRECT_URI} ...\n`);

  const code = await new Promise((resolve, reject) => {
    const server = http.createServer(async (req, res) => {
      try {
        const url = new URL(req.url, REDIRECT_URI);
        if (url.pathname !== "/oauth2callback") {
          res.writeHead(404);
          res.end("Not found");
          return;
        }
        const err = url.searchParams.get("error");
        if (err) {
          res.writeHead(400, { "Content-Type": "text/html" });
          res.end(`<h1>Auth failed</h1><p>${err}</p>`);
          server.close();
          reject(new Error(err));
          return;
        }
        const authCode = url.searchParams.get("code");
        res.writeHead(200, { "Content-Type": "text/html" });
        res.end(
          "<h1>Google Drive connected</h1><p>You can close this tab and return to the terminal.</p>",
        );
        server.close();
        resolve(authCode);
      } catch (e) {
        reject(e);
      }
    });
    server.listen(REDIRECT_PORT, "127.0.0.1");
  });

  const { tokens } = await oauth2.getToken(code);
  if (!tokens.refresh_token) {
    console.error(
      "No refresh_token returned. Revoke prior access at https://myaccount.google.com/permissions and re-run with prompt=consent.",
    );
    process.exit(1);
  }
  oauth2.setCredentials(tokens);

  const oauth2api = google.oauth2({ version: "v2", auth: oauth2 });
  const me = await oauth2api.userinfo.get();
  const email = (me.data.email || "").toLowerCase();
  console.log(`Signed in as: ${email}`);
  if (expectedEmail && email !== expectedEmail) {
    console.warn(
      `Warning: expected ${expectedEmail} but got ${email}. Continuing with ${email}.`,
    );
  }

  const folderId = await ensureFolder(oauth2);
  console.log(`Drive folder ready: "${folderName}" → ${folderId}`);

  upsertEnv("GOOGLE_DRIVE_REFRESH_TOKEN", tokens.refresh_token);
  upsertEnv("GOOGLE_DRIVE_FOLDER_ID", folderId);
  upsertEnv("GOOGLE_DRIVE_OWNER_EMAIL", email || expectedEmail);

  console.log("\nSaved to backend/.env:");
  console.log("  GOOGLE_DRIVE_REFRESH_TOKEN=***");
  console.log(`  GOOGLE_DRIVE_FOLDER_ID=${folderId}`);
  console.log(`  GOOGLE_DRIVE_OWNER_EMAIL=${email || expectedEmail}`);
  console.log("\nNext:");
  console.log("  1) Set PUBLIC_API_BASE_URL so jam devices can stream (e.g. http://YOUR_LAN_IP:8787)");
  console.log("  2) npm run db:migrate");
  console.log("  3) npm run dev");
  console.log(`\nOpen Drive: https://drive.google.com/drive/folders/${folderId}\n`);
}

main().catch((e) => {
  console.error(e);
  process.exit(1);
});

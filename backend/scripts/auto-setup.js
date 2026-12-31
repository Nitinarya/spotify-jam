/**
 * One-command Drive setup.
 *
 *   npm run setup
 *
 * Uses gcloud application-default login (browser once), then writes .env,
 * creates the Drive folder, sets PUBLIC_API_BASE_URL, and migrates the DB.
 * No Google Cloud Console OAuth-client clicking required.
 */
import { execFileSync, spawnSync } from "child_process";
import fs from "fs";
import os from "os";
import path from "path";
import { fileURLToPath } from "url";
import { google } from "googleapis";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const backendRoot = path.resolve(__dirname, "..");
const envPath = path.join(backendRoot, ".env");
const examplePath = path.join(backendRoot, ".env.example");

const SCOPES = [
  "https://www.googleapis.com/auth/cloud-platform",
  // Full drive (not drive.file) so manually uploaded songs in the Jam folder are listable.
  "https://www.googleapis.com/auth/drive",
  "https://www.googleapis.com/auth/userinfo.email",
  "openid",
].join(",");

function loadDotEnvFile() {
  if (!fs.existsSync(envPath)) {
    if (fs.existsSync(examplePath)) fs.copyFileSync(examplePath, envPath);
    else fs.writeFileSync(envPath, "", "utf8");
  }
  const values = {};
  for (const line of fs.readFileSync(envPath, "utf8").split("\n")) {
    const m = line.match(/^([A-Z0-9_]+)=(.*)$/);
    if (m) values[m[1]] = m[2];
  }
  return values;
}

function envGet(key, fallback = "") {
  return (process.env[key] || loadDotEnvFile()[key] || fallback).trim();
}

const expectedEmail = envGet(
  "GOOGLE_DRIVE_OWNER_EMAIL",
  "nitinjam036@gmail.com",
).toLowerCase();
const folderName = envGet("GOOGLE_DRIVE_FOLDER_NAME", "JamendoJam Songs");

function log(step, msg) {
  console.log(`\n[${step}] ${msg}`);
}

function upsertEnv(key, value) {
  let text = fs.existsSync(envPath) ? fs.readFileSync(envPath, "utf8") : "";
  if (!text.trim() && fs.existsSync(examplePath)) {
    text = fs.readFileSync(examplePath, "utf8");
  }
  const line = `${key}=${value}`;
  const re = new RegExp(`^${key}=.*$`, "m");
  text = re.test(text) ? text.replace(re, line) : `${text.trimEnd()}\n${line}\n`;
  fs.writeFileSync(envPath, text, "utf8");
  process.env[key] = value;
}

function which(cmd) {
  const r = spawnSync("bash", ["-lc", `command -v ${cmd}`], { encoding: "utf8" });
  return r.status === 0 ? r.stdout.trim() : "";
}

function ensureGcloud() {
  let gcloud = which("gcloud");
  if (gcloud) return gcloud;
  log("1/5", "Installing Google Cloud SDK via Homebrew...");
  const brew = which("brew");
  if (!brew) throw new Error("Homebrew not found. Install brew, then re-run npm run setup");
  const install = spawnSync(brew, ["install", "--cask", "google-cloud-sdk"], {
    stdio: "inherit",
  });
  if (install.status !== 0) throw new Error("Failed to install google-cloud-sdk");
  gcloud = which("gcloud");
  if (!gcloud) {
    const candidates = [
      "/opt/homebrew/bin/gcloud",
      "/opt/homebrew/share/google-cloud-sdk/bin/gcloud",
      "/usr/local/bin/gcloud",
    ];
    gcloud = candidates.find((p) => fs.existsSync(p)) || "";
  }
  if (!gcloud) throw new Error("gcloud not on PATH after install");
  return gcloud;
}

function adcPath() {
  return path.join(
    os.homedir(),
    ".config/gcloud/application_default_credentials.json",
  );
}

function readAdc() {
  const p = adcPath();
  if (!fs.existsSync(p)) return null;
  try {
    return JSON.parse(fs.readFileSync(p, "utf8"));
  } catch {
    return null;
  }
}

function adcReady(adc) {
  return Boolean(
    adc?.type === "authorized_user" &&
      adc.client_id &&
      adc.client_secret &&
      adc.refresh_token,
  );
}

function runAdcLogin(gcloud) {
  log(
    "1/5",
    `Opening Google login — sign in as ${expectedEmail} and allow Drive + Cloud access.`,
  );
  const env = { ...process.env };
  delete env.GOOGLE_APPLICATION_CREDENTIALS;
  const result = spawnSync(
    gcloud,
    [
      "auth",
      "application-default",
      "login",
      "--quiet",
      `--scopes=${SCOPES}`,
      "--disable-quota-project",
    ],
    { stdio: "inherit", env },
  );
  if (result.status !== 0) {
    throw new Error(
      "Google login failed / cancelled. Re-run: npm run setup:login",
    );
  }
}

function lanIp() {
  for (const iface of ["en0", "en1"]) {
    try {
      const out = execFileSync("ipconfig", ["getifaddr", iface], {
        encoding: "utf8",
      }).trim();
      if (out) return out;
    } catch {
      /* continue */
    }
  }
  for (const entries of Object.values(os.networkInterfaces())) {
    for (const e of entries || []) {
      if (e.family === "IPv4" && !e.internal) return e.address;
    }
  }
  return "127.0.0.1";
}

function ensureQuotaProject(gcloud) {
  const adc = readAdc();
  const configured = spawnSync(
    gcloud,
    ["config", "get-value", "project"],
    { encoding: "utf8" },
  );
  const configuredProject = (configured.stdout || "").trim();
  const listed = spawnSync(
    gcloud,
    ["projects", "list", "--format=value(projectId)", "--limit=20"],
    { encoding: "utf8" },
  );
  const listedIds = (listed.stdout || "")
    .split("\n")
    .map((s) => s.trim())
    .filter(Boolean);

  let projectId =
    envGet("GOOGLE_CLOUD_QUOTA_PROJECT") ||
    adc?.quota_project_id ||
    (configuredProject && configuredProject !== "(unset)" ? configuredProject : "") ||
    listedIds.find((id) => id.startsWith("jamendojam")) ||
    listedIds[0];

  if (!projectId) {
    projectId = `jamendojam${Date.now().toString().slice(-6)}`;
    console.log(`  Creating GCP project ${projectId} (needed as Drive quota project)...`);
    const created = spawnSync(
      gcloud,
      ["projects", "create", projectId, "--name=Jamendo Jam"],
      { encoding: "utf8" },
    );
    if (created.status !== 0) {
      const err = `${created.stderr || ""}\n${created.stdout || ""}`;
      if (/Terms of Service/i.test(err)) {
        spawnSync("open", ["https://console.cloud.google.com/welcome"], {
          stdio: "ignore",
        });
        throw new Error(
          "Google Cloud Terms of Service not accepted yet for nitinjam036@gmail.com.\n" +
            "I opened https://console.cloud.google.com/welcome — accept the ToS once,\n" +
            "then re-run: npm run setup",
        );
      }
      throw new Error(`Failed to create GCP project:\n${err}`);
    }
  } else {
    console.log(`  Using GCP project ${projectId}`);
  }

  spawnSync(gcloud, ["config", "set", "project", projectId], { stdio: "inherit" });
  const enable = spawnSync(
    gcloud,
    ["services", "enable", "drive.googleapis.com", `--project=${projectId}`],
    { encoding: "utf8" },
  );
  if (enable.status !== 0) {
    console.warn(`  Enable Drive API warn: ${(enable.stderr || "").slice(0, 200)}`);
  }

  const env = { ...process.env };
  delete env.GOOGLE_APPLICATION_CREDENTIALS;
  const quota = spawnSync(
    gcloud,
    ["auth", "application-default", "set-quota-project", projectId],
    { encoding: "utf8", env },
  );
  if (quota.status !== 0) {
    console.warn(`  set-quota-project warn: ${(quota.stderr || "").slice(0, 200)}`);
  }
  upsertEnv("GOOGLE_CLOUD_QUOTA_PROJECT", projectId);
  return projectId;
}

async function createFolder(auth, email) {
  const drive = google.drive({ version: "v3", auth });
  try {
    const existing = await drive.files.list({
      q: `name='${folderName.replace(/'/g, "\\'")}' and mimeType='application/vnd.google-apps.folder' and trashed=false`,
      fields: "files(id,name)",
      spaces: "drive",
      pageSize: 5,
    });
    if (existing.data.files?.length) {
      console.log(`  Reusing Drive folder "${folderName}"`);
      return existing.data.files[0].id;
    }
    const created = await drive.files.create({
      requestBody: {
        name: folderName,
        mimeType: "application/vnd.google-apps.folder",
      },
      fields: "id,name",
    });
    console.log(`  Created Drive folder "${folderName}" for ${email}`);
    return created.data.id;
  } catch (e) {
    const msg = e?.message || String(e);
    if (/quota project/i.test(msg) || /Terms of Service/i.test(msg)) {
      throw new Error(
        `${msg}\n\nFix: open https://console.cloud.google.com/welcome , accept Cloud ToS, then: npm run setup`,
      );
    }
    throw e;
  }
}

function migrateIfPossible() {
  const dbUrl = envGet("DATABASE_URL");
  if (!dbUrl) {
    console.warn(
      "  DATABASE_URL missing — skip migrate. Add it to .env then: npm run db:migrate",
    );
    return;
  }
  log("5/5", "Running database migrate...");
  const r = spawnSync("node", ["src/migrate.js"], {
    cwd: backendRoot,
    stdio: "inherit",
    env: process.env,
  });
  if (r.status !== 0) {
    console.warn(
      "  Migrate failed — fix DATABASE_URL and re-run npm run db:migrate",
    );
  }
}

async function main() {
  console.log("=== Jamendo Jam auto setup (Google Drive) ===");
  console.log(`Target Gmail: ${expectedEmail}`);
  loadDotEnvFile();

  const gcloud = ensureGcloud();
  let adc = readAdc();
  const forceLogin = process.argv.includes("--login") || !adcReady(adc);

  if (forceLogin) {
    runAdcLogin(gcloud);
    adc = readAdc();
  } else {
    log("1/5", `Reusing Google credentials at ${adcPath()}`);
  }
  if (!adcReady(adc)) {
    throw new Error("Google credentials incomplete after login");
  }

  log("2/5", "Writing OAuth + Drive settings into backend/.env");
  upsertEnv("GOOGLE_OAUTH_CLIENT_ID", adc.client_id);
  upsertEnv("GOOGLE_OAUTH_CLIENT_SECRET", adc.client_secret);
  upsertEnv("GOOGLE_DRIVE_REFRESH_TOKEN", adc.refresh_token);

  log("2b/5", "Ensuring GCP project + Drive API quota project");
  const quotaProject = ensureQuotaProject(gcloud);

  const oauth2 = new google.auth.OAuth2(adc.client_id, adc.client_secret);
  oauth2.setCredentials({ refresh_token: adc.refresh_token });

  let email = expectedEmail;
  try {
    const me = await google.oauth2({ version: "v2", auth: oauth2 }).userinfo.get();
    email = (me.data.email || expectedEmail).toLowerCase();
  } catch (e) {
    console.warn(`  userinfo warn: ${e.message || e}`);
  }
  log("3/5", `Signed in as ${email}`);
  if (expectedEmail && email !== expectedEmail) {
    console.warn(
      `  Warning: expected ${expectedEmail}, got ${email}. Using ${email}.`,
    );
  }

  oauth2.quotaProjectId = quotaProject;
  const folderId = await createFolder(oauth2, email || expectedEmail);
  upsertEnv("GOOGLE_DRIVE_FOLDER_ID", folderId);
  upsertEnv("GOOGLE_DRIVE_OWNER_EMAIL", email || expectedEmail);
  upsertEnv("GOOGLE_DRIVE_FOLDER_NAME", folderName);

  const ip = lanIp();
  const publicBase = `http://${ip}:8787`;
  log("4/5", `Setting PUBLIC_API_BASE_URL=${publicBase}`);
  upsertEnv("PUBLIC_API_BASE_URL", publicBase);

  migrateIfPossible();

  console.log("\n✅ Setup complete — no Cloud Console OAuth client steps needed.");
  console.log(
    `  Drive folder: https://drive.google.com/drive/folders/${folderId}`,
  );
  console.log(`  Stream base:  ${publicBase}`);
  console.log("\nStart API:");
  console.log("  npm run dev");

  if (!fs.existsSync(path.join(backendRoot, "firebase-service-account.json"))) {
    console.log(
      "\nNote: firebase-service-account.json is still missing for Firebase token auth.",
    );
    console.log(
      "For local smoke tests you can set DEV_SKIP_AUTH=true in .env.",
    );
  }
}

main().catch((e) => {
  console.error("\n❌ Setup failed:", e.message || e);
  process.exit(1);
});

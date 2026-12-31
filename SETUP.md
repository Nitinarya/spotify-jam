# Jamendo Jam — setup

Hybrid architecture:

| Concern | Stack |
|--------|--------|
| Auth + jam rooms / playback / queue | **Firebase** (Anonymous Auth + Realtime Database) |
| Personal uploads (audio bytes) | **Google Drive** (Gmail folder: `nitinjam036@gmail.com`) |
| Personal upload metadata | **Aiven Postgres** via local `backend/` API |
| Offline cache on phone | Room DB + app files |

## 1. Firebase (jam sync only)

1. Create a project at [Firebase Console](https://console.firebase.google.com/).
2. Add an Android app with package name `com.example.spotifyjam`.
3. Download `google-services.json` into [`app/google-services.json`](app/google-services.json).
4. Enable **Authentication → Anonymous**.
5. Create a **Realtime Database** (test mode for local MVP).
6. Re-download `google-services.json` so it includes `firebase_url`.
7. Project settings → **Service accounts** → Generate new private key → save as  
   `backend/firebase-service-account.json` (gitignored).

Example RTDB rules for development:

```json
{
  "rules": {
    ".read": "auth != null",
    ".write": "auth != null"
  }
}
```

Firebase **Storage is not required**.

## 2. Aiven Postgres + Google Drive library API

See [`backend/README.md`](backend/README.md).

```bash
cd backend
cp -n .env.example .env
# put DATABASE_URL in .env (Aiven)
npm install
npm run setup        # auto: gcloud + Google login + Drive folder + .env + migrate
npm run dev
```

`npm run setup` replaces the old manual Cloud Console / OAuth client steps.  
Sign in once in the browser as **nitinjam036@gmail.com** when it opens.

If it asks for **Google Cloud Terms of Service**, accept them at  
https://console.cloud.google.com/welcome and re-run `npm run setup`.

API listens on `http://localhost:8787` for local dev.

**Hosted API (Render):** `https://jamendo-jam-library-api.onrender.com`  
Health: `GET /health` → `{"ok":true,"service":"jam-library-api",...}`  
Dashboard: [jamendo-jam-library-api](https://dashboard.render.com/web/srv-dcqvtijtqb8s73fu8sfg)  
Source: [github.com/Nitinarya/spotify-jam](https://github.com/Nitinarya/spotify-jam) (`backend/`)

On the **free** plan the service sleeps after idle; the first request may take ~30–60s to wake.

Flow:
1. App uploads a song → API starts a Drive resumable upload into **JamendoJam Songs**
2. File lands in that Gmail Drive folder
3. Metadata is saved in Aiven (`objectKey` = Drive file id)
4. Jam play URL streams from Drive via `GET /v1/library/stream/:fileId`
5. Search in the app also hits `GET /v1/library/search?q=` (Drive folder by name). Host **Play now** writes that stream URL into Firebase RTDB so every room member hears the same track (no custom sockets — Firebase is the jam sync bus).

## 3. Jamendo

1. Register at [Jamendo Developer](https://developer.jamendo.com/v3.0).
2. Create an application and copy the `client_id`.
3. Add to [`local.properties`](local.properties) (gitignored):

```properties
jamendo.client.id=YOUR_REAL_CLIENT_ID
# Phones anywhere (HTTPS) — recommended for real devices + jams:
library.api.base.url=https://jamendo-jam-library-api.onrender.com/
```

- **Production / physical phones:** `https://jamendo-jam-library-api.onrender.com/` (HTTPS, no LAN or Mac backend required)
- Emulator + local API → `http://10.0.2.2:8787/`
- USB debugging → `http://127.0.0.1:8787/` + `adb reverse tcp:8787 tcp:8787`
- Same Wi‑Fi LAN (local only) → `http://YOUR_LAN_IP:8787/` (HTTP; configure `network_security_config.xml` if needed)

## 4. JDK (if building from Cursor)

If you see `jlink executable .../redhat.java.../jre/... does not exist`, set:

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
```

Then: `./gradlew --stop && ./gradlew :app:assembleDebug`

## 5. Run

1. Library API: use Render URL above **or** start locally (`cd backend && npm run dev`).
2. Sync Gradle / run the Android app.
3. Two devices → create/join room (Firebase).
4. **My uploads** → pick audio → syncs to **Google Drive**; Aiven stores Drive file id + play URL.
5. Only **Synced** uploads can be shared in a jam (friends need the cloud stream URL).

## Notes

- Catalog is Jamendo indie / Creative Commons.
- Jam sync uses Firebase `playback` + ExoPlayer on each device.
- Set `PUBLIC_API_BASE_URL` to a host every jam device can reach (LAN IP or ngrok), so synced songs stream from your Drive folder through the API.

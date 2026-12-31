# Jam library API (Google Drive + Aiven)

Hybrid backend for **My uploads**:
- Audio bytes → **Google Drive** folder on your Gmail (`nitinjam036@gmail.com`)
- Metadata → **Aiven Postgres**
- Auth → Firebase Anonymous ID token
- Jam rooms stay on **Firebase RTDB**

## One command (replaces Cloud Console OAuth steps)

```bash
cd backend
cp -n .env.example .env
# put DATABASE_URL in .env
npm install
npm run setup
npm run dev
```

`npm run setup` will:
1. Install `gcloud` if needed
2. Open Google login (use **nitinjam036@gmail.com**)
3. Create a small GCP project + enable Drive API (quota)
4. Write OAuth/refresh token/folder id into `.env`
5. Create **JamendoJam Songs** in Drive
6. Set `PUBLIC_API_BASE_URL` to this Mac’s LAN IP
7. Run DB migrate

### One-time Google Cloud Terms

If setup says **Terms of Service**:
1. Open [Google Cloud welcome](https://console.cloud.google.com/welcome) while signed in as `nitinjam036@gmail.com`
2. Accept the Cloud Terms of Service
3. Re-run `npm run setup`

Fresh login later: `npm run setup:login`

## Android

```properties
library.api.base.url=http://10.0.2.2:8787/
```

Physical phone → use the same LAN IP as `PUBLIC_API_BASE_URL`.

## Firebase Admin

Put `firebase-service-account.json` in `backend/`, or set `DEV_SKIP_AUTH=true` for local smoke tests only.

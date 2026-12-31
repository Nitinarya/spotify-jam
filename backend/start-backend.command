#!/bin/bash
# Double-click this file (or run from Terminal) to keep the library API running.
# Your phone talks to this process on your Mac — it must stay open while syncing/jamming.
cd "$(dirname "$0")"
export PATH="/opt/homebrew/bin:/usr/local/bin:$PATH"
echo "Starting Jam library API on http://0.0.0.0:8787 ..."
echo "Keep this window open. Phone + Mac must be on the same Wi‑Fi."
echo ""
npm run dev

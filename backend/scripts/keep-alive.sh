#!/bin/bash
# Keeps the library API running. Restarts if it exits.
cd "$(dirname "$0")/.."
export PATH="/opt/homebrew/bin:/usr/local/bin:$PATH"
# Don't point Google libs at a missing Firebase SA file.
if [ ! -f ./firebase-service-account.json ]; then
  unset GOOGLE_APPLICATION_CREDENTIALS
fi
while true; do
  echo "$(date '+%H:%M:%S') starting library API..."
  /opt/homebrew/bin/node src/index.js >> /tmp/jam-api.log 2>&1
  code=$?
  echo "$(date '+%H:%M:%S') API exited code=$code — restarting in 1s"
  sleep 1
done

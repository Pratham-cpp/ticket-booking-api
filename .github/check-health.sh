#!/usr/bin/env bash
# Fails if the app at APP_URL cannot reach its database. Keeps trying for a few minutes, because
# a sleeping app needs time to start.
set -euo pipefail

for _ in $(seq 1 "${ATTEMPTS:-15}"); do
  status=$(curl --silent --output /dev/null --write-out '%{http_code}' --max-time 60 "$APP_URL/actuator/health" || true)
  if [ "$status" = 200 ]; then
    echo "Healthy."
    exit 0
  fi
  echo "Not healthy yet (status $status)."
  sleep "${WAIT_SECONDS:-15}"
done

echo "::error::$APP_URL is down. Look at the logs in Render, and at the database in Neon."
exit 1

#!/usr/bin/env bash
# Deploys one image to Render, then waits until that exact version is answering.
# Needs DEPLOY_HOOK (secret), APP_URL, IMAGE and VERSION.
set -euo pipefail

encoded_image=$(jq -rn --arg image "$IMAGE" '$image | @uri')
curl --fail --silent --show-error --max-time 60 --request POST "$DEPLOY_HOOK&imgURL=$encoded_image" > /dev/null
echo "Render accepted the deployment. Waiting for $VERSION"

for _ in $(seq 1 "${ATTEMPTS:-60}"); do
  running=$(curl --fail --silent --max-time 20 "$APP_URL/actuator/info" | jq -r '.app.version' 2> /dev/null || true)
  if [ "$running" = "$VERSION" ]; then
    # The list of events needs the database, so this proves that more than the web server works.
    curl --fail --silent --show-error --max-time 30 "$APP_URL/api/v1/events" > /dev/null
    echo "The new version is running and can read the database."
    exit 0
  fi
  sleep "${WAIT_SECONDS:-15}"
done

echo "::error::The new version did not start in time. Look at the logs in Render."
exit 1

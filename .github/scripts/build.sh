#!/usr/bin/env bash
set -uo pipefail

ATTEMPTS=4
DOWNLOAD_ERRORS='status code: (429|5[0-9]{2})|Could not transfer artifact|Connection (reset|timed out)|Read timed out|Premature end of Content-Length|Remote host terminated'

for attempt in $(seq 1 "$ATTEMPTS"); do
  if mvn -B -ntp -Dmaven.wagon.http.retryHandler.count=5 clean package 2>&1 | tee build.log; then
    exit 0
  fi
  if ! grep -qE "$DOWNLOAD_ERRORS" build.log; then
    echo "Build failed (not a download problem), not retrying."
    exit 1
  fi
  if [ "$attempt" -lt "$ATTEMPTS" ]; then
    delay=$((attempt * ${RETRY_DELAY:-30}))
    echo "Attempt $attempt failed while downloading dependencies. Retrying in ${delay}s."
    sleep "$delay"
  fi
done

echo "Build failed after $ATTEMPTS attempts."
exit 1

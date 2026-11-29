#!/usr/bin/env bash
# Runs Gradle and repeats it only when it failed because a dependency could not be downloaded
# (Maven Central rate limits, timeouts). A real compile error or failing test is not retried.
set -u
attempts=4
for i in $(seq 1 "$attempts"); do
  ./gradlew "$@" 2>&1 | tee /tmp/gradle-out.txt
  rc=${PIPESTATUS[0]}
  [ "$rc" -eq 0 ] && exit 0
  if ! grep -qE "Could not (GET|download|resolve)|Too Many Requests|status code 429|Read timed out|Connection reset|Unable to download|Failed to fetch" /tmp/gradle-out.txt; then
    exit "$rc"
  fi
  [ "$i" -lt "$attempts" ] || break
  wait=$((i * 60))
  echo "::warning::Download failed (attempt $i of $attempts); retrying in ${wait}s"
  sleep "$wait"
done
exit 1

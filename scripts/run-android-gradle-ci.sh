#!/usr/bin/env bash
# Retry the full Gradle command only when Robolectric reports Maven throttling.
set -uo pipefail

log_file="${RUNNER_TEMP:-${TMPDIR:-/tmp}}/dentalpro-gradle-attempt.log"
for attempt in 1 2 3; do
  ./gradlew "$@" 2>&1 | tee "$log_file"
  gradle_status=${PIPESTATUS[0]}
  if [[ "$gradle_status" -eq 0 ]]; then
    exit 0
  fi

  if [[ "$attempt" -eq 3 ]] ||
     ! grep -qiE 'MavenArtifactFetcher|MavenDependencyResolver|android-all-instrumented' "$log_file" ||
     ! grep -qiE 'HTTP.*429|429.*Too Many Requests' "$log_file"; then
    exit "$gradle_status"
  fi
  printf 'Maven throttled a Robolectric download. Retrying Gradle in %d seconds.\n' "$((attempt * 15))"
  sleep "$((attempt * 15))"
done

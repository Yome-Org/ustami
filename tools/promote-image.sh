#!/usr/bin/env bash
set -euo pipefail

path="$(printf '%s' "$GITHUB_REPOSITORY" | tr '[:upper:]' '[:lower:]')-$NAME"
image="ghcr.io/$path"

# GHCR reports a missing reference as a 404 with MANIFEST_UNKNOWN. Other
# failures leave publication unconfirmed, so the caller retries promotion.
manifest_missing() {
  local token response
  token=$(curl -fsS --max-time 10 --user "$GITHUB_ACTOR:$TOKEN" --get \
    --data-urlencode 'service=ghcr.io' --data-urlencode "scope=repository:$path:pull" \
    'https://ghcr.io/token' | jq -er '.token | strings | select(length > 0)') || return 1
  [ -n "$token" ] || return 1
  response=$(curl -sS --max-time 10 --write-out '\n%{http_code}' \
    -H "Authorization: Bearer $token" \
    -H 'Accept: application/vnd.oci.image.index.v1+json, application/vnd.oci.image.manifest.v1+json, application/vnd.docker.distribution.manifest.list.v2+json, application/vnd.docker.distribution.manifest.v2+json' \
    "https://ghcr.io/v2/$path/manifests/$1") || return 1
  [ "${response##*$'\n'}" = 404 ] &&
    jq -e 'any(.errors[]?; .code == "MANIFEST_UNKNOWN")' <<<"${response%$'\n'*}" > /dev/null
}

printf '%s\n' "$TOKEN" | docker login ghcr.io --username "$GITHUB_ACTOR" --password-stdin
for attempt in 1 2 3 4; do
  # Read the head again on every attempt because master may move during a pause.
  head=$(gh api "repos/$GITHUB_REPOSITORY/commits/master" --jq .sha) || head=
  if [ -n "$head" ]; then
    if docker buildx imagetools create --tag "$image:latest" "$image:$head"; then
      echo "latest is $image:$head"
      exit 0
    fi
    if [ "$head" != "$GITHUB_SHA" ] && manifest_missing "$head"; then
      echo "::notice::$image:$head is not published yet, the run of that commit will move latest"
      exit 0
    fi
  fi
  echo "::warning::Could not move latest of $image, attempt $attempt of 4"
  if [ "$attempt" -lt 4 ]; then sleep $((attempt * 20)); fi
done
exit 1

#!/bin/sh
# Runs the admin screenshot comparison in the Playwright image that CI uses, so the references match.
# Pass Playwright arguments through, for example --update-snapshots=all.
# Keep the image in step with @playwright/test in package-lock.json and with the admin-visual job.
set -eu
image=mcr.microsoft.com/playwright:v1.66.1-noble@sha256:6e51ecafc37cbc4a35e851b5610767561f89e7f0de7d2e91032b74a24f854199
cd "$(dirname "$0")/.."
# Prepare the mount points as the host user before Docker attaches the anonymous volumes.
mkdir -p node_modules dist
exec docker run --rm --platform linux/amd64 --ipc=host \
  -v "$PWD":/work -v /work/node_modules -v /work/dist -w /work \
  -e VISUAL_UID="$(id -u)" -e VISUAL_GID="$(id -g)" \
  "$image" sh -c '
    set -eu
    runtime=$(mktemp -d)
    chown "$VISUAL_UID:$VISUAL_GID" node_modules dist "$runtime"
    export npm_config_cache="$runtime/npm" XDG_CACHE_HOME="$runtime/cache" XDG_CONFIG_HOME="$runtime/config"
    exec setpriv --reuid="$VISUAL_UID" --regid="$VISUAL_GID" --clear-groups --no-new-privs "$@"
  ' visual sh -c 'npm ci --no-audit --no-fund && npm run build && npx playwright test "$@"' visual "$@"

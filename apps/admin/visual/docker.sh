#!/bin/sh
# Runs the admin screenshot comparison in the Playwright image that CI uses, so the references match.
# Pass Playwright arguments through, for example --update-snapshots=all.
# Keep the image in step with @playwright/test in package-lock.json and with the admin-visual job.
set -eu
image=mcr.microsoft.com/playwright:v1.66.1-noble@sha256:6e51ecafc37cbc4a35e851b5610767561f89e7f0de7d2e91032b74a24f854199
cd "$(dirname "$0")/.."
# node_modules and dist stay in anonymous volumes, so the host's own installation is untouched.
# The container runs as root; at the end every file it wrote outside the volumes goes back to the host user,
# including reports in a custom --output folder.
exec docker run --rm --platform linux/amd64 --ipc=host \
  -v "$PWD":/work -v /work/node_modules -v /work/dist -w /work \
  -e OWNER="$(id -u):$(id -g)" \
  "$image" sh -c '
    status=0
    { npm ci --no-audit --no-fund && npm run build && npx playwright test "$@"; } || status=$?
    find . \( -path ./node_modules -o -path ./dist \) -prune -o -user 0 -exec chown "$OWNER" {} + 2>/dev/null || true
    exit $status' visual "$@"

# ADR 0021. Recordings and images on GitHub

**Status: accepted. The recordings are published in the `media-1` release, the images in the GitHub Container Registry.** Refines [ADR 0007](0007-exam-content.md): texts and keys stay in Git, audio is stored separately. Extends [ADR 0010](0010-pilot-infrastructure-and-data-lifecycle.md) with the delivery of the server.

One Hören set takes 5–6 MB. A hundred sets would add half a gigabyte to every clone, and Git keeps all earlier versions too. An open project would rather not pay for storage.

## What is where

| What | Where | GitHub's terms as of December 2026 |
| --- | --- | --- |
| Hören recordings | Files of the releases `media-1`, `media-2`… | Up to 1000 files per release, each under 2 GiB. Total size and traffic are unlimited. [Documentation](https://docs.github.com/en/repositories/releasing-projects-on-github/about-releases) |
| API and admin images | GitHub Container Registry | Public packages are free. GitHub promises a month's notice before changing the terms for images. [Documentation](https://docs.github.com/en/billing/concepts/product-billing/github-packages) |
| Texts, keys, transcripts, the manifest | Git | |

Options considered: Git LFS gives 10 GiB of traffic a month, after which downloads stop for everyone, CI included. A GitHub Pages site is limited to 1 GB with a soft limit of 100 GB of traffic. [LFS](https://docs.github.com/en/billing/concepts/product-billing/git-lfs), [Pages](https://docs.github.com/en/pages/getting-started-with-github-pages/github-pages-limits)

## Recordings

- `audio/media.json` lists the recordings of an exam: SHA-256, size, release, speakers, licence and source. The file in the release is named by its hash, so a new edition does not overwrite the earlier one, and an old commit finds its recordings.
- `node tools/media.mjs fetch` downloads what is missing and checks the hash. Developers, CI and the image build run it. It downloads the public release links without signing in, and falls back to the signed-in GitHub CLI when a link answers 404. `add` updates the manifest, `publish` uploads new files to the release through the GitHub CLI. Anyone who can write to the repository may publish.
- The release is storage for the build. Learners get recordings from our API: the server archives them in PostgreSQL and serves them by hash, as described in ADR 0012. Learner traffic therefore never goes to GitHub, and a GitHub outage does not interrupt Hören.
- Recordings that reached Git before this decision stay in the history, about 13 MB.

## Images

- `apps/api/Dockerfile` includes tasks and recordings, `apps/admin/Dockerfile` the built SSR. Base images are pinned by digest, the processes run without root.
- CI publishes `ghcr.io/<owner>/<repository>-api` and `-admin` tagged with the commit, once the server checks of the main branch pass: `quality`, `integration` and `admin-visual`. The images contain no mobile code, so they do not wait for iOS and Android: a queue for macOS runners must not hold back a server fix. An image can therefore exist for a commit whose mobile build is broken. `Quality gate` still requires all five checks, in PRs and on the main branch. A separate job moves `latest` to the image of the current head. Each image has its own queue with up to 100 pending jobs. Promotion still runs after a failed image build so the other image can advance. If the builds were skipped, promotion is skipped too. A confirmed missing manifest for a newer head leaves promotion to that head's run. Registry or network errors are retried. We deploy by commit tag. Only the two publishing jobs have `packages: write`.
- Both packages are public: `docker pull ghcr.io/yome-org/ustami-api:latest` works without signing in. A package linked to the repository inherits its access roles but not its visibility. A new package starts private and is made public once in its settings, after which it cannot become private again. The job warns when an image cannot be pulled without signing in.
- Publishing tolerates short outages of the services it depends on. The two images build independently, so a failure of one does not cancel the other. Gradle retries Maven Central answers 408, 429 and 5xx with a growing pause, set in `gradle.properties` of the API and the Android app. CI caches Gradle dependencies and wrapper distributions under separate keys for each app. The distribution key depends on that app's wrapper properties, so changes to its build scripts keep the distribution cached. The job retries a refused push to the registry. If an image still fails, re-run only the failed jobs of that run. Each commit of the main branch has its own run, so the re-run does not cancel a newer one.
- The API image listens on an external address, so it does not start without an explicit `USTAMI_PUBLISHED_CONTENT_ONLY`. The images contain no secrets.

## New recordings

A new exam or edition first needs `node tools/media.mjs publish` from a computer that has the recordings. Until then, checks that need them fail in CI.

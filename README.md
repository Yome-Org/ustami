# Ustami

A free and open trainer for the written part of telc Deutsch B1, for iOS and Android.

- **Mock exam** with Lesen, Sprachbausteine, Hören and Schreiben, a timer and an explanation for every answer. Each one is built from tasks you have not seen yet.
- **As many letters as you like.** AI shows mistakes with quotes, the app suggests a drill, and the next letter checks the same skill.
- **Short practice on your level.** Ten questions from A1 to C2, with a level for each skill, on one skill, on several or on your own mistakes, with an explanation after every answer.
- **A sound check before Hören.** Recordings download in advance, and the timer waits until you have heard a sample.
- **Handwritten letters.** Take a photo of the page and correct the recognised text.
- **English, German, Russian and Ukrainian.** The interface, the explanations and the feedback follow the language of your phone.
- **Your progress at a glance.** A bar for every part of the exam and every skill, the estimated points, and one history of mock results and mistakes. A whole section or one of its parts can be practised.
- **A profile is optional.** Practise as a guest, or sign in with a code from an email to open your history on another device. There is no password, and you can delete any attempt, the whole history or the profile in the app. [Privacy policy](PRIVACY.md)

Ustami is an independent project. It is not affiliated with or endorsed by telc gGmbH. The tasks were written for the project and are not official.

The project is getting ready for a closed pilot. No teacher has reviewed the tasks yet, so help from teachers is especially welcome: [how to contribute](CONTRIBUTING.md), [task format](content/README.md), [architecture decisions](docs/adr/README.md).

## Run it locally

You need JDK 21, Node.js 24 LTS and Docker Compose. iOS also needs Xcode and XcodeGen, Android needs SDK 36.

The Hören recordings are stored in GitHub releases, not in Git. Download them once from the repository root, the API does not start without them:

```bash
node tools/media.mjs fetch
```

In the first terminal:

```bash
docker compose up -d db
export USTAMI_OWNER_TOKEN=local-owner
export USTAMI_AGENT_TOKEN=local-agent
cd apps/api
./gradlew bootRun
```

In the second terminal:

```bash
export USTAMI_OWNER_TOKEN=local-owner
cd apps/admin
npm ci
npm run dev
```

The admin panel is at [localhost:8092](http://127.0.0.1:8092). Sign in with the local owner key from the example. The Android emulator reaches the API at `http://10.0.2.2:8091`, the iOS simulator at `http://127.0.0.1:8091`. These are the addresses of debug builds. Release builds use `https://api.ustami.org`. The build fixes the address before installation. Use HTTPS on a physical device. See [apps/ios/AppStore.md](apps/ios/AppStore.md) for TestFlight uploads and the App Store listing, and [apps/android/GooglePlay.md](apps/android/GooglePlay.md) for Google Play. Kotlin binds to a local address by default. Set `USTAMI_BIND` to use another address. For an external environment use HTTPS, your own secrets and `USTAMI_HTTPS=1` for Express.

```bash
(cd apps/ios && xcodegen generate && open Ustami.xcodeproj)
(cd apps/android && ./gradlew :app:assembleDebug)
USTAMI_AGENT_TOKEN=local-agent node tools/analytics.mjs json
```

To build against another server, replace `https://staging.example.org` in the commands below. Give `USTAMI_API_URL` to `xcodebuild` as a build-setting argument. An exported environment variable leaves the default address in the app.

```bash
(cd apps/ios && xcodegen generate && xcodebuild -project Ustami.xcodeproj -scheme Ustami \
  -configuration Debug -destination 'generic/platform=iOS Simulator' \
  USTAMI_API_URL=https://staging.example.org build)
(cd apps/android && ./gradlew :app:assembleDebug -PustamiApi=https://staging.example.org)
```

To run Android locally on Apple Silicon, use a recent Android Emulator and an AVD with the image `system-images;android-35;default;arm64-v8a`. On Intel and other x86-64 hosts choose an image for the host architecture. Start the Kotlin API on loopback and install the debug APK on the emulator. For a phone connected by USB, run `adb reverse tcp:8091 tcp:8091` and build the debug APK with `-PustamiApi=http://127.0.0.1:8091`. [Android Emulator networking](https://developer.android.com/studio/run/emulator-networking-address), [hardware acceleration](https://developer.android.com/studio/run/emulator-acceleration)

```bash
sdkmanager 'emulator' 'platform-tools' 'system-images;android-35;default;arm64-v8a'
avdmanager create avd -n Ustami_API_35 -k 'system-images;android-35;default;arm64-v8a' -d pixel_7
emulator -avd Ustami_API_35
# After the emulator has booted and the API is running
adb install -r apps/android/app/build/outputs/apk/debug/app-debug.apk
```

The CLI accepts `json` and `csv`, and optionally `USTAMI_FROM` and `USTAMI_TO` as YYYY-MM-DD. The start is included, the end is excluded, dates are in UTC.

### OpenAI API key

Letter feedback and photo recognition use the OpenAI Responses API.

1. In your OpenAI API project, create a service account under **Members → + Service account**. [OpenAI project setup](https://help.openai.com/en/articles/9186755-managing-projects-in-the-api-platform)
2. Under **API Keys**, edit the generated key and select **Restricted**. Set **Responses API** to **Write** (`api.responses.write`) and leave all other permissions at **None**.
3. Set `OPENAI_API_KEY` in the Kotlin backend's environment and restart the API. For a local run, export the variable in the shell where you run `./gradlew bootRun`.

### Sign-in emails

Signing in sends a code through [Resend](https://resend.com). Verify your domain there, create an API key that can only send emails (`sending_access`) and set `RESEND_API_KEY` and `USTAMI_MAIL_FROM`, for example `Ustami <login@example.org>`. Without them the app works for guests, and signing in reports that the email could not be sent. The form for problem reports also needs `USTAMI_SUPPORT_EMAIL`, the address that receives them. The admin panel shows the templates at `/admin/emails`.

### Backend configuration

| API variable | Purpose |
| --- | --- |
| `OPENAI_API_KEY` | Turns on letter feedback, photo recognition and phrase cards |
| `USTAMI_AI_MODEL`, `USTAMI_AI_ENDPOINT` | Override the default model (`gpt-6-luna`) or use a test server. Another model also needs `USTAMI_AI_TARIFF_ID`, `USTAMI_AI_TARIFF_INPUT` and `USTAMI_AI_TARIFF_OUTPUT` in microdollars per million tokens |
| `USTAMI_AI_DAILYBUDGETMICROS`, `USTAMI_AI_LEARNERDAILYCALLS` | The shared daily budget, 500000 microdollars by default, and the number of AI calls per learner, 20 by default |
| `USTAMI_AI_PHRASEBUDGETMICROS`, `USTAMI_AI_LEARNERDAILYPHRASECALLS` | The share of the daily budget for phrase cards, 200000 microdollars by default, and the number of card requests per learner, 30 by default |
| `USTAMI_SPEECH_CREDENTIALS` | Turns on the recordings of phrase cards, without them the device reads the cards: the JSON key of a Google Cloud service account with access to Text-to-Speech, in base64 on one line |
| `USTAMI_SPEECH_VOICES`, `USTAMI_SPEECH_MONTHLYCHARACTERS`, `USTAMI_SPEECH_ENDPOINT` | The full names of the voices separated by commas, such as `de-DE-Chirp3-HD-Aoede,de-DE-Chirp3-HD-Charon`, by default the eight from [ADR 0026](docs/adr/0026-my-phrases.md#voice), the monthly limit of 500000 characters and another endpoint |
| `USTAMI_ANKI_PACKAGEBYTES`, `USTAMI_ANKI_MEDIABYTES` | The size of an imported Anki package and of all imported media of one learner, 209715200 bytes each by default. A proxy in front of the API has to accept bodies of this size on `/api/imports` and wait a few minutes for the answer. Packages are unpacked in the temporary folder of the server |
| `RESEND_API_KEY`, `USTAMI_MAIL_FROM` | Turn on sign-in by email code |
| `USTAMI_SUPPORT_EMAIL`, `USTAMI_MAIL_DAILYREPORTS` | The address that receives problem reports from the apps, and how many of the daily emails they may use, 30 by default. The [deployment configuration](deploy/compose.yml) has the address of this project |
| `USTAMI_MAIL_DAILYLIMIT`, `USTAMI_MAIL_ENDPOINT` | The number of emails a day in UTC, 100 by default, and a test server instead of Resend |
| `USTAMI_TELEGRAM_TOKEN`, `USTAMI_TELEGRAM_CHAT`, `USTAMI_ENVIRONMENT` | Notifications to the owner when the budget is used up or emails fail |
| `USTAMI_FORWARDED=native`, `USTAMI_PROXIES` | The learner's address from the headers of your own proxy. For the admin panel behind a proxy set `ADMIN_TRUST_PROXY` |
| `DATABASE_URL`, `DATABASE_USER`, `DATABASE_PASSWORD` | The PostgreSQL connection |
| `USTAMI_PUBLISHED_CONTENT_ONLY` | `true` for a public environment: only content with an accepted review receipt is served. If the API is reachable from outside (`USTAMI_BIND` or `USTAMI_FORWARDED`), the value must be set explicitly, otherwise the server does not start. `false` suits a closed test server with drafts |

[AI.md](AI.md) describes the scenarios, when OpenAI is called, the letter cycle and plans for Sprechen and personal recommendations.

In Schreiben you can type on the phone or recognise a handwritten page from the camera or gallery. After consent, "Recognise text" sends the photo to OpenAI through the Kotlin API. The learner can then insert, compare and correct the text before submitting it. When feedback is unavailable, the letter and the results of the other parts stay saved.

`node tools/analytics.mjs catalog` lists the metrics that are connected. An example query is `node tools/analytics.mjs query learning_cycle_completion_7d`. The full catalog in `analytics/metrics.json` also includes planned metrics.

## Images

CI publishes the API, admin and website images to the GitHub Container Registry after the checks of the main branch: `ghcr.io/yome-org/ustami-api`, `ghcr.io/yome-org/ustami-admin` and `ghcr.io/yome-org/ustami-website`, tagged with the commit and `latest`. To build them locally:

```bash
docker build -f apps/api/Dockerfile -t ustami-api .
```

```bash
docker build -t ustami-admin apps/admin
```

```bash
docker build -f apps/website/Dockerfile -t ustami-website .
```

The API image needs `DATABASE_*`, the owner and agent keys and an explicit `USTAMI_PUBLISHED_CONTENT_ONLY`. The admin image needs `USTAMI_OWNER_TOKEN` and `USTAMI_API`. The [website](apps/website/README.md) needs no settings. [Where recordings and images are stored](docs/adr/0021-media-and-images-on-github.md)

## Deploy with Docker Compose

The [deployment configuration](deploy/compose.yml) runs the API, the admin panel and the website on a Linux host with Docker Compose. It pulls the published `linux/amd64` images by commit SHA and sets `JAVA_TOOL_OPTIONS=-Xmx768m` for the Kotlin API.

1. Create a private `deploy/.env` from [the example](deploy/.env.example). Set `USTAMI_IMAGE_TAG` to a commit SHA published for all three images and supply the deployment credentials. Set `DATABASE_URL` to the external PostgreSQL JDBC URL with TLS configured for that server. Supply `OPENAI_API_KEY` to enable letter feedback and photo recognition, `RESEND_API_KEY` and `USTAMI_MAIL_FROM` to enable sign-in.
2. Apply the release's [Flyway migrations](apps/api/src/main/resources/db/migration) with the migration role before starting the API. The pilot API uses the application role and starts with Flyway disabled.
3. Configure an HTTPS reverse proxy on the same host to send the API, admin and website hostnames to `127.0.0.1:8091`, `127.0.0.1:8092` and `127.0.0.1:8093`, respectively. Compress the answers there and redirect `www` to the main domain. Have the proxy overwrite `X-Forwarded-For` and `X-Forwarded-Proto` with the client address and request scheme. All services listen on loopback. Delete the logs of the proxy and the containers after 30 days at most, as the [privacy policy](PRIVACY.md) promises.
4. From the repository root, validate the configuration and start the services.

   ```bash
   docker compose --env-file deploy/.env -f deploy/compose.yml config --quiet
   docker compose --env-file deploy/.env -f deploy/compose.yml up -d
   curl --fail --retry 30 --retry-connrefused --retry-delay 2 http://127.0.0.1:8091/health
   ```

## Checks

```bash
node tools/validate-content.mjs
node --test tests/repository.test.mjs
(cd apps/api && ./gradlew test)
(cd apps/admin && npm run visual)
(cd apps/website && npm run types && npm run build && npm test)
(cd apps/android && ./gradlew :app:lintDebug :app:verifyRoborazziDebug)
(cd apps/ios && xcodebuild -project Ustami.xcodeproj -scheme Ustami -destination 'platform=iOS Simulator,name=iPhone 17' test)
```

The API tests need a running Docker and start their own database. The admin references are recorded on Linux, in the Playwright image that CI uses, so they do not depend on the computer. `npm run visual` runs the comparison in that image with Docker, and `npm run visual -- --update-snapshots=all` re-records the references. When you update `@playwright/test`, update the image in `visual/docker.sh` and in the `admin-visual` job too.

The end-to-end check adds synthetic attempts to a running local API:

```bash
USTAMI_OWNER_TOKEN=local-owner USTAMI_AGENT_TOKEN=local-agent node --test tests/smoke.mjs
```

To check feedback as well, run `OPENAI_API_KEY=fixture node tests/fixtures/feedback-provider.mjs` and start the API with `OPENAI_API_KEY=fixture` and `USTAMI_AI_ENDPOINT=http://127.0.0.1:8098/v1/responses`. Add `USTAMI_EXPECT_FIXTURE=1` to the check. CI uses the same fixture and needs no OpenAI secret. At the end the check deliberately uses up the admin sign-in attempts from this address, and restarting the admin panel lifts the limit.

[TESTING.md](TESTING.md) describes the scope and budget of the tests, [MVP.md](MVP.md) the overall plan, [ANALYTICS.md](ANALYTICS.md) the metrics.

`content/telc-b1` contains twenty checked tasks for each of the eight types and twenty letter topics. That is enough for twenty written mocks without repeats. The tasks have the `validated` status and are served in the public mode. Real people speak the Hören texts, a synthetic narrator reads the instructions. [How the pool was checked](content/PLAN.md), [Hören sources and timing](content/telc-b1/audio/SOURCES.md)

## Licences

The server, admin panel and tools are under [AGPL-3.0](LICENSE), the apps under [MPL-2.0](apps/ios/LICENSE), tasks and audio under [CC BY-SA 4.0](content/LICENSE). Report vulnerabilities as described in [SECURITY.md](SECURITY.md).

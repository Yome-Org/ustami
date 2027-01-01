# Ustami website

The public site of the app at `https://ustami.org`: the home page, the exam, one page for every section with a task to try, grammar practice and phrase cards with something to answer, support, the request to delete a profile and the privacy policy. English is at the root, other languages at `/de`, `/ru` and `/uk`. [Why it is built this way](../../docs/adr/0027-public-website.md)

```bash
npm ci
npm run dev
```

The site is at [localhost:8093](http://127.0.0.1:8093). `npm run build` and `npm start` run the production version, `npm test` checks a built one.

| Place | Content |
| --- | --- |
| `src/locales/<language>.json` | All texts. A phrase between asterisks is German, `\n` starts a new line |
| `src/site.ts` | Pages, addresses and the links to the stores. A store without a link is shown as coming soon |
| `src/glyph.ts` | The 3D letter of the home page. Without WebGL the page shows the same letter as a drawing |
| `content.ts` | Exam figures, tasks and exercises from `content/telc-b1`, the policy from `PRIVACY.md`. When a chosen task is missing, a draft or retired, the first published one of its type takes its place. The grammar page shows one exercise with a choice for every skill and level, the first one unless `shown` names another |
| `src/screens` | Screenshots made by the tools below |

`USTAMI_MEDIA` is the server with the recordings, `https://api.ustami.org` by default. `WEBSITE_HOST` and `WEBSITE_PORT` set the address to listen on.

## Screenshots

`screens/server.mjs` answers like the API with real tasks and an invented learner, so the pictures are the same every time and call no AI model. Recordings come from `node tools/media.mjs fetch`. All commands run in this folder.

```bash
node screens/server.mjs
```

iOS and iPadOS, with a build that uses this server:

```bash
(cd screens && xcodegen)
TEST_RUNNER_SCREENS_OUT=/tmp/screens TEST_RUNNER_SCREENS_STRINGS=$PWD/../ios/Ustami/Localizable.xcstrings xcodebuild -project screens/UstamiScreens.xcodeproj -scheme UstamiScreens -destination 'platform=iOS Simulator,name=iPhone 17 Pro' USTAMI_API_URL=http://127.0.0.1:8095 test
```

`TEST_RUNNER_SCREENS_LANGUAGES=de,ru` and `TEST_RUNNER_SCREENS_ONLY=home,lesen` take a part. Use iPad Pro 13-inch for the tablet. It is held in landscape; `TEST_RUNNER_SCREENS_PORTRAIT=1` turns it upright for the [App Store](../ios/AppStore.md#screenshots). Android needs a debug build for the same server on an emulator. The script clears the data of the app before every picture, so it refuses real phones. With several emulators, name yours in `ANDROID_SERIAL`:

```bash
ADB=~/Library/Android/sdk/platform-tools/adb node screens/android.mjs /tmp/screens
```

Then make the pictures of the site and, with the site running, the ones for shared links:

```bash
node screens/images.mjs /tmp/screens
node screens/share.mjs
```

A screenshot that is missing in a language is shown in English.

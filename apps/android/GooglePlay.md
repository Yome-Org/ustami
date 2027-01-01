# Google Play

This file keeps the steps to test and upload the Android app and the answers for Play Console. Texts shared with iOS are in [AppStore.md](../ios/AppStore.md). Change this file together with the app: a new data flow changes the Data safety answers here, the privacy answers there and [PRIVACY.md](../../PRIVACY.md).

Nothing has been uploaded yet.

## Before the first upload

- A Play Console account of the organisation named under [Publisher](../ios/AppStore.md#publisher). An organisation needs its D-U-N-S Number, a website and a phone number that Google verifies. [Required information](https://support.google.com/googleplay/android-developer/answer/13628312)
- A decision on the package name. It is `org.ustami.android` now, while the iOS app is `org.ustami.app`. Google Play fixes it with the first uploaded file, and it cannot be changed or used again. To change it, edit `applicationId` in [build.gradle.kts](app/build.gradle.kts) and the name in the [screenshot tool](../website/screens/android.mjs). The tool also has to start the activity by its full name then, `org.ustami.android.MainActivity`, because the code keeps its package.
- An upload key, see [below](#upload-key).
- The pilot API online at `https://api.ustami.org`. A release build uses this address, and learners cannot change it.

## Try it on a phone first

This needs no account and no key. Connect a phone with USB debugging and run from `apps/android`:

```bash
./gradlew :app:installDebug -PustamiApi=https://api.ustami.org
```

The app works with the real pilot server, so letters, photos and phrases spend the AI budget. Delete the history in **Settings** afterwards.

Check what the emulator and the automated tests do not show:

- a complete Modelltest, with Hören through the speaker and over Bluetooth, with a locked screen and during a call;
- a lost network while answering and while submitting, and a restart of the app in the middle of a section;
- a photographed letter and its feedback;
- phrase cards with sound, and an export shared with another app;
- a code from an email, and the same history on a second device.

A debug build and a build from Google Play are signed with different keys. Uninstall one before installing the other. This removes drafts and the access to a guest history.

## Upload key

Google Play signs the app that learners install with a key that Google keeps. The upload key only proves who sent the file. [Play App Signing](https://support.google.com/googleplay/android-developer/answer/9842756)

Create it once, outside the repository. `keytool` asks for the password and for the name of the organisation:

```bash
keytool -genkeypair -keystore ~/ustami-upload.jks -storetype PKCS12 -alias upload -keyalg RSA -keysize 4096 -validity 10000
```

The alias has to be `upload`. Keep the file and the password in the password manager of the publisher. A lost or leaked upload key can be reset in Play Console.

## Build and upload

Run from `apps/android`. Every upload needs a build number higher than the last one. The version is `versionName` in [build.gradle.kts](app/build.gradle.kts), the same as on iOS.

Set the build number, then build the bundle and check its signature. The block asks for the password of the upload key. The brackets keep the password out of the rest of the terminal session, and it is not written to a file or to the history of the shell:

```bash
BUILD_NUMBER=…
(
  printf 'Password of the upload key: '
  read -rs ORG_GRADLE_PROJECT_ustamiUploadPassword && echo && export ORG_GRADLE_PROJECT_ustamiUploadPassword &&
    ./gradlew :app:bundleRelease -PustamiBuild="${BUILD_NUMBER:?}" -PustamiUploadKey="$HOME/ustami-upload.jks" &&
    jarsigner -verify app/build/outputs/bundle/release/app-release.aab
)
```

Look for the line `jar verified.` in the output. Warnings follow it, so it is not the last one. A failed build leaves the bundle of an earlier build in the folder, so the signature is checked only after a successful one. If the build fails, upload nothing. Without the key the build succeeds too, but the bundle is unsigned and Google Play refuses it. A warning about a self-signed certificate is expected.

Upload `app/build/outputs/bundle/release/app-release.aab` in Play Console.

## Internal testing

An internal test takes up to 100 testers and can start before the listing and the declarations are complete. [Set up a test](https://support.google.com/googleplay/android-developer/answer/9845334)

1. Create the app: name `Ustami`, package name as decided, default language English (United Kingdom), app, free. Accept the declarations and Play App Signing.
2. Under **Testing → Internal testing** create a list of testers with the addresses of their Google accounts. The addresses stay in Play Console, not in this repository.
3. Create a release, upload the bundle and add the release notes.
4. Name `support@yome.network` for feedback and send the testers the link from the **Testers** tab. The first link can take a few hours to work, later builds arrive within minutes.

Release notes:

> This pilot build has the full mock, single sections, AI feedback on letters and phrase cards. Take the whole Modelltest or one section. Check that Hören plays only as often as allowed, that a draft survives closing the app, and that feedback on a letter arrives within a minute. Report anything confusing in the tasks or the feedback.

## Before a closed test or the release

Everything below is needed then, not for an internal test.

Still missing:

- **Access to a test profile for the reviewers.** Google asks for sign-in details that can be used again, work at any time and from any place and need no one-time code. Ustami signs in only with a code from an email, which is valid for 15 minutes, and has no other way yet. [Requirements](https://support.google.com/googleplay/android-developer/answer/15748846)
- **A feature graphic**, 1024 × 500 pixels, JPEG or PNG without transparency.
- **Screenshots** for tablets. The tool below takes only phones.

The rule of 12 testers for 14 days applies to personal accounts created after 13 November 2023. [Testing requirements](https://support.google.com/googleplay/android-developer/answer/14151465)

### Listing

| Field | Value |
| --- | --- |
| Name, up to 30 characters | Ustami |
| Short description, up to 80 characters | Mock tests, letter feedback and phrase cards for the written German B1 exam |
| Full description, up to 4000 characters | The [description for the App Store](../ios/AppStore.md#listing), `description.txt` of each language |
| Category | Education |
| Languages | English (United Kingdom, default), German, Russian, Ukrainian |
| Countries | Germany for the pilot |
| Website, privacy policy | `https://ustami.org`, `https://ustami.org/privacy` |
| Email | `support@yome.network` |
| Icon | [icon-512.png](store/icon-512.png), a 32-bit PNG with an alpha channel, made by the [icon script](../ios/tools/app-icon.swift) |

### Screenshots

Google Play takes two to eight for phones, and the longer side may be at most 2.3 times the shorter one. The Pixel 7 profile of the [README](../../README.md#run-it-locally) fits with 1080 × 2400. [Preview assets](https://support.google.com/googleplay/android-developer/answer/9866151)

Build the app for the screenshot server with `-PustamiApi=http://10.0.2.2:8095`, install it on the emulator and run the [screenshot tool of the website](../website/README.md#screenshots). Convert the pictures to JPEG, because Google Play takes no transparency:

```bash
for file in /tmp/screens/android-*.png; do sips -s format jpeg "$file" --out "${file%.png}.jpg"; done
```

### App content

| Declaration | Answer |
| --- | --- |
| Ads | No |
| Sign-in details | Part of the app needs signing in, see [below](#sign-in-details) |
| Target audience | 13 and older, for the reasons under [Age rating](../ios/AppStore.md#age-rating) |
| Content rating | References to alcohol and tobacco in some reading texts and recordings. No violence, sexual content, gambling or chat between users |
| Sensitive permissions | None. The app asks only for internet access |

### Sign-in details

Play Console takes the instructions in English. Describe two ways:

1. **As a guest.** Tap **Continue without a profile** on the first screen. The mock, every section, feedback on letters, phrases and the history on this device work without signing in. The steps are in the notes under [Review information](../ios/AppStore.md#review-information).
2. **With a test profile.** Opening the same history on another device, signing out, signing out other devices and deleting the profile work only with one. Give the reviewers access to a profile with invented data and name the steps in **Settings**.

The second way is [still missing](#before-a-closed-test-or-the-release). Enter the access only in Play Console, not in this repository.

### Data safety

The answers follow [App privacy](../ios/AppStore.md#app-privacy) with the data types of Google. Check them against the form when you fill it in. Data is encrypted in transit, and learners can delete it. Nothing is shared in the sense of the form, as long as OpenAI, Google Cloud and Resend process the data only on behalf of the publisher. [Definitions](https://support.google.com/googleplay/android-developer/answer/10787469)

The link for requesting the deletion of an account is `https://ustami.org/delete-profile`. It needs no app: the request goes by email. Check that the page is online before you submit the form. [Requirements](https://support.google.com/googleplay/android-developer/answer/13327111)

| Data type | Optional | Purposes | What it is |
| --- | --- | --- | --- |
| Email address | Yes | App functionality, account management | The address of a profile, or one left in a problem report |
| User IDs | No | App functionality, analytics | The random learner identifier |
| Other user-generated content | No | App functionality | Answers, letters, phrases with their cards and problem reports. A report also names the app version, device model, system and app language |
| Photos | Yes | App functionality | Photos of handwritten letters, recognised by OpenAI and not saved on the server. Pictures from imported Anki decks, saved on the server |
| Videos | Yes | App functionality | Only if an imported Anki deck contains one: the server saves every media file that a card names |
| Other audio files | Yes | App functionality | Sounds from imported Anki decks, saved on the server |
| Files and docs | Yes | App functionality | Anki packages that a learner imports. The package itself is deleted after the import |
| App interactions | No | App functionality, analytics | When attempts were started, submitted and opened and when cards were answered |

The media of an import is kept together. A file stays until the learner deletes the last card of that import, all history or the profile, even if the card that showed it is deleted earlier.

The server counts requests by network address to protect itself and does not derive a location from it.

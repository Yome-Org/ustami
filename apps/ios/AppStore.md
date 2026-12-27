# App Store and TestFlight

This file keeps the listing texts, the answers given in App Store Connect and the steps to upload a build. Change it together with the app: a new data flow changes the privacy answers here, in [PrivacyInfo.xcprivacy](Ustami/PrivacyInfo.xcprivacy) and in [PRIVACY.md](../../PRIVACY.md).

Values in angle brackets are not decided yet.

## Before the first upload

- An Apple Developer team enrolled as an organisation, see [Publisher](#publisher), the App ID `org.ustami.app` and an app record in App Store Connect.
- A verified sending domain in Resend and its key on the pilot API, otherwise signing in and reporting a problem fail.
- The pilot API online at `https://api.ustami.org`. A release build uses this address, and learners cannot change it.
- [PRIVACY.md](../../PRIVACY.md) names the operator, a privacy contact and the retention periods. Its address is the privacy policy URL below.
- The mailbox `support@yome.network` receives email. The form Report a problem and TestFlight send reports there.

Internal TestFlight testers need only a build. External testers and the App Store also need the listing, the privacy answers and the review information below, and the API must be online during review.

## Publisher

The app is published by a legal entity, not by a private person. [Enrolling as an organisation](https://developer.apple.com/help/account/membership/program-enrollment/) needs its registered name, a D-U-N-S Number and a working website on its own domain. A brand name is not accepted as the entity name.

The person who enrols must have the legal authority to bind the organisation to agreements: the owner or founder, an executive, a senior project lead, or an employee given this authority by a senior employee. Anyone but the owner or founder also names a reference who can confirm the authority. The person needs a work email address on the domain of the organisation.

These details become public:

| Where | What | Value |
| --- | --- | --- |
| Seller on the product page | Registered name, taken from the membership | Yome Network UG (haftungsbeschränkt) |
| Copyright | Year and registered name | 2026 Yome Network UG (haftungsbeschränkt) |
| Support URL | A page with real contact details | [SUPPORT.md](../../SUPPORT.md) |
| Privacy policy | Operator, postal address, privacy contact | Yome Network UG (haftungsbeschränkt), Kolonnenstraße 8, 10827 Berlin, Germany, `info@yome.network` |
| Product page in the EU, for a trader | Address from the D-U-N-S record, phone and email | Kolonnenstraße 8, 10827 Berlin, Germany, `info@yome.network`. The phone is entered only in App Store Connect |

The operator decides whether it is a trader under the Digital Services Act and declares it in App Store Connect under Business. Apple verifies the contact details before publishing them, so prepare a phone number and an email address that may be public. [Trader requirements](https://developer.apple.com/help/app-store-connect/manage-compliance-information/manage-european-union-digital-services-act-trader-requirements/)

The D-U-N-S Number is entered when the organisation enrols in the Apple Developer Program. App Store Connect then fills in the address linked to it for the trader status, and the phone and email are entered there separately. The number, the phone and the names of contact persons stay out of this public repository. The apps link to the imprint on the website of the operator, which names its representative.

The name must be the same in the membership, the copyright line and the privacy policy. The reviewer contact below is seen only by Apple.

## Build and upload

Run from `apps/ios`. Every upload needs a new build number; the version stays `0.1.0` until the pilot. Set the two variables first; the commands stop if one is missing.

```bash
export TEAM_ID=… BUILD_NUMBER=…
xcodegen generate
xcodebuild archive -project Ustami.xcodeproj -scheme Ustami -configuration Release \
  -destination 'generic/platform=iOS' -archivePath build/Ustami.xcarchive -allowProvisioningUpdates \
  DEVELOPMENT_TEAM="${TEAM_ID:?}" CURRENT_PROJECT_VERSION="${BUILD_NUMBER:?}"
xcodebuild -exportArchive -archivePath build/Ustami.xcarchive -exportOptionsPlist ExportOptions.plist \
  -exportPath build/export -allowProvisioningUpdates
```

Xcode signs with the account it is signed in to. On a machine without one, add `-authenticationKeyPath`, `-authenticationKeyID` and `-authenticationKeyIssuerID` with an App Store Connect API key to both commands. The key stays outside the repository.

`ITSAppUsesNonExemptEncryption` is `false` in [project.yml](project.yml): the app uses only the system HTTPS, so App Store Connect does not ask about encryption for each build.

## Listing

| Field | Value |
| --- | --- |
| Name | Ustami |
| Subtitle | German B1 exam practice |
| Category | Education |
| Price | Free |
| Devices | iPhone and iPad, every orientation on iPad |
| Languages of the app | English, German, Russian, Ukrainian |
| Privacy policy URL | `https://github.com/Yome-Org/ustami/blob/master/PRIVACY.md` |
| Support URL | `https://github.com/Yome-Org/ustami/blob/master/SUPPORT.md` |
| Marketing URL | `https://github.com/Yome-Org/ustami` |
| Copyright | 2026 Yome Network UG (haftungsbeschränkt) |
| Countries | Germany for the pilot. More can be added in App Store Connect without a new build |

The exam name appears only in the description, as the name of the format, together with the note that Ustami is not affiliated with telc gGmbH. It is not used in the name, the subtitle or the keywords.

**Promotional text**

> Practise the written part of the German B1 exam: full mock tests, Hören with real voices and feedback on your letters. Free, no account needed.

**Keywords**

> German,Deutsch,B1,exam,Prüfung,Zertifikat,Modelltest,Lesen,Hören,Schreiben,practice,mock test

**Description**

> Ustami helps you prepare for the written part of the telc Deutsch B1 exam.
>
> Take a full Modelltest or practise one section at a time:
> • Lesen and Sprachbausteine share one 90-minute block, as in the exam.
> • Hören uses recordings of real people and plays each part as many times as the exam allows.
> • Schreiben: type a letter or photograph a handwritten one, then get feedback on the task points, your mistakes and the one skill worth practising next.
>
> Ustami remembers which tasks you have seen, so a new mock brings new tasks. Answers are saved as you go and survive a restart of the app.
>
> You can use Ustami as a guest. If you want your progress on another device, create a profile with a code from an email, without a password. Letters and photos are sent to OpenAI for feedback only after you agree. You can delete an attempt, your whole history or your profile at any time.
>
> Feedback is written by AI. It is a study hint, not an exam grade. The spoken part of the exam is not included.
>
> Ustami is an independent open-source project and is not affiliated with telc gGmbH. The tasks are written for the project and published under CC BY-SA 4.0. The recordings come from open archives and are credited in the app.

## Screenshots

App Store Connect needs two sets, and smaller sizes are scaled from them:

- iPhone 6.9 inches, 1320 × 2868 pixels, from iPhone 17 Pro Max;
- iPad 13 inches, 2064 × 2752 pixels, from iPad Pro 13-inch (M5).

Each set has five screens in English, in portrait:

1. Home with the attempt to continue, the skill to practise next and the section tiles.
2. Lesen 1: the texts and a question with a chosen heading.
3. Hören 1: the recording with its ⓘ button and two answered items.
4. Schreiben: the task and a typed letter with the word count.
5. Feedback on the letter: task points and what to fix.

Take them against a local API with the real catalog and an OpenAI key, so the feedback is real. Build without the `DEBUG` condition, so Settings has no Connection field, while the Debug configuration keeps the local address. Run from `apps/ios` once for each device, with `DEVICE` and `SET` set to `"iPhone 17 Pro Max"` and `iphone`, then to `"iPad Pro 13-inch (M5)"` and `ipad`:

```bash
DEVICE="iPhone 17 Pro Max" SET=iphone
xcodegen generate
xcodebuild -project Ustami.xcodeproj -scheme Ustami -configuration Debug \
  -destination "platform=iOS Simulator,name=$DEVICE" -derivedDataPath build/screenshots-app \
  SWIFT_ACTIVE_COMPILATION_CONDITIONS= build
mkdir -p build/screenshots
xcrun simctl boot "$DEVICE" || true
xcrun simctl bootstatus "$DEVICE"
xcrun simctl install "$DEVICE" build/screenshots-app/Build/Products/Debug-iphonesimulator/Ustami.app
xcrun simctl status_bar "$DEVICE" override --time 9:41 --batteryState charged --batteryLevel 100 --wifiBars 3
xcrun simctl launch "$DEVICE" org.ustami.app
```

Bring each screen up in the app, then save it with its number and name from the list above:

```bash
xcrun simctl io "$DEVICE" screenshot "build/screenshots/$SET-1-home.png"
```

Turn on the OpenAI consent in Settings under Privacy and data before writing the letter. Letters in screenshots use made-up names and `example.com` addresses. The images stay out of Git, in `build/screenshots/`, and are uploaded to App Store Connect by hand.

## Age rating

Every content question is answered None or No: there is no violence, mature content, gambling, unrestricted web access, chat between users or user content shown to others. The expected rating is 4+. <Decide whether to choose a higher rating, because the OpenAI terms of use do not allow children under 13 to use their services.>

## App privacy

The answers follow [PrivacyInfo.xcprivacy](Ustami/PrivacyInfo.xcprivacy). Nothing is used for tracking, and there are no third-party analytics or advertising libraries.

| Data type | Linked to the user | Purposes | What it is |
| --- | --- | --- | --- |
| Email address | Yes | App functionality | Optional. With a profile it receives sign-in codes through Resend and finds the history on another device. In a problem report it serves only for the answer |
| Customer support | Yes | App functionality | The text of a problem report with the app version, device model, system and app language. Sent by email to support, linked only by the address the learner may leave, not saved on the server |
| User ID | Yes | App functionality, analytics | The random learner identifier. Aggregate statistics count each learner's first Modelltest by it |
| Other user content | Yes | App functionality | Answers, letters, scores and AI feedback |
| Photos or videos | No | App functionality | Photos of handwritten letters, recognised by OpenAI and not saved on the server |
| Product interaction | Yes | App functionality, analytics | When attempts were started, submitted and opened |
| Other data types | No | App functionality | The network address in the rate-limit counters: IPv4, or the /64 prefix of IPv6. The counters stay in server memory without the learner identifier and are forgotten two hours after the last request |

Apple asks to declare stored IP addresses by their use and has no type for protecting the service, so the address is declared under Other data types with the purpose App functionality, which covers security measures. If the server or its HTTPS proxy starts writing addresses to logs, check whether this row and [PRIVACY.md](../../PRIVACY.md) still hold.

## Content rights

The app shows third-party content with the right to use it: recordings under CC BY 3.0, CC BY 4.0 and CC BY-SA 4.0 from open archives, credited in each task behind the ⓘ button. Sources are in [content/telc-b1/audio/SOURCES.md](../../content/telc-b1/audio/SOURCES.md).

## TestFlight

**Beta description**

> Ustami is a practice app for the written part of the telc Deutsch B1 exam. This pilot build has the full mock, single sections and AI feedback on letters.

**What to test**

> Take the whole Modelltest or one section. Check that Hören plays only as often as allowed, that a draft survives closing the app, and that feedback on a letter arrives within a minute. Report anything confusing in the tasks or the feedback.

**Feedback email** support@yome.network

## Review information

Every feature works without signing in, so no demo account is given. Signing in uses a code sent to the reviewer's own email address. The name, phone and email of the reviewer contact are entered only in App Store Connect.

**Notes**

> Ustami needs no sign-in. On first launch tap "Continue without a profile", and the app creates a guest session on its server.
>
> A profile only opens the same history on another device. To try it, open the Settings tab, tap "Sign in or create a profile", enter any email address you can read and type the six-digit code from the email. "Sign out" and "Delete profile" are in the Settings tab too; deleting removes the address and all data from the server.
>
> To try the main features:
> 1. On the Home tab, start Lesen, answer a few items and tap Submit section.
> 2. Start Hören. A short sound check plays first, then the recording.
> 3. Open the Settings tab and turn on "Send letters and photos to OpenAI for feedback" under Privacy and data. On the Home tab start Schreiben, type a short letter in German, submit it and tap Get feedback on the letter. Feedback takes up to a minute. "Take a photo" lets you photograph a handwritten letter instead; it uses the camera.
> 4. To delete data, swipe an attempt in the Progress tab, or open the Settings tab and tap Delete all history.
>
> The app prepares learners for the telc Deutsch B1 exam. It is not affiliated with telc gGmbH and uses the exam name only to describe the format. Tasks and recordings are published under open licences, and every recording is credited in the app: tap the ⓘ button next to it.

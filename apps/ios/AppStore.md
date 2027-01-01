# App Store and TestFlight

This file keeps the listing texts, the answers given in App Store Connect and the steps to upload a build. Change it together with the app: a new data flow changes the privacy answers here, in [PrivacyInfo.xcprivacy](Ustami/PrivacyInfo.xcprivacy) and in [PRIVACY.md](../../PRIVACY.md).

Values in angle brackets are not decided yet.

## Before the first upload

- An Apple Developer team enrolled as an organisation, see [Publisher](#publisher), the App ID `org.ustami.app` and an app record in App Store Connect.
- A verified sending domain in Resend and its key on the pilot API, otherwise signing in and reporting a problem fail.
- The pilot API online at `https://api.ustami.org`. A release build uses this address, and learners cannot change it.
- [PRIVACY.md](../../PRIVACY.md) names the operator, a privacy contact and the retention periods. The website shows it at the privacy policy URL below.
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
| Support URL | A page with real contact details | `https://ustami.org/support` |
| Privacy policy | Operator, postal address, privacy contact | Yome Network UG (haftungsbeschränkt), Kolonnenstraße 8, 10827 Berlin, Germany, `info@yome.network` |
| Product page in the EU, for a trader | Address from the D-U-N-S record, phone and email | Kolonnenstraße 8, 10827 Berlin, Germany, `info@yome.network`. The phone is entered only in App Store Connect |

The operator decides whether it is a trader under the Digital Services Act and declares it in App Store Connect under Business. Apple verifies the contact details before publishing them, so prepare a phone number and an email address that may be public. [Trader requirements](https://developer.apple.com/help/app-store-connect/manage-compliance-information/manage-european-union-digital-services-act-trader-requirements/)

The D-U-N-S Number is entered when the organisation enrols in the Apple Developer Program. App Store Connect then fills in the address linked to it for the trader status, and the phone and email are entered there separately. The number, the phone and the names of contact persons stay out of this public repository. The apps link to the imprint on the website of the operator, which names its representative.

The name must be the same in the membership, the copyright line and the privacy policy. The reviewer contact below is seen only by Apple.

## Build and upload

Run from `apps/ios`. Every upload needs a new build number; the version in [project.yml](project.yml) must match the version in App Store Connect, now `1.0`. Set the two variables first; the commands stop if one is missing.

```bash
export TEAM_ID=… BUILD_NUMBER=…
xcodegen generate
xcodebuild archive -project Ustami.xcodeproj -scheme Ustami -configuration Release \
  -destination 'generic/platform=iOS' -archivePath build/Ustami.xcarchive \
  CODE_SIGNING_ALLOWED=NO CURRENT_PROJECT_VERSION="${BUILD_NUMBER:?}"
plutil -insert teamID -string "${TEAM_ID:?}" -o build/ExportOptions.plist ExportOptions.plist
xcodebuild -exportArchive -archivePath build/Ustami.xcarchive -exportOptionsPlist build/ExportOptions.plist \
  -exportPath build/export -allowProvisioningUpdates
```

The archive is not signed, and the last command signs it for the App Store and uploads it. Automatic signing of the archive itself would need a development profile, and Apple issues one only to a team with at least one registered device. An unsigned archive also carries no entitlements. The app has none of its own; before adding one, sign the archive too: automatically after registering a device, or manually with an App Store distribution profile, which needs no device.

Xcode signs with the account it is signed in to. On a machine without one, add `-authenticationKeyPath`, `-authenticationKeyID` and `-authenticationKeyIssuerID` with an App Store Connect API key to the last command. The key stays outside the repository.

`ITSAppUsesNonExemptEncryption` is `false` in [project.yml](project.yml): the app uses only the system HTTPS, so App Store Connect does not ask about encryption for each build.

## Listing

| Field | Value |
| --- | --- |
| Name | Ustami |
| Subtitle | German B1 exam practice |
| Category | Education |
| Price | Free |
| Devices | iPhone and iPad, every orientation on iPad |
| Languages of the app and the listing | English (U.K., primary), German, Russian, Ukrainian |
| Privacy policy URL | `https://ustami.org/privacy` in every language, the policy is in English |
| Support URL | `https://ustami.org/support`, for the other languages `/de/support`, `/ru/support` and `/uk/support` |
| Marketing URL | `https://ustami.org`, for the other languages `/de`, `/ru` and `/uk` |
| Copyright | 2026 Yome Network UG (haftungsbeschränkt) |
| Countries | Germany for the pilot. More can be added in App Store Connect without a new build |

The exam name appears only in the description, as the name of the format, together with the note that Ustami is not affiliated with telc gGmbH. It is not used in the name, the subtitle or the keywords.

The texts below are the English listing. The German, Russian and Ukrainian versions say the same and are kept in App Store Connect. The App Store in Germany shows only German and English (U.K.); Russian and Ukrainian appear once countries that use them are added. When you change a text here, change it in all four languages.

**Promotional text**

> Practise the written part of the German B1 exam: full mock tests, Hören with real voices and feedback on your letters. Free, no account needed.

**Keywords**

> Deutsch,Prüfung,Zertifikat,Modelltest,Lesen,Hören,Schreiben,Sprachbausteine,mock test,letter,grammar

**Description**

> Ustami helps you prepare for the written part of the telc Deutsch B1 exam.
>
> Take a full Modelltest or practise one section at a time:
> • Lesen: news items, an article and a page of small ads. The text stays in view while you answer.
> • Sprachbausteine: every answer comes with the reason why it fits.
> • Hören: recordings of real people. In a mock you hear them as often as the exam allows. In practice you can go back and listen again.
> • Schreiben: type a letter or photograph a handwritten one. You get feedback on the task points and a correction next to each mistake found.
>
> LEARN FROM YOUR MISTAKES
> Ustami picks the one skill worth practising next and gives you a short exercise for it. Your next letter checks the same rule again.
>
> KNOW YOUR POINTS
> A mock turns your answers into telc points, part by part. Before you write the letter, you see how many points it still has to bring.
>
> FREE AND PRIVATE
> • No subscription, no advertising, no tracking.
> • Start as a guest. If you want your progress on another device, create a profile with a code from an email, without a password.
> • Letters and photos are sent to OpenAI for feedback only after you agree.
> • You can delete an attempt, your whole history or your profile at any time.
>
> The tasks are in German, as in the exam. Menus, explanations and feedback are available in English, German, Russian and Ukrainian.
>
> Feedback on letters is written by AI. It is a study hint, not an exam grade. The spoken part of the exam is not included.
>
> Ustami is an independent open-source project and is not affiliated with telc gGmbH. The tasks are written for the project and published under CC BY-SA 4.0. The recordings come from open archives and are credited in the app.

## Screenshots

App Store Connect needs two sets for each language, and other sizes are scaled from them:

- iPhone 6.3 inches, 1206 × 2622 pixels, from iPhone 17 Pro;
- iPad 13 inches, 2064 × 2752 pixels, from iPad Pro 13-inch (M5).

A set for iPhone 6.9 inches, 1320 × 2868 pixels from iPhone 17 Pro Max, is optional.

Each set has seven screens in portrait, uploaded in this order:

| Screen | iPhone | iPad |
| --- | --- | --- |
| `home`: the attempt to continue, the skill to practise next and the sections | 1 | 7 |
| `lesen`: the texts and the choice of a heading | 2 | 1 |
| `feedback`: task points and corrections for a letter | 3 | 2 |
| `hoeren`: the recording and two answered items | 4 | 4 |
| `schreiben`: a typed letter with the word count | 5 | 5 |
| `sprachbausteine`: the text and three chosen answers | 6 | 3 |
| `progress`: the mock results and the skills to work on | 7 | 6 |

They are taken by the [screenshot tool of the website](../website/README.md#screenshots), with real tasks, an invented learner and fixed feedback that calls no AI model. Start its server first. Then run from `apps/website` once for each device, with `DEVICE` and `SET` set to `"iPhone 17 Pro"` and `iphone`, then to `"iPad Pro 13-inch (M5)"` and `ipad`:

```bash
DEVICE="iPhone 17 Pro" SET=iphone
(cd screens && xcodegen)
xcrun simctl boot "$DEVICE" || true
xcrun simctl bootstatus "$DEVICE"
xcrun simctl status_bar "$DEVICE" override --time 9:41 --batteryState charged --batteryLevel 100 --wifiBars 3 --cellularBars 4
TEST_RUNNER_SCREENS_OUT=$PWD/../ios/build/screenshots/$SET \
  TEST_RUNNER_SCREENS_STRINGS=$PWD/../ios/Ustami/Localizable.xcstrings \
  TEST_RUNNER_SCREENS_ONLY=home,lesen,sprachbausteine,hoeren,schreiben,feedback,progress \
  TEST_RUNNER_SCREENS_PORTRAIT=1 \
  xcodebuild -project screens/UstamiScreens.xcodeproj -scheme UstamiScreens \
  -destination "platform=iOS Simulator,name=$DEVICE" USTAMI_API_URL=http://127.0.0.1:8095 test
```

The images stay out of Git, in `build/screenshots/`, and are uploaded to App Store Connect by hand.

## Age rating

The rating is 13+. Alcohol, tobacco or drug use or references is answered Infrequent, because some reading texts and recordings mention beer, wine or smoking. Every other question is answered None or No: there is no violence, mature content, gambling, unrestricted web access, chat between users or user content shown to others. The rating also fits the OpenAI terms of use, which do not allow children under 13 to use their services.

## App privacy

The answers follow [PrivacyInfo.xcprivacy](Ustami/PrivacyInfo.xcprivacy). Nothing is used for tracking, and there are no third-party analytics or advertising libraries.

| Data type | Linked to the user | Purposes | What it is |
| --- | --- | --- | --- |
| Email address | Yes | App functionality | Optional. With a profile it receives sign-in codes through Resend and finds the history on another device. In a problem report it serves only for the answer |
| Customer support | Yes | App functionality | The text of a problem report with the app version, device model, system and app language. Sent by email to support, linked only by the address the learner may leave, not saved on the server |
| User ID | Yes | App functionality, analytics | The random learner identifier. Aggregate statistics count each learner's first Modelltest by it |
| Other user content | Yes | App functionality | Answers, letters, scores and AI feedback, phrases with their cards |
| Photos or videos | Yes | App functionality | Photos of handwritten letters, recognised by OpenAI and not saved on the server. Pictures and videos of imported Anki decks, saved with the cards of the learner |
| Audio data | Yes | App functionality | Sounds of imported Anki decks, saved with the cards of the learner. The app itself records nothing |
| Product interaction | Yes | App functionality, analytics | When attempts were started, submitted and opened and when cards were answered |
| Other data types | No | App functionality | The network address in the rate-limit counters: IPv4, or the /64 prefix of IPv6. The counters stay in server memory without the learner identifier and are forgotten two hours after the last request |

App Store Connect takes one answer for each data type. The photos of letters are not linked to the learner, but the media of imported decks are, so photos or videos are declared as linked.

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
> 4. On the Phrases tab tap Add phrases, enter "warten auf" and tap Create cards. The app asks for consent to send phrases to OpenAI and Google. Then open the deck and tap Study.
> 5. To delete data, swipe an attempt in the Progress tab, or open the Settings tab and tap Delete all history.
>
> The app prepares learners for the telc Deutsch B1 exam. It is not affiliated with telc gGmbH and uses the exam name only to describe the format. Tasks and recordings are published under open licences, and every recording is credited in the app: tap the ⓘ button next to it.

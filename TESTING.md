# Testing the telc Deutsch B1 MVP

Checks are added together with the first working scenario of each component. A PR has reproducible commands and reports that Codex, Claude Code and people can read. End-to-end checks run on synthetic data. In CI, AI feedback uses a test adapter with fixed answers.

## Levels of checks

| Level | Tools | What it covers |
| --- | --- | --- |
| Build and static checks | Gradle, Xcode, Node.js and TypeScript | Building changed components, type checks, formatting and linting. Branches that change the shared contract build all connected clients. |
| Content | `node:test`, independent content review, local speech recognition | Structure, current receipts, complete translations, the stock of published tasks and a mock in the public mode. For recordings: the manifest, licence, number of human voices and file hash. The review method for the pilot pool is described in the [content plan](content/PLAN.md#how-the-pilot-pool-was-checked). |
| Unit and components | JUnit Jupiter for Kotlin, Swift Testing for iOS, JUnit for Android, Vitest and React Testing Library for the web | Scores, attempt transitions, the shared timer of Lesen and Sprachbausteine, intervals, funnel rules, states and filters on screen. Time is supplied as a controlled source. |
| Integration and data | Spring Boot + Testcontainers with PostgreSQL, local SwiftData and Room storage, HTTP checks of Express | Flyway migrations on an empty database and on data of the previous version, transactions, parallel and repeated submission, drafts that survive a restart, owner and agent roles, SSR redirects and status codes. [Spring Boot and Testcontainers](https://docs.spring.io/spring-boot/reference/testing/testcontainers.html) |
| API and compatibility | OpenAPI, server contract checks, `oasdiff` | HTTP formats and statuses, compatibility with released clients, the same analytics answer for the same filters. The slot for AI integration tests checks the answer, timeout, retry and the letter being kept after an error. [oasdiff](https://github.com/oasdiff/oasdiff) |
| UI and E2E | XCUITest on iOS, Compose UI Test on Android, Playwright for the admin panel | The learner's scenario on a device or simulator, the keyboard, returning to a draft, submitting and showing the result. The admin panel is checked by opening a URL directly, by the first HTML before hydration and by changing filters after it. The end-to-end scenario uses the real Kotlin API and PostgreSQL. [Testing in Xcode](https://developer.apple.com/documentation/xcode/testing), [testing Android](https://developer.android.com/training/testing/fundamentals) |
| Visual regressions | XCUITest, Roborazzi, Playwright `toHaveScreenshot` | Screenshots of screens and important states. iOS and Android have separate references. The web is checked at the working sizes of the admin window. [Roborazzi](https://github.com/takahirom/roborazzi), [Playwright](https://playwright.dev/docs/test-snapshots) |
| Accessibility | Semantic UI checks, axe-core for the web and a manual pass | Keyboard navigation and focus, element labels, large text, VoiceOver and TalkBack. Chart data must be available in tables. |
| Performance and devices | XCTest Performance, Android Macrobenchmark and API measurements under a fixed load | Cold start of the mock, audio start, draft recovery, the first admin HTML and the API p95. Physical devices are checked in the background, locked, during a call, over Bluetooth and with a broken network. Budgets are set after the first measurement of release builds. |
| Quality of AI feedback | A review by a second model and a set of purpose-written letters that the owner goes through | A separate run when the model or the criteria change. It compares false corrections, missed mistakes, grades, stability, latency and cost. Model and criteria versions are kept next to the report. |

## The first end-to-end scenario

1. On an iPhone, open Sprachbausteine, fill in some gaps, restart the app and check that the draft is restored.
2. Submit a deliberate mix of right and wrong answers. Check the server score against the known key and check that a repeated request returns the earlier result.
3. Open the admin panel by a direct link with filters. Check that the number is in the server HTML with JavaScript turned off, and that filters change after hydration. Compare the table, a CLI analytics query and the CSV export for this attempt. The report must contain one section submission.
4. Save the first visual references for a task and its result on iOS and for the admin table. When Android appears, repeat the mobile part of the scenario and record separate references for it.

Further scenarios come with their features. For the Modelltest we check the shared 90-minute block, recovery of the deadline and moving between sections. For Hören: audio available before the start, the allowed number of plays and interruption. For Schreiben: the letter being kept and repeated feedback. For analytics: no duplicates, the seven-day bound, an empty sample, partly known costs and the same numbers in the UI, CLI and CSV.

Speech synthesis checks run with `python3 -B tests/test_listening_synthesis.py`. They use fake cloud providers and check that the voice stays consistent after a switch, the cache, the budget and the answer format.

## Visual references

Every screenshot has fixed data, time, locale, time zone, fonts, screen size and scale. References are recorded in English, the source language. On iOS the Xcode version, simulator image and device are fixed, on Android the SDK and screen profile, on the web the OS, browser version and viewport. Animations are off, the data state is explicit, and readiness is detected from the UI state. On-screen time comes from a test clock.

The first to be covered are screens where a failure stops the learner from finishing the mock or understanding the result. For the mobile client these are a task, a letter with the keyboard, Hören, the result, a saved draft and a network error. For the admin panel: the funnel, a chart with its table, an empty sample and a failed query. Important screens also get a variant with long texts and large type.

References are kept in Git. On a mismatch CI publishes the expected screenshot, the actual one and the difference. An intended design change comes with an explanation and a pair of images in the PR. The usual check only compares. Recording a reference is a separate command for an agreed interface change.

## When the checks run

| Stage | Checks |
| --- | --- |
| Locally | Fast checks, tests of the changed component and the affected scenario. For the UI also a screenshot comparison in the reference environment. |
| Every PR | Catalog and content checks, build and tests of affected components, HTTP contracts and the critical E2E of the affected path. Changes to the shared API, attempts, analytics formulas or the test environment run all affected platforms. UI changes include visual comparisons. |
| On schedule | The full matrix of devices and browsers, a long Modelltest run, load measurements and more network failure scenarios. |
| Before the pilot and a release | Release builds on a physical iPhone and Android phone, an update from the previous version, a complete mock, an audio check, a content review and a control analytics report. |

Once the repository is public, `Quality gate` can become a required status for merging into the main branch. As CI grows, this status must check the results of all required jobs, including whether the jobs needed for a change actually ran. When CI fails, it keeps logs, test reports, Playwright traces, `.xcresult` and visual diffs as platforms are connected. [GitHub status checks](https://docs.github.com/en/pull-requests/reference/status-checks)

## Test budget and scenario review

**The budget is mandatory.** When a limit is exceeded, first review the scenarios and bring the set back within the budget. Fast tests cover rule variants and edge cases. End-to-end tests and reference screenshots cover the risks that are worth checking at the level of the whole interface.

| Set | Initial limit for the MVP |
| --- | --- |
| Catalog and content | 1 minute for the test step and 5 minutes for the current CI job including setup. |
| Kotlin API, data and web in a PR | 10 runner minutes in total for the required jobs of this group. |
| iOS and Android in a PR | 15 runner minutes in total for the required jobs of each affected platform. |
| Required E2E in a PR | Up to 3 user scenarios each for iOS, Android and the admin panel. |
| Screenshot comparisons in a PR | Up to 12 references each for iOS, Android and the admin panel. Every combination of state, size and theme takes a separate place. |
| Scheduled sets | 30 runner minutes in total for the jobs of each platform. Long exam intervals are checked with a controlled clock. |

Time counts from the start of the job and includes setup. The GitHub queue is counted separately. A required job that times out has not passed. Parallel jobs are counted individually, so the total runner time stays visible and parallelism does not hide growing costs. In the current CI a new run cancels the previous unfinished run of the same PR. Every commit of the main branch keeps its own run, so its images are published. [GitHub Actions settings](https://docs.github.com/en/actions/reference/workflows-and-actions/workflow-syntax)

1. **Assess the new scenario.** Write down which important behaviour it checks, how a regression would show up for the user and which check already covers part of the risk. Choose the cheapest level that finds the failure.
2. **Make room when over the limit.** Remove a check of a deleted feature or a duplicate, merge similar data, or replace an expensive scenario with a precise test of the API, a component or a rule. A rare but still relevant scenario can move to the schedule within its budget.
3. **Keep critical coverage.** A lost answer, a wrong score, a double submission, a refused access and diverging numbers stay covered at a suitable level. The PR says what was added, replaced or removed, why, and how long the affected set now takes. Changing a budget itself needs a separate decision based on measurements.

## What you can run now

| Command | What it checks |
| --- | --- |
| `node tools/validate-content.mjs` | Task structure, keys, gaps, audio, explanations and translations |
| `node --test tests/repository.test.mjs` | The metric catalog, all exams in `content/`, the validator itself, the mock structure, complete mobile translations with their plural forms and English everywhere outside localization files |
| `./gradlew test` in `apps/api` | The API with a real PostgreSQL in Testcontainers and fake OpenAI, Google and Resend: sessions, sign-in codes, joining a guest history to a profile, signing out other devices, deleting a profile by its address with the owner key only, a repeated deletion and one during a request that is being saved, problem reports, the learning history, practice of a single part, the grades of a letter, the bars and the readiness in Progress with their rules, email templates, the timer, short practice with the starting level, the level of each skill and repeated mistakes, repeated submission, the task snapshot, the reading texts, recordings and transcripts of a finished attempt, the letter cycle, deleting attempts and the history, languages, the budget, limits, a timeout, migration of earlier data, decks and phrase cards with their own language, their share of the budget, their sound and the report on usage and limits, the import of packages made by Anki, templates without scripts, refused packages, an export that is imported again without loss, and the repetition schedule compared with py-fsrs. Needs Docker |
| `xcodebuild … test` in `apps/ios` | Three scenarios on the simulator: signing in with a wrong and a right code, the history of a profile, signing out other devices, a problem report that keeps its text until it is sent, signing out, a guest history that does not load at first and leaves sign-in within reach, then choosing a long answer with the reading text in sight, scrolling to its end with the panel expanded, and confirming an incomplete section as a guest, then seeing the score and the missed answer, opening the text of the part and starting the next exercise; the sound check, visible timer, single play, source and listening draft, then replaying the recording and opening its transcript from the result; deletion errors, a round of short practice with every format, left and continued, history, privacy and writing with the keyboard hidden. Separately compares the component galleries with `study-components.png` and `progress-components.png`. The references are recorded on iPhone 17, other screenshots are in the `.xcresult` |
| `./gradlew :app:verifyRoborazziDebug` in `apps/android` | The same scenarios, the component galleries, a round of short practice, the way from the first phrase to the end of a study session, the tabs and About, copying the contact address without an email app, the choice of the next skill, a history or a list of exam sections that does not load, the card of a skill from another exam, a row with its status beside and under the title, the exam sections in one, two and four columns, answering a reading section and submitting it with unanswered questions, the end of a text above the question panel at each of its heights, a letter closed while its feedback loads or fails, the time left on Home running out, a recording that stops with an error in a section and in a result and is downloaded again, the format of every Lesen 1 and Lesen 3 task, the choice of an answer control and of the next step after a result, the speakers of a transcript and a comparison of twelve screenshots |
| `npm run visual` in `apps/admin` | Sign-in, a filter, the usage page with its CSV, the email templates, deleting a profile only after it is found and confirmed, a refused request from another site, and screenshots of the admin panel, the metric cards, the usage page, an email and a found profile. Runs in the Playwright image that CI uses, with Docker, because the references are recorded on Linux |
| `npm run build && npm test` in `apps/website` | Every page of the website in every language as the first HTML: titles, translations, links, pictures, the sitemap, redirects and 404. Only published tasks are shown, the Android screenshot script refuses a real phone, and the server of the screenshots opens every mode of its catalog |
| `node --test tests/smoke.mjs` | The mock, a photo, feedback, a chain of letters, analytics, the CLI and the admin panel together. The commands are in the [README](README.md#checks) |

The iOS test scheme also runs hosted tests for draft checkpointing, submitting a letter when a checkpoint fails, leaving an attempt with and without work, leaving it while a request for it is on its way, keeping an attempt when the app goes to the background during creation or the server refuses discard, the playback lifecycle, a failed history that keeps the earlier list and marks it, a catalog and a history that load without each other, telling a guest from a profile and from a saved key of an unknown owner, an attempt that slides over the tabs and keeps them and its own answers until it is gone, the next step after every kind of attempt, a result with and without its reading text, the print of the ads in a result, telling an unanswered question from a mistake, and switching the theme of the open app and back to the system one. API integration tests check that automatic discard preserves attempts that were reopened, timed or submitted and still removes an untouched attempt that opted in.

Hosted Hören tests also check free playback after the exam, transcript speakers and removal of cached recordings of finished attempts on restart.

Hosted phrase tests on iOS and Android (`PhraseTests.swift`, `PhraseTest.kt`) run the same cases for the lists and the study session against a stub of the API: splitting a pasted list, the first deck and a repeated request, the answers and their order, and forgetting everything with the history or the profile. They check that a card gone from the queue leaves the screen and that nothing that arrives late, a history, a guest session, a refusal or the confirmation of a deletion, brings an ended profile back or replaces or ends a new one. They also cover the upload and the export of a package and the page of an imported card. After a change of the import or the export, open the exported package in Anki with [tools/anki-decks.py](tools/anki-decks.py), because CI has no Anki. Phrases have no end-to-end scenario, because the three places are taken by the exam, letters and the history. Check changed phrase screens by hand in the simulator and the emulator, imported cards with a picture and a sound included.

GitHub Actions runs the checks on PRs and on pushes to `master`. Reports and visual differences are kept on failure. A standalone content review sheet is published as a separate artifact of the main branch. Local runs take place outside GitHub Actions. [Boundary of the public CI](SECURITY.md#public-ci-and-secrets)

Hosted iOS tests and the Android scenarios check that the chosen exam selects the history and the next attempt. API tests check the order of the exams, the level in the feedback request and mistakes counted within one exam. They also check that released apps get the history of telc B1 only and that the limit of the history counts for each exam.

Hosted iOS tests cover leaving an attempt with and without work and keeping it when the app goes to the background during creation or the server refuses discard. API integration tests check that automatic discard preserves attempts that were reopened, timed or submitted and removes an untouched attempt that opted in.

Not automated yet: comparison of full iOS screens, `oasdiff`, axe-core, performance measurements and physical devices. The quality of feedback and grades is checked separately from CI.

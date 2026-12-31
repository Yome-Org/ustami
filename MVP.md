# Ustami: MVP for telc Deutsch B1 preparation

The first release is for learners preparing for telc Deutsch B1. In the mobile app they take a mock of the written part, see the result and come back to practise their own mistakes. The owner's web admin panel is designed for a computer. Codex and Claude Code get the same figures through an internal API and a CLI.

New features appear on iOS first. Android supports the same main scenario and gets only fixes and contract support until the pilot, with the exceptions listed in the decision. [Why](docs/adr/0015-pilot-platform-focus.md)

## What the release includes

### Mobile app for iOS and Android

- A Modelltest of the written part that the server builds from the [task pool](docs/adr/0020-task-pool-and-seen-tracking.md), taking into account what the learner has already seen. The pilot pool has 20 tasks of every type. Lesen has 3 parts, Sprachbausteine 2, Hören 3, and Schreiben one letter. Lesen and Sprachbausteine share one 90-minute block, Hören takes about 30 minutes, Schreiben 30 minutes. Hören playback follows the exam model. In practice mode a single section can be started. [telc Deutsch B1 format](https://www.telc.net/sprachpruefungen/deutsch/zertifikat-deutsch-telc-deutsch-b1/), [official Übungstest](https://shop.telc.net/media/catalog/product/file/2/0/20201225_5061-b00-010301_web.pdf)
- Answers and the letter draft are kept on the device until the server confirms them. After a restart the timer is restored from the block's deadline. When the connection drops, the app keeps the draft and says when the submission is confirmed. Submitting again returns the same result. Before Hören the app downloads the recordings and offers a sound check, and the timer starts after that. An interrupted recording continues from the same place. A learner can leave an attempt and return to it from the list of unfinished ones. On iOS the app can discard a new attempt left untouched. [Starting a block and the sound check](docs/adr/0014-block-start-and-sound-check.md)
- The server scores Lesen, Sprachbausteine and Hören with answer keys and converts the answers into telc points. A mock shows how many Schreiben points the pass mark of the written exam still needs. [telc points](docs/adr/0023-telc-points.md) The learner can type a letter or add up to two photos using the camera or gallery. The learner can reorder the photos and edit the combined transcription before submitting it. A submitted letter gets approximate AI feedback on the criteria of the written part. If the AI fails, the letter is already saved, the results of the other sections are available and feedback can be requested again.
- After feedback the app suggests short practice on one confirmed mistake and a new letter that checks the same skill. The number of letters is unlimited. The release starts with 20 topics and 6 drills for different skills. An [exercise bank](docs/adr/0029-graded-short-practice.md) for levels A1 to C2 replaces the drills once it has been reviewed: rounds of ten questions on one skill, on several or on earlier mistakes, with an explanation after every answer. The history shows past attempts, feedback, the trend of mock results and, for each skill, when a mistake was found, practised and fixed. It works without a profile, and signing in with a code from an email opens it on another device. [Profiles and the learning history](docs/adr/0024-email-profiles-and-learning-history.md) The learner can delete a single attempt, the whole history or the profile, and the [privacy policy](PRIVACY.md) explains what is stored.
- Tasks and audio are in German. The interface, explanations and feedback are in English, German, Russian and Ukrainian. [Localization ADR](docs/adr/0011-mvp-localization.md)

Sprechen, partner search, other exams and languages and payments are out of scope. [Decks of saved phrases](docs/adr/0026-my-phrases.md) with spaced repetition and the import and export of Anki decks are available on iOS. The [public website](docs/adr/0027-public-website.md) presents the app and links to the stores. The admin panel is available from the first pilot.

### Admin panel and analytics

- A web admin panel at `/admin/analytics` with a separate owner sign-in. The overview shows trends and the funnel, the details show acquisition channels, paired letter results, failures and AI cost. The charts share period, exam and level filters. Each has a table and a CSV export.
- Versioned formulas and dimensions in the [metric catalog](analytics/metrics.json). The server calculates them from saved attempts, client events and technical data. The admin panel and the CLI use one internal API. Agents get separate read access to aggregates, with JSON and CSV output. MCP can be added on top of the API if analysis is needed from a chat without a terminal.
- For the pilot we record the acquisition channel and the share of participants who finished the mock, practice and a repeated letter within seven days. Comparable pairs of letters show whether mistakes recur. For reliability we watch saved answers, audio loading, the failure rate and the p95 of feedback. [ANALYTICS.md](ANALYTICS.md) describes formulas, screens and access rules.

## Stack

| Layer | Choice | Purpose |
| --- | --- | --- |
| Repository | One repository, Gradle for Kotlin, Xcode for iOS, npm for the admin panel and the website, Node.js without dependencies for the CLI and checks | A shared OpenAPI contract and synthetic test scenarios. Every client is built with its own tool. |
| iOS | Swift, SwiftUI, SwiftData, AVFoundation, URLSession | Native screens and navigation, drafts that survive restarts, playback control in Hören. [SwiftUI](https://developer.apple.com/documentation/swiftui/), [SwiftData](https://developer.apple.com/videos/play/wwdc2023/10187/), [AVPlayer](https://developer.apple.com/documentation/avfoundation/avplayer) |
| Android | Kotlin, Jetpack Compose, SharedPreferences, MediaPlayer | A native client on the same API. It reuses the contract and the test scenarios. Room and Media3 come in if the current tools are not enough. |
| Web admin panel | React, TypeScript, React Router Data Mode, Vite, CSS and our own charts. Custom SSR on Node.js and Express | React Router handles routes and data loading. Express renders the initial HTML, Vite builds the client and server bundles. Cards, tables and charts are designed for a computer. [React Router with custom SSR](https://reactrouter.com/start/data/custom), [SSR in Vite](https://vite.dev/guide/ssr) |
| API | Kotlin, Spring Boot, Spring MVC, OpenAPI | One service handles tasks, attempts, results and analytics queries. [Kotlin support in Spring Boot](https://docs.spring.io/spring-boot/reference/features/kotlin.html) |
| Data | PostgreSQL, Spring JDBC, Flyway migrations, SQL for analytics | Content versions, links between attempts and deduplication. A separate read role for analytics is still planned. [Flyway in Spring Boot](https://docs.spring.io/spring-boot/how-to/data-initialization.html) |
| Sign-in | Guest sessions and optional profiles by email code (Resend) in the Kotlin API, an owner key and an agent key from the environment | Kotlin stores token hashes and checks access to every attempt and to analytics. Before the public pilot the owner moves to sign-in with MFA. [Access and limits](docs/adr/0008-guest-access-and-api-abuse-controls.md) |
| AI feedback | OpenAI Responses API in the Kotlin backend, `gpt-6-luna` by default | Feedback is saved with the attempt, and the model, tokens and cost of the call are recorded within the daily budget. The choice of model is tested on a common set of letters. [AI triggers](AI.md) |
| Deployment | Separate Kotlin API and Express SSR processes, PostgreSQL and Compose for local use | For the pilot both processes fit on one machine. Analytics and charts are part of the project. Pilot costs depend on hosting and AI. |

The code is in `apps/ios`, `apps/android`, `apps/admin`, `apps/website` and `apps/api`, the OpenAPI contract in `contracts/`. Types for the web and a Swift client can be generated from it. Kotlin is the source of truth for exam rules, scores and metrics. [Swift OpenAPI Generator](https://github.com/apple/swift-openapi-generator)

Express serves HTML and static files. When a page is first opened, the React Router server loader requests data from the Kotlin API with the owner's session. After hydration the browser uses the same API through a public route on the same origin. Kotlin checks access in both cases. Protected HTML and analytics data are sent with `Cache-Control: no-store`. Express is responsible for HTTP statuses, redirects and error pages, including an unavailable API. Only the Kotlin service connects to PostgreSQL.

Content is kept in a [single format](content/README.md) in `content/`, recordings in [GitHub releases](docs/adr/0021-media-and-images-on-github.md). Publishing means editing in Git and checking the structure. A started attempt keeps a snapshot of its tasks and is scored against it. The client gets questions and options, the keys stay on the server.

The code, content format, written tasks and synthetic test data can be published with the project. For official mock exams we only link to the organiser. Learner answers and pilot data stay in the production environment. Analytics, technical logs and answers to agents contain figures, codes and versions.

## Order of work

The code of steps 1 to 3 is ready. Before the closed pilot, these remain:

- listening to the Hören tracks by ear and calibrating the level on real answers
- taking the mock on a physical iPhone and Android phone
- checking feedback and recognition with the real model and annotated letters
- owner sign-in with MFA and deployment with backups
- a 30-day limit for the logs of the containers and the HTTPS proxy, as the [privacy policy](PRIVACY.md) promises
- a native speaker's review of all four interface languages and the main explanations

The first working scenario brings API and database checks, mobile and web E2E, visual comparisons for iOS and the admin panel and a comparison of the numbers with the CLI. The full matrix, CI rules and checks before the pilot are in [TESTING.md](TESTING.md).

1. **One working path through iOS, the Kotlin API, the SSR admin panel and the CLI.** Define the contract for getting a task, saving and submitting an attempt. Connect a checked Sprachbausteine from the [tasks](content/telc-b1/tasks) to a SwiftUI screen. Create an attempt, fill in the gaps, submit, get a score and see the finished attempt on a server-rendered admin page and in the CLI. Check repeated submission, refusal without a session and filters that survive hydration. This attempt counts as section practice. The funnel of the full mock gets data once the Modelltest mode exists.
2. **Exam mode.** Add the other task types, timers, saved answers and audio. In parallel, write a full set of tasks, audio scripts and keys. Take the whole mock on a physical iPhone and Android phone, including a locked screen, recovery after a restart and losing the network while submitting.
3. **Schreiben and repeated practice.** Save the letter, request feedback when the learner asks for it and link it to a short drill and a new letter. Use examples annotated by a teacher to compare the correctness of comments, latency and cost. Check that an AI failure leaves the answer available for another try.
4. **Closed pilot.** Connect the full funnel, an overview of technology and spending, detailed results and CSV. Compare the numbers in the admin panel and the CLI on synthetic scenarios, then let the group take the mock and come back to practise. Collect separate opinions on how authentic the tasks are and how useful feedback is.

The pilot is ready to start when the whole written mock can be taken on both mobile platforms, the tasks are `validated` or `reviewed`, answers survive a restart, first and repeated submissions behave predictably, and the owner and agents see consistent results. The learning effect is assessed once participants have comparable repeated letters.

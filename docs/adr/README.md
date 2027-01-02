# Ustami architecture decisions

ADRs explain why a decision was made and what it means for the implementation. The [MVP plan](../../MVP.md), [AI specification](../../AI.md), [analytics](../../ANALYTICS.md) and [test strategy](../../TESTING.md) describe the scenarios in detail.

| ADR | Decision | Status |
| --- | --- | --- |
| [0001](0001-platforms-and-service-boundaries.md) | Native clients, a Kotlin API and a web admin panel with its own SSR | Accepted |
| [0002](0002-attempts-and-scoring.md) | Storing attempts, deadlines and repeated submission | Accepted for the MVP |
| [0003](0003-analytics-contract.md) | One analytics API for the admin panel and agents | Accepted |
| [0004](0004-ai-writing-feedback.md) | OpenAI feedback on Schreiben at the learner's request | Accepted for the pilot |
| [0005](0005-writing-photo-input.md) | A photo of the letter and confirming the recognised text | Accepted for the MVP |
| [0006](0006-test-budgets.md) | Test budget and scenario review | Accepted |
| [0007](0007-exam-content.md) | Our own content in Git and server-side scoring with keys | Accepted |
| [0008](0008-guest-access-and-api-abuse-controls.md) | Guest access, authorisation and API limits | Accepted, owner sign-in with MFA is still missing |
| [0009](0009-ai-budget-and-admin-alerts.md) | Daily AI budget and Telegram alerts | Accepted and implemented |
| [0010](0010-pilot-infrastructure-and-data-lifecycle.md) | Pilot infrastructure and the data life cycle | Accepted, waiting for deployment, deletion implemented |
| [0011](0011-mvp-localization.md) | An English repository, MVP languages and localization | Accepted, English, German, Russian and Ukrainian implemented |
| [0012](0012-content-format-and-snapshots.md) | One task format and a task snapshot for every attempt | Accepted, extends 0007 |
| [0013](0013-open-ended-writing-cycle.md) | Unlimited letters and the skill check | Accepted, extends 0004 |
| [0014](0014-block-start-and-sound-check.md) | Starting the timer when ready and the sound check | Accepted, extends 0002 |
| [0015](0015-pilot-platform-focus.md) | Ship every learner feature on iOS and Android together | Accepted, refines 0001 |
| [0016](0016-licences.md) | Licences for code and tasks | Accepted |
| [0017](0017-content-review.md) | Transparent task review and publication receipts | Accepted for the pilot |
| [0018](0018-spoken-register.md) | Spoken variants and choosing a register | Proposed |
| [0019](0019-design-system.md) | Native components and visual references | Being introduced |
| [0020](0020-task-pool-and-seen-tracking.md) | A task pool and shared tracking of seen tasks | Accepted and implemented, replaces the mock variants of 0012 |
| [0021](0021-media-and-images-on-github.md) | Recordings and images on GitHub | Accepted, recordings and images are published |
| [0022](0022-human-recordings.md) | Human recordings for Hören | Accepted and implemented |
| [0023](0023-telc-points.md) | telc points and the pass mark of the written exam | Accepted and implemented, extends 0002 |
| [0024](0024-email-profiles-and-learning-history.md) | Profiles by email code and the learning history | Accepted and implemented, extends 0008 and 0010 |
| [0025](0025-problem-reports.md) | Problem reports from the apps by email | Accepted and implemented, extends 0024 and 0008 |
| [0026](0026-my-phrases.md) | My phrases: decks, cards and spaced repetition | Accepted, the first two steps are implemented |
| [0027](0027-public-website.md) | A public website on the main domain | Accepted and implemented, waiting for deployment, extends 0001 and 0011 |
| [0028](0028-several-exams.md) | One chosen exam, its level in feedback and separate mistakes | Accepted and implemented, extends 0012, 0013 and 0024 |
| [0029](0029-graded-short-practice.md) | Graded short practice from an exercise bank | Accepted and implemented, extends 0012 and 0020 |
| [0030](0030-study-plan-and-readiness.md) | A goal, a daily minimum and readiness in percent | Accepted, step 1 of 4 is done, replaces a rule of 0023, builds on 0013, 0020, 0028 and 0029 |
| [0031](0031-sprechen-practice.md) | Sprechen practice with a partner and a fixed number of turns | Proposed, after the pilot |
| [0032](0032-grammar-topics.md) | A list of grammar topics with results and practice | Proposed, builds on 0029 and 0030 |

## Open decisions

- **Access to the public pilot.** Choose a provider for owner sign-in and compare route limits with the pilot load. ADR 0008 defines the access and protection policy.
- **Deployment.** Confirm the region and private connection to the existing PostgreSQL, limit the logs of the containers and the HTTPS proxy to 30 days.
- **Paid operations.** Compare the token estimate for photos with real calls and refine the daily learner limit. Moving feedback to the background remains a separate decision if it becomes necessary.
- **Localization.** Find people to review each language, first of all the German and Ukrainian texts written by a model.
- **Skill model and voice.** After checking the current Schreiben cycle, decide how many confirmed letters mean a mastered skill. The rules of the personal plan are in [ADR 0030](0030-study-plan-and-readiness.md). Before [ADR 0031](0031-sprechen-practice.md) about Sprechen is accepted, check whether speech recognition keeps the learner's mistakes.

A new decision gets the next number. A revision names the ADR it replaces, and the two link to each other.

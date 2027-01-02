# ADR 0015. Ship every learner feature on iOS and Android together

**Status: accepted.** Refines the order of work in [ADR 0001](0001-platforms-and-service-boundaries.md). It replaces the earlier version of this decision, which developed iOS until the pilot and only maintained Android.

The earlier rule was meant to save work before the study cycle was tested. In practice almost every feature became an exception to it: profiles, problem reports, short practice, the tabs, the exam and result screens and the choice of an exam all reached Android with iOS or soon after. The rule cost a decision every time and saved little. A profile opens the same history on every device, so a feature that is missing on one platform looks like lost data there.

- **Whatever we build for iOS also comes out on Android, at the same time and with the same scope.** This covers screens, settings, texts in every language, consents, error messages and accessibility.
- A feature is finished when both apps have it. Large work may take several pull requests, but a release does not contain a feature that only one platform has.
- The apps offer the same, but they do not look the same. Each one uses the controls and habits of its platform. The screens are described in the [design catalog](../../design/README.md).
- Shared rules live on the server where possible: the schedule, scoring, limits and the conversion of files. This keeps the second app cheap and the behaviour equal.
- A bug that is fixed on one platform is checked on the other in the same change.
- A difference that comes from the platform itself, for example the language settings before Android 13, is written down in the design catalog.
- The admin panel shows the funnel, how AI works and what it costs. New reports are added when a pilot decision depends on them.
- Sprechen, the content of other exams, payments and a personal plan start after the pilot. Practice of single parts, the bars in Progress and the readiness come earlier, because they need no plan ([ADR 0030](0030-study-plan-and-readiness.md#order-of-work)).

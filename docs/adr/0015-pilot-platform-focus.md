# ADR 0015. Develop iOS until the pilot, maintain Android and the admin panel

**Status: accepted.** Refines the order of work in [ADR 0001](0001-platforms-and-service-boundaries.md).

A feature on two clients and in the admin panel costs several times more, and the usefulness of the study cycle has not been tested yet.

- New features appear on iOS first. Android supports the current contract and the whole scenario of the mock, letter, feedback and history. It gets fixes, accessibility and API compatibility.
- Exceptions: [profiles and the learning history](0024-email-profiles-and-learning-history.md) and [problem reports](0025-problem-reports.md) appear on both platforms at once.
- Exception: Android gets the four tabs of iOS (Home, Practice, Progress, Settings) and the **About** screen before the pilot. On its single long screen the sections, the history, the privacy controls and the note on independence from telc competed for the same place, and every new block made it longer. The tabs rearrange what Android already has and add one thing from iOS, the skill to practise next on Home. Other iOS features, such as the theme setting, signing out other devices and discarding untouched attempts, still wait for the pilot. The screens are described in the [design catalog](../../design/README.md#navigation-and-screens-on-android).
- The admin panel shows the funnel, how AI works and what it costs. New reports are added when a pilot decision depends on them.
- Sprechen, other exams, payments and a personal plan start after the pilot.
- We revisit the decision after the pilot: how many learners completed the cycle, whether practised mistakes came back and which devices they use.

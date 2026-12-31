# ADR 0015. Develop iOS until the pilot, maintain Android and the admin panel

**Status: accepted.** Refines the order of work in [ADR 0001](0001-platforms-and-service-boundaries.md).

A feature on two clients and in the admin panel costs several times more, and the usefulness of the study cycle has not been tested yet.

- New features appear on iOS first. Android supports the current contract and the whole scenario of the mock, letter, feedback and history. It gets fixes, accessibility and API compatibility.
- Exceptions: [profiles and the learning history](0024-email-profiles-and-learning-history.md), [problem reports](0025-problem-reports.md) and [graded short practice](0029-graded-short-practice.md) appear on both platforms at once.
- Exception: [decks and saved phrases](0026-my-phrases.md) start before the end of the pilot, on iOS.
- Exception: Android gets the four tabs of iOS (Home, Practice, Progress, Settings) and the **About** screen before the pilot. On its single long screen the sections, the history, the privacy controls and the note on independence from telc competed for the same place, and every new block made it longer. The tabs rearrange what Android already has and add one thing from iOS, the skill to practise next on Home. The screens are described in the [design catalog](../../design/README.md#navigation-and-screens-on-android).
- Exception: Android gets the exam and result screens of iOS before the pilot, because an exam trainer on which a text cannot be read next to its questions, a practice recording cannot be rewound and a timer scrolls away does not test the study cycle on that platform. This covers the print of Lesen and its question panel, the answer controls, the player with its transcript, the letter bar, the result with [telc points](0023-telc-points.md) and one next step. The small iOS features that waited for the pilot come with it: the theme setting, signing out other devices and discarding untouched attempts. The two clients now offer the same, and features added after this still appear on iOS first.
- The admin panel shows the funnel, how AI works and what it costs. New reports are added when a pilot decision depends on them.
- Sprechen, other exams, payments and a personal plan start after the pilot.
- We revisit the decision after the pilot: how many learners completed the cycle, whether practised mistakes came back and which devices they use.

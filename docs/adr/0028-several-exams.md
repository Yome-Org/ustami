# ADR 0028. Several exams in one app

**Status: accepted and implemented.** Extends [ADR 0012](0012-content-format-and-snapshots.md), [ADR 0013](0013-open-ended-writing-cycle.md) and [ADR 0024](0024-email-profiles-and-learning-history.md). It prepares the server and both apps. The content of the pilot stays telc Deutsch B1. It is an exception to [ADR 0015](0015-pilot-platform-focus.md): Android gets the choice together with iOS, because a second exam in the catalog reaches both.

The server could already load several exams, but the apps always showed the first one, the letter feedback assumed B1, and mistakes from different exams would have been counted together.

## Decision

- **`level` in `exam.json` is the CEFR level of the exam**, from A1 to C2. The feedback request names it, and the catalog returns it. For B1 the prompt stays word for word the same, so its version does not change.
- **The learner chooses one exam.** Home, Practice and Progress show it with its own mocks, skills and attempts. The levels share the names of sections and skills, so a mixed list would mislead. Deleting the history still covers every exam. A task started from a result belongs to the exam of that result, even if the catalog did not load, and practice started from the card of a skill belongs to the exam of that skill.
- **The history of all exams comes only on request.** `GET /api/attempts` returns telc B1 unless the app asks with `all_exams=true`. Apps released before the choice would otherwise mix the attempts and skills of two exams in one list. The limit of 200 attempts counts for each exam, so work for one does not push out another.
- **The choice appears only when the catalog has more than one exam.** Without a choice the apps open the exam of the latest attempt, so a profile continues on a new device where the learner works. The choice is kept on the device and is forgotten on signing out.
- **Mistakes count within one exam.** The skill to practise after a letter is chosen from this letter and the five previous reviews for the same exam.
- **telc B1 comes first in the catalog.** Apps released before the choice show the first exam. In alphabetical order an A1 or A2 folder would have switched them to another exam. The same exam is the default of a request that names none.

## Consequences

- A second exam that fits the present task format needs no app update. Short written answers, a choice between letter topics and several texts in one mock are not supported yet.
- The analytics summary still counts all exams together. It needs the exam filter of the [analytics plan](../../ANALYTICS.md) before a second exam is published.
- The descriptions in the apps, the emails and the website name telc Deutsch B1 and have to change with the second exam.
- Saved phrases and their decks do not belong to an exam. The request for [phrase cards](0026-my-phrases.md) still names B1 as the goal of the learner.
- The print of Lesen 1 and Lesen 3 depends on the identifiers of the parts. An exam with other reading tasks needs its own identifiers.

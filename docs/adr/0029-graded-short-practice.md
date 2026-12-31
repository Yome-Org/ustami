# ADR 0029. Graded short practice from an exercise bank

**Status: accepted and implemented.** Extends [ADR 0012](0012-content-format-and-snapshots.md) and [ADR 0020](0020-task-pool-and-seen-tracking.md), refines [ADR 0002](0002-attempts-and-scoring.md) for short practice.

A skill had one drill of six fixed questions. After the first round nothing was new, the answers were explained only at the end, and every learner got the same difficulty.

## Decision

- **The unit of content is a sentence, not a drill.** `content/<exam>/exercises/<skill>/<level>.json` holds sentences with a gap or with parts to put in order. The server turns one sentence into up to four formats: choose, type, find and correct the wrong word, put in order. The explanation belongs to a rule shared by many sentences, so a translation covers all of them.
- **Six levels, A1 to C2, and each skill has its own.** A learner can be sure of tenses and unsure of cases, so one level for everything would be too easy for one and too hard for the other. Mocks and sections stay on B1, the level of the exam.
- **The six skills are the same on every level, and the grammar inside them changes.** A skill that existed on one level only would lose its history and its mistakes at the next step. A new topic therefore joins the skill it belongs to: verb forms join **Tenses and verb forms**, articles, gender, plural and comparison join **Cases and endings**. Word formation is left out for now, because it is closer to vocabulary. Another exam can define other skills in its `exam.json`.
- **The learner says once where to start, and the app does the rest.** The question comes before the first practice with new questions and sets all skills. **I don't know** starts at A1, so that such a learner climbs instead of failing first. There is no placement test. Practice shows the level of a skill but offers no choice: a level picked too high brings only mistakes, and the learner blames the app. Settings can start all skills from another level, for a learner who chose wrongly.
- **The level follows the last answers in the skill.** At least 90 percent right moves the skill one level up, at most 40 percent one level down, and the result says so. The first change after the learner's choice needs five answers, because the choice is a guess. Every later one needs ten. Only the first answer to a question counts: after it the learner has read the solution, so a corrected mistake does not move the level. When every question of the skill on this level has been answered, known questions count as well, but only upwards: nine of the last ten answers right move the skill up. Without this exception a learner who has mastered all questions would stay on them. The count starts again after every change, so one round moves a skill by one level at most. Rounds submitted at the same time are counted one after the other.
- **Mixed practice takes every question on the level of its skill.**
- **The server keeps the levels** in `skill_level`, so they are the same on every device of a profile. Levels and mistakes belong to one exam ([ADR 0028](0028-several-exams.md)), and the app asks for the starting level once in each exam. When a guest signs in, the levels already in the profile win, and the guest's fill the gaps. Deleting the history or the profile deletes them, and the app asks again. Deleting one attempt does not change a level.
- **A round has ten questions.** New exercises come first, then those answered longest ago. A sentence does not appear twice in a round. A round is about one skill, about several skills (**Mixed practice**) or about earlier mistakes (**My mistakes**). The first two include up to two earlier mistakes.
- **A mistake returns until it is answered correctly.** The list is made of wrong first answers in short practice and wrong answers in submitted Sprachbausteine. Nothing enters it from an attempt that is still open.
- **Every answer is explained at once.** For that the solution is sent with the question, unlike in mocks and sections, where it stays on the server until the attempt is submitted. A learner who reads the traffic can only cheat their own practice. The server still scores the submitted answers itself, and the first answer counts. A round works without a connection after it has loaded.
- **Checking needs no model.** The app and the server compare the text with the accepted answers by the same rules: case, punctuation and the spelling of umlauts do not matter.
- **Older clients keep working.** A drill has exercises only if the client asks for new questions or for mistakes. Otherwise, and when a level has no published exercises, the server gives a drill from `drills/` as before.

The feature appears on iOS and Android at once, as an exception in [ADR 0015](0015-pilot-platform-focus.md).

## Feedback on an answer

Motion, shadows and vibration support the answer: a word flies to its place, the wrong word is crossed out next to the right one, and the phone vibrates differently for a right and a wrong answer. There are no points, characters or streaks. The learner can turn vibration off in the settings, and motion follows the setting of the system. The rules are in the [design notes](../../design/README.md#short-practice).

## Review

A file of the bank is reviewed like a task: `draft`, `validated` or `reviewed` with a receipt for its version ([ADR 0017](0017-content-review.md)). The bank has 2474 sentences for 5104 exercises. A model wrote it, and a separate agent answered every question without the keys before it compared them, so all files are `validated`. What the review found and what it does not cover is in the [content plan](../../content/PLAN.md#exercise-bank). A receipt covers a whole file: a change to one sentence, or to a rule the file uses, needs a new one. If a level has no published file, a public server does not offer it and falls back to the earlier drills.

## Consequences

- A finished exercise is not proof of a skill: "fixed" still needs a letter ([ADR 0024](0024-email-profiles-and-learning-history.md)).
- `attempt_exercise` stores which exercises an attempt had and whether the first answer was right. It is deleted with the attempt.
- A level can move by chance. A learner who gets two thirds of the answers right goes up with about 10 percent and down with 8 percent after ten new answers, and with 13 and 21 percent after the first five. The next answers correct such a step. The limits are a choice and not a measurement. Check them against the answers of the pilot.
- A learner at B1 who does not know it and starts at A1 needs about 15 good answers in each skill to get there. Mixed practice brings one or two questions of a skill in a round, so a round on one skill is faster.
- A level has between 35 and 137 questions in a skill, so the bank has nothing new after about four to 14 rounds on it. A step up on known questions is weaker evidence. If it was too early, the new questions of the next level move the skill down again.
- The difficulty of the levels follows the usual order of grammar topics and has not been calibrated on answers.
- An app from before the exercises opens such a round from the history as an empty screen. The server therefore takes a round only with an answer to every question. Otherwise it replies `content_unavailable`, which earlier apps explain, and the round stays open for an updated app.
- A gap in Sprachbausteine left empty neither makes a mistake nor corrects one: the last given answer counts, however long ago it was.
- Migrations are numbered without gaps, and a repository test checks it. A branch that is merged second takes the next free number. With a gap, the earlier migration would arrive after the later one, and Flyway refuses to start.

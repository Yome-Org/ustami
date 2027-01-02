# ADR 0030. A goal, a daily minimum and readiness in percent

**Status: accepted.** Steps 1 and 2 of the [order of work](#order-of-work) are in the apps. Replaces the rule of [ADR 0023](0023-telc-points.md) that a letter gets no score. Builds on [ADR 0013](0013-open-ended-writing-cycle.md), [ADR 0020](0020-task-pool-and-seen-tracking.md), [ADR 0028](0028-several-exams.md) and [ADR 0029](0029-graded-short-practice.md). [ADR 0015](0015-pilot-platform-focus.md) puts a personal plan after the pilot. Steps 1 and 2 need no plan and ship before it. The other steps are not in the apps yet.

A learner sees single results but no answer to three questions: how far am I from the exam, what do I do today, and is it enough for today. The app has the data for the first one and never asks for the rest.

## Decision

- **The learner sets a goal: an exam, a date and the time they have.** Every answer can be skipped and changed later.
- **A day is measured in minutes.** Home shows one bar for the daily minimum and one button, **Keep training**, which always starts the next task. When the bar is full, the day is done, and everything after it is extra.
- **One bar shows the readiness for the written exam, always in view on Home.** For telc Deutsch B1 it is full at 155 of 225 points, the pass mark of 135 with a reserve of 20, and only after a passed mock. The letter counts.
- **Every part of the exam and every skill has a bar in percent.** What has not been measured says so and shows no number.
- **The time comes from the learner, the choice of tasks from their results.** We do not know how many tasks lead to a level, so the app never says that a plan is enough to pass.
- **The server decides by the rules below, without a model.** Both apps get the same plan.

![Setting a goal](../review/study-plan/goal.png)

## The goal

| Question | Answers | Without an answer |
| --- | --- | --- |
| Which exam? | An exam from the catalog, which also sets the language and the level. "Another exam" records the interest. "No exam yet" | Practice on the content of the first exam in the catalog, without a date and mocks |
| When? | A day, only a month, or no date yet | A steady weekly rhythm, no countdown |
| How much time? | 15, 20, 30, 45 or 60 minutes on chosen weekdays | 15 minutes, Monday to Friday |

- A month without a day counts as its 15th, or as its last day once the 15th has passed.
- A profile has one goal for each exam. When a guest signs in, the goal in the profile wins, as with levels.
- Learners who already have a history are not stopped by the questions. Home offers the goal on a card.
- If less than five hours are left before the exam, the app says that the time covers only a part of the preparation and that it starts with the parts worth most points. Five hours are one round through all parts and one mock.
- After the exam day the app asks for a new date, another goal or practice without one.

## The daily minimum

![Home during the day](../review/study-plan/home.png)

- **A submitted task adds its usual minutes, not the time on the clock.** An open screen earns nothing, and a fast learner loses nothing. A task counts when at least half of its questions are answered, a letter from 50 words.
- **Any practice counts**, also what the learner picked in Practice. Planned tasks that no longer fit then leave the list.
- **The minimum is fixed when the day begins and does not grow.** The day ends at four in the morning, as for [phrases](0026-my-phrases.md).
- **Keep training** opens the first open task of the list, or the attempt that was left unfinished. The result of a task offers the next one, so the learner reaches the minimum without going back to Home.
- A planned task can be swapped for the next one in the order, for example when there is no way to listen.
- **Extra practice** follows the same order. It is shown as "+10 min" next to the full bar and does not raise the minimum of the next day.
- **The readiness stays above it, smaller than the bar of the day.** The day moves with every task and the readiness only slowly, so the day is the goal and the readiness the direction.
- There are no streaks and no red days, as in [short practice](../../design/README.md#short-practice). The week shows which days are done, partly done or free.

| Task | Minutes |
| --- | --- |
| Short practice, ten questions | 5 |
| Lesen 1, 2, 3 | 15, 25, 20 |
| Sprachbausteine 1, 2 | 15, 15 |
| Hören 1, 2, 3 | 10, 15, 10 |
| A letter with its feedback | 30 |
| Blocks of a mock | 90, 30, 30 |

The minutes of Lesen and Sprachbausteine add up to the 90 minutes of their block in the exam. The others are estimates to be checked against the pilot.

### After a missed day

- Missing minutes are spread over the next study days. A day gets at most a quarter more, rounded down to five minutes and never less than five: 5 extra minutes for a minimum of 15 to 30, 10 for 45, 15 for 60.
- What is not made up within two weeks is dropped. Extra practice makes it up sooner.
- After seven days without practice nothing is owed, and the plan starts again from today.
- Home says it in one sentence: "Yesterday 15 of 30 min. Today has 5 more."

## Which tasks

The list of a day is filled in this order:

1. **A letter**, once for every 150 planned minutes, and the first one on the fifth study day at the latest, because readiness needs it. Only with 15 minutes a day it can wait until the ninth: **Lesen 2** and the letter both need a day of their own, and there is one such day a week. The readiness would not come sooner if the letter went first, because then Lesen 2 would wait. That is a fifth of the time, like the 45 of 225 points Schreiben is worth.
2. **The part with the highest priority**: points lost in it × study days since it was last practised. Points lost are the weight of the part × the share of wrong answers, at least a tenth. Parts without a result come first, the most valuable ones ahead.
3. **One round of short practice.** A skill with a repeated mistake in letters comes first, then the skill with the lowest percentage. With five or more open mistakes, **My mistakes** takes every second round.
4. **More parts by priority** while they fit, first from sections that are not on the list yet. Short practice fills the rest.

A normal day is never more than five minutes longer than its minimum. A task that is too long even for an empty day, such as a letter for a minimum of 15 minutes, gets a day of its own, once a week at most, and Home announces it the day before.

Phrases join the plan only if the learner turns this on, because decks do not belong to an exam. Ten seconds count for a card, up to a third of the day.

### Mocks

- Fewer than 6 study days before the exam: none is suggested, but it can be started as always.
- From 6 study days: one, finished about a week before the exam and at least three days before it. If no three study days in a row end that early, none is suggested.
- From 20 study days: a second one halfway.
- More than 12 weeks away or without a date: one every four weeks.

A mock takes 150 minutes, and its first block alone takes 90. That can be far more than the time in the goal, so **a mock enters the plan only when the learner agrees to it**:

- The goal screen names the suggested dates, and Home asks a week ahead: "Mock from Thursday? The first day takes 90 minutes." If the mock is less than a week away when the goal is set or changed, Home asks at once. The question stays until the last day on which the mock can still start in time.
- After a yes, the three blocks go on three study days in a row, each replaces the tasks of its day, and the learner can move them.
- Without an answer or after a no, the days stay ordinary and nothing is owed. The plan does not need mocks: the simulation of 1000 learners below ran without them. Only the last step of the readiness stays open.

The day before the exam has only short practice, the exam day has nothing.

### Example

A learner has four weeks, six days a week and 30 minutes a day. In the [simulation](../review/study-plan/simulation.py) this gives 24 study days and 14 hours: all eight parts are measured in the first seven study days, six days go to two mocks the learner agreed to, and the other days bring 25 parts, two letters and 18 rounds of short practice. If days 7 and 8 are missed, the next days without a mock have 35 minutes until the time is made up or two weeks have passed.

The same rules were run for 1000 invented learners with 15 to 60 minutes on two to seven days a week, who missed each day with a chance of 15 %. No normal day went more than five minutes over, no week had two long days, and every bar could be filled. Only two learners with ten study days in total did not get to every part.

## Readiness in percent

![Progress](../review/study-plan/progress.png)

### Readiness for the written exam

**Readiness = the estimated points of the written exam / 155, at most 100 %.** The points are those of the eight parts with a key and of the letter.

- **Why 155.** A full bar should mean "ready to go", and nobody needs all 225 points. The pass mark is 135. The reserve of 20 covers the error of the estimate: about 12 points for the parts with a key after three results and 6 for a letter that is one step off in one criterion. Progress marks the pass mark on the bar, at 87 %.
- **The last step needs a passed mock.** Only finished mocks in which every task was new count here, as for the bars of the parts. The server already fixes the `repeated` flag when a block is opened ([ADR 0020](0020-task-pool-and-seen-tracking.md)). A mock with a familiar task neither opens the last step nor takes it away, so Home names the date of the mock that counts and does not speak of the last one. The bar stops at 95 % unless the latest of the counted mocks, by the start of its first block, meets all of these conditions, and Home says which one is missing:
  - it reached the pass mark of 135, with the estimated points of its letter. Without a letter or its points a mock does not count as passed, even when the other parts reach 135 alone,
  - every block was submitted before its deadline,
  - its first block was started in the last six weeks. The date of the last block would make an old mock look recent.

  The blocks may be on different days, because many learners never have 150 minutes at once. A mock therefore shows that the time of each block is enough, but not that the concentration lasts for a whole exam. Home suggests doing the last mock before the exam in one day.
- **No number until all nine are measured**, the eight parts and the letter. Until then Home says "4 of 9 parts measured". In the simulation this takes three study days with 60 minutes a day, seven with 30 and nine with 15 or 20.
- **The bar can go down.** It follows recent results, not the time spent, and a mock that is too old or a later one below the pass mark takes it back to 95 %.
- **It is for the written exam only.** Sprechen is a quarter of all points, has its own pass mark of 45 of 75 and is not in the app. Progress says so at all times, and Home does when the bar is full.
- Home shows it only when the goal is an exam, with or without a date.
- **The first version is for telc Deutsch B1 only.** The parts, their points and the pass mark already come from `written` in `exam.json`. The reserve, the criteria of the letter and the minutes of each part are added there. The minutes are needed for any exam with a daily minimum. An exam without a reserve or without criteria for its letter gets the plan and the bars of its parts, but no readiness. "Nine" and "155" are the values of telc Deutsch B1 and not constants in the code.

Example: 110 points for the parts with a key and 27 for the letter make 137. That is just above the pass mark and 90 % on the bar: almost ready, but without a reserve.

The [same script](../review/study-plan/simulation.py) ran the rule for 20,000 invented learners with three results for each part and three letters, where three of ten ratings of a criterion were one step off. Of those with 155 to 165 estimated points, 96 % then passed an invented written exam, and of those with 135 to 145, 62 %. With ratings that were also too kind by a step in half of the cases, the first number fell to 89 %. With only one mock and one more result for each part it was 94 %. An error that runs through a whole letter was tried as well: with half of the letters a step too high in all criteria and the other half a step too low, it was 94 %, and about 96 % among those who had also passed a mock. This supports the size of the reserve. It says nothing about real learners, so the app never shows a probability of passing.

### Points for a letter

The [official Übungstest](https://shop.telc.net/media/catalog/product/file/2/0/20201225_5061-b00-010301_web.pdf) describes the rating: three criteria with the grades A, B, C and D for 5, 3, 1 and 0 points. Their sum times three gives at most 45.

| Criterion | Who decides the grade |
| --- | --- |
| I Task points | The server, from the task points with the status `covered`: four are A, three are B, two are C, fewer are D |
| II Communicative design: register, connection, range of words | The model, with a reason and a quote |
| III Formal accuracy: grammar, spelling, punctuation | The model, with a reason and a quote |

- The ratings come with the feedback in the same model call. The model returns grades and the server calculates the points.
- **A point with the status `unconfirmed` does not count as covered**, because its quote is not in the letter. The points are then a lower limit, and the letter names the point that could not be confirmed. Feedback is saved once, so waiting for a confirmation would leave the letter without points for good.
- The model also says whether the letter misses the topic, which makes all three criteria D, or only the situation, which makes criterion I D.
- **An A for criterion II needs a greeting and a closing.** The model quotes both, and the server lowers an A to B when a quote is missing or does not stand in its place: the greeting at the beginning and the closing after it at the end. Greetings passed on in the text are no closing, and a signature or a PS may follow. In a run with the real model the rule in the prompt alone was not always kept.
- Only the first letter on a task counts, because a corrected version shows the feedback and not the exam. This also holds when a guest and the profile they sign in to have both written on it. Letters with feedback from before this decision have no grades and do not count.
- The app calls the points "estimated by the app". At telc two licensed raters decide.
- **The grades do not wait for a teacher.** An earlier version of this decision released them only after a comparison on 50 letters rated by a teacher. No teacher is available for that, so the comparison is dropped. Instead a second model reviews changes to the prompt and the rules, and the owner tries them on real letters ([TESTING.md](../../TESTING.md)). Teachers who use the app later can report a wrong grade like any other problem.
- **The descriptions of the grades follow the rating table of the Übungstest** in our own words: A is the upper range of B1, B is B1, C is A2 and D is A1 or below. They are in `written.writing_criteria` of `exam.json`, next to the rules for when a task point counts and when an A is not possible. The model writes its reason before the grade and takes the lower one when it hesitates.
- **The accuracy of the grades is therefore not measured.** A model that is always too kind is the larger risk, because averaging over three letters does not remove it. The apps say next to every number that it is an estimate.

### All bars

Percentages are rounded to 5, because the data does not support more. The points without the letter are rounded down, so that they never claim a pass mark that is half a point away. Readiness shows 100 % only from 155 points.

| Bar | What it shows | Not measured until |
| --- | --- | --- |
| Part with a key | The share of right answers in the last three results with new tasks. A mock counts twice. A part handed in without a single answer counts only in a mock, where it is zero points as in the exam | The first result |
| Section | The points of its parts out of the maximum | Every part has a result |
| Schreiben and its three criteria | The points of the last three letters with grades out of the maximum. A letter from a mock counts twice | The first letter with grades |
| Skill | 90 % × the way through the levels up to the level of the exam, and the last 10 % for a letter that used the skill correctly | The learner has chosen where to start |

- **Skills do not enter the readiness.** They show why points are lost in Schreiben and Sprachbausteine, and counting them as well would count the same mistakes twice.
- **The way through the levels.** For B1 there are three steps: A1, A2 and B1. Every completed level is a step, and the current one adds the right answers among the last ten on it, divided by nine, because nine of ten move a skill up. Only new questions count until the learner has seen all questions of the level, and after that the last ten answers of any kind. A skill on A2 with six right answers has (1 + 6/9) / 3 of the way, so 50 %. The level itself follows ADR 0029.
- **A skill at 100 % needs a letter.** Short practice alone ends at 90 %, because "fixed" still means correct use in a letter ([ADR 0024](0024-email-profiles-and-learning-history.md)). A repeated mistake takes the last 10 % away.
- **Tapping a bar** shows the results it is made of. Tapping the readiness on Home opens Progress.
- **A first estimate is drawn lighter**: a part or Schreiben with fewer than three results, a section or the readiness with such a part, or a skill whose level is still the learner's own choice. A mock counts as two results here as well.

## What has to change

- **Practice of a single part.** Lesen as a whole takes an hour. Since step 1 `POST /api/attempts` also accepts the identifier of a part, and the catalog lists the parts of every section.
- **`study_goal`** keeps the exam, date, minutes, weekdays and the mock dates the learner agreed to. **`study_day`** keeps the minimum and the list of a day with the attempt that completed each task. Deleting an attempt keeps the minutes of its day but removes it from readiness. Deleting the history or the profile removes both tables.
- **The feedback on a letter** gets the grades for criteria II and III and the check of the topic. That changes the `writing_feedback` schema, the version of the prompt and the description in [AI.md](../../AI.md). The server keeps the grades with the feedback, and the mock result can show a total that is marked as an estimate.
- **New letter topics for mocks.** Practice already leaves two of the 20 tasks of each type with a key for mocks, but not letter topics. Without the same reserve a learner who writes often would have no mock left in which everything is new.
- **`GET /api/plan`** returns the goal, the day, the week and the readiness, and takes the time zone of the device like the decks do. **`PUT` and `DELETE /api/goal`** change the goal. Older clients are not affected.
- The [privacy policy](../../PRIVACY.md) has to name the exam date and the study days.
- **Metrics**: the share of study days with a full bar, and the share of learners who come back after a partly finished day. Their definitions join the catalog with the implementation.
- The rules get fast tests with a fixed clock, including the example above. Home and Progress replace existing screenshots, so the test budget stays the same.

## Order of work

1. Practice of single parts, and the bars in Progress. They are useful without a goal. **Done:** `GET /api/attempts` returns the bars as `progress`, calculated from the saved attempts (`Progress.kt`). Schreiben got its bar with the grades of step 2.
2. Grades for letters, and the readiness in Progress. **Done:** `writing_feedback` returns the grades, the server turns them into points and saves them with the feedback (`LetterReview`), and `progress` has the bar of Schreiben and the readiness.
3. The goal, the daily minimum, **Keep training**, mocks and missed days, and the readiness on Home.
4. Swapping a task, phrases in the plan and "Another exam".

Reminders, an explanation of the plan by a model ([AI.md](../../AI.md)), a forecast of the exam result and Sprechen are not part of this decision.

## Consequences

- All minutes, weights and limits are a choice and not a measurement. Check them against the pilot: the real time of each task, the days with a full bar and the results of later mocks.
- The bar counts work and not success. A learner who answers half of the questions carelessly fills it too. Only the bars in Progress show the difference.
- Guessing alone gives about 55 points, which is 35 % on the readiness bar. The low end of the bar therefore says little.
- The reserve of 20 points and the six weeks of a mock are choices as well. Real exam results that learners report would be the only way to check it.
- With 20 tasks of each type, a learner with an hour a day, six days a week, meets the first repeated ones after six to seven weeks, and with 30 minutes after twelve. Repeated tasks fill the day but do not count towards readiness. Two new tasks of each type are kept for mocks, so two more mocks can still open the last step. After that the bar stays at 95 % at most, and Home says that there are no new tasks for a mock. Only a larger pool solves this.
- A letter for every 150 minutes means one or two calls to the model a week for a typical learner, within the limits of [ADR 0009](0009-ai-budget-and-admin-alerts.md).

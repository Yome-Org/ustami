# AI in Ustami

## Scenarios and triggers

| Scenario | Operation | When it runs | Input and result | Status |
| --- | --- | --- | --- | --- |
| Scoring Lesen, Sprachbausteine and Hören | Answer key check in the Kotlin API | The learner submits a section | Answers and task version → telc points of each part, the pass mark of the written exam and written explanations | Implemented, no model call |
| Recognising photos of Schreiben | `writing_ocr` | The learner takes or chooses up to two photos, checks their order, gives consent and taps "Recognise text" | One or two ordered JPEGs → one editable transcription with unreadable places marked | Implemented on iOS and Android with the OpenAI Responses API |
| Feedback on Schreiben | `writing_feedback` | The learner has submitted a non-empty letter, given consent and tapped "Get feedback on the letter" | Exam level, task, points, register, letter and app language → summary in that language, the status of each point, up to 8 mistakes with a quote, correction, skill and rule, a grade with a reason for the style and the accuracy, and whether the letter meets the topic | Implemented with the OpenAI Responses API |
| Related practice | Drill selection by skill in the Kotlin API | The learner taps "Practise: …" after feedback or picks a skill on the home screen, in Practice or in Progress | Skill and its level → ten exercises from the [bank](docs/adr/0029-graded-short-practice.md), new ones and earlier mistakes first. Several skills if no mistake was found. A fixed drill when the level has no published exercises | Implemented, no model call |
| Checking the skill in the next letter | Part of `writing_feedback` | The learner asks for feedback on a letter started after earlier feedback | The skill from the earlier feedback and the new letter → `correct`, `repeated` or `not_observed` with a quote | Implemented, no separate call |
| Cards for words and phrases | `phrase_cards` | The learner enters up to 10 words or phrases and asks for cards | The phrases and the card language → for each one the meaning, construction, explanation, examples, a gap in the first one, estimated level and, where they exist, verb forms, other uses of the word, a typical mistake and a colloquial variant | Implemented on the server, iOS and Android. [ADR 0026](docs/adr/0026-my-phrases.md) |
| Recognising a spoken turn | `speaking_transcription` | The learner has started a Sprechen practice, given consent and finished a turn | The recording of one turn of up to 75 seconds → its text with the learner's own mistakes | After the MVP. [ADR 0031](docs/adr/0031-sprechen-practice.md) |
| The partner's line in Sprechen | `speaking_turn` | A turn of the learner that the partner answers has been recognised, five times in a session | The task, the partner's role, the purpose of the line and the turns so far as text → two to four sentences in German | After the MVP. [ADR 0031](docs/adr/0031-sprechen-practice.md) |
| Feedback on Sprechen | `speaking_review` | The learner has checked the text of the conversation and taps "Get feedback" | The tasks, all turns as text, the places marked as recognised wrongly and the prepared lines of the partner → feedback on the task points, the interaction and the language, without points and without pronunciation | After the MVP. [ADR 0031](docs/adr/0031-sprechen-practice.md) |
| Personal plan | `study_plan_explanation` | The server has recalculated recommendations after a new result, and the learner asks why the plan looks this way | Exam date if known, available time, confirmed strengths and mistakes, available drills → a short explanation of the priorities | Planned. The Kotlin API still picks drills and builds the schedule by rules |

Operation names are used in `ai_call`, logs and reports. Names marked "Planned" and "After the MVP" are provisional.

## What happens after a letter is submitted

1. Kotlin saves the answer and returns the section results. Submitting alone does not call OpenAI.
2. Before the first upload the app explains that the letter goes to OpenAI and asks for consent. The learner can withdraw it under "Privacy and data" in Settings. The [privacy policy](PRIVACY.md) describes what is sent and stored.
3. The button calls `POST /api/attempts/{id}/feedback`. Kotlin checks that the attempt belongs to the learner and has been submitted. Saved feedback is returned at once and for free. For new feedback the server checks the learner limit and the daily budget before it sends anything, reserves the maximum cost and then calls the model outside a transaction.
4. The answer is validated against the schema. Mistakes without a verbatim quote from the letter are dropped. A skill check without a quote becomes `not_observed`. A task point is `covered` when its quote is in the letter. A quote with an ellipsis is checked fragment by fragment. If the model considers a point covered but the letter has no such quote, the learner sees `unconfirmed` with a request to check the point again instead of "not covered". The number of points must match the task, otherwise the answer is unusable.
   The model grades two criteria of the exam from A to D by the descriptions in `written.writing_criteria` of `exam.json`. The server takes the third grade from the covered task points and turns all three into points. A missed topic is D in every criterion, and an A for the style needs a greeting at the beginning and a closing at the end, whose quotes the server finds there. Feedback with an unusable grade is kept without points. [ADR 0030](docs/adr/0030-study-plan-and-readiness.md#points-for-a-letter)
5. The feedback, its points, its language, the prompt version, the model and the next skill are saved with the attempt. The cost is recorded even for an unusable answer.
6. After a refusal or an error the letter stays available and the request can be repeated. The learner sees the reason and when the limit resets.

Feedback is written in the language of the app, currently English, German, Russian or Ukrainian. The request takes it from `Accept-Language`, and the prompt itself is in English. After the learner switches the app language, saved feedback stays in its original language.

The default model is `gpt-6-luna` with reasoning. Reasoning counts towards the output limit, so feedback gets 8,000 tokens and recognition 6,000. The current prompt version is `writing-5`.

## The letter cycle

The number of letters is unlimited. After feedback the learner practises one skill or goes straight to a new letter on another topic. The skill is chosen from the mistakes in this letter, and mistakes that came up before in letters for the same exam weigh more. The next letter in the chain checks exactly this skill. The app shows what is known about each skill: in Progress, with the next skill to practise on the home screen. [ADR 0013](docs/adr/0013-open-ended-writing-cycle.md)

## A letter from photos

The photos stay on the device until the learner taps "Recognise text". The app sends one request to `POST /api/attempts/{id}/transcription` with a raw JPEG for one page or an ordered JSON array of base64 JPEGs for two pages. Kotlin checks that the attempt belongs to the learner and has an open letter. The server validates each image, counts the input tokens for the complete request, reserves the budget and sends the pages in order in one model call with `store: false`. Technical figures are saved under `writing_ocr`. The photos are never stored on the server. The transcription stays in server memory for an hour and is reused for the same photos in the same order.

The learner checks the combined transcription against the photos and explicitly inserts it into the editor. If there is already a draft, the button warns that it will be replaced. The text can be edited by hand. Recognition keeps the learner's own mistakes and is separate from submitting the letter and getting feedback. The analytics summary reports recognition as `ocr_calls` and `ocr_failures`.

## How personalisation will grow

- The letter cycle is already closed. If a learner practised putting the verb last after `weil`, the next feedback looks for exactly this skill. When the letter has no such construction, there is simply not enough evidence. Progress counts only with confirmed examples. How well the real model does this has not been measured.
- The plan will use section results, the history of mistakes and repeated attempts, and the exam date and available time if known. Kotlin picks tasks from the catalog, gives priority to confirmed recurring mistakes and recalculates the plan after new results. When the available time changes, so does the schedule. Opening the screen shows the saved plan. A model call is needed only for an extra explanation on request.
- Sprechen is planned as a practice with a partner and a fixed number of turns, one session a day per learner. Only the learner's turns are timed. Before the development starts, we check whether speech recognition keeps the learner's mistakes. Cost and quality of the oral part are measured separately from Schreiben. [ADR 0031](docs/adr/0031-sprechen-practice.md)

## Quality and cost control

The shared OpenAI budget is **$0.50 per UTC day**, and each learner has up to 20 calls a day. Cards for phrases may take up to $0.20 of it and have their own limit of 30 requests per learner. The maximum cost is reserved before the call. On refusal the learner sees when the limit resets, and the owner gets one Telegram notification a day for each kind of problem. [AI budget and alerts](docs/adr/0009-ai-budget-and-admin-alerts.md)

- Every new paid scenario gets an explicit trigger, a limit on input and output, and a clear retry key. For a dialogue turn it is the session and the turn number, for feedback the original attempt and the version of the criteria, for a plan explanation the plan version. Automatic recalculation of study rules and opening a screen never call a model.
- Models are compared on the same anonymised or purpose-written letters. A second model reviews changes to the prompt, and the owner goes through the results. The comparison covers missed task points found, correct phrases wrongly "corrected", the grades, the accuracy of the suggested next skill, latency and the cost of each delivered review. Changes to the model, criteria or prompt are evaluated on the same set.
- A production request contains only what its operation needs. Analytics aggregates contain versions, codes, statuses and numbers. Integration tests use a fixture answer instead of a paid call. [Analytics plan](ANALYTICS.md), [test plan](TESTING.md)

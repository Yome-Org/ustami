# ADR 0031. Sprechen practice with a partner and a fixed number of turns

**Status: proposed.** Starts after the pilot and comes to iOS and Android together, by [ADR 0015](0015-pilot-platform-focus.md). Only the check of speech recognition described below may run earlier, because it does not touch the apps.

The oral part of telc Deutsch B1 is a conversation of two candidates: 20 minutes of preparation and about 15 minutes of talking, 75 of the 300 points. A learner who only records monologues does not practise reacting to a partner, which the examiners rate. An open conversation with a model costs more, is hard to limit and can lose the structure the exam expects.

## Decision

- **The session has three parts and a fixed plan of turns.** The learner speaks eight times, the partner five times. The learner's time adds up to 1.5, 3 and 3 minutes, half of the 3, 6 and 6 minutes that the exam gives to two people.
- **The preparation takes up to 20 minutes.** The learner sees the three task sheets and can take notes. It is possible to start earlier.
- **After that only the learner's turns are timed.** There is no limit for the whole conversation, because recognition and speech synthesis take time that the learner does not control. The timer starts when the learner starts to speak. A turn can end earlier, and when the time is up the recording is sent as it is.
- **The learner always speaks last in a part.** The partner does not answer that turn, because the answer would not change the result.
- **Hints show what the turn should contain**, for example "answer the questions and ask one of your own". They are always visible, because this practice teaches the structure that the examiners expect.
- **It is a practice, not a section of the mock**, and it gives no points at first.

## Turns

| Part | Turn | Who | Time | What happens |
| --- | --- | --- | --- | --- |
| 1. Einander kennenlernen | 1 | Learner | 1:00 | Introduces themselves and asks the partner one question |
| | | Partner | | Introduces themselves, answers the question and asks one or two |
| | 2 | Learner | 0:30 | Answers the questions |
| 2. Über ein Thema sprechen | 1 | Learner | 0:45 | Reports the opinion on their sheet: who says it, what they think and why |
| | | Partner | | Reports the opposite opinion from the other sheet and asks what the learner thinks, for example how it is in their home country |
| | 2 | Learner | 1:15 | Gives their own opinion with reasons and an experience and asks one question |
| | | Partner | | Answers, agrees in part and objects to one point |
| | 3 | Learner | 1:00 | Reacts to the objection and concludes |
| 3. Gemeinsam etwas planen | 1 | Learner | 1:00 | Says what has to be done and suggests when and where |
| | | Partner | | Reacts and suggests agreeing on who does what |
| | 2 | Learner | 1:00 | Shares out the tasks |
| | | Partner | | Adds details, disagrees with one point and makes a counter-proposal |
| | 3 | Learner | 1:00 | Reaches an agreement and sums up what, when, where and who |

The parts, sheets, points and criteria follow the [official Übungstest](https://shop.telc.net/media/catalog/product/file/2/0/20201225_5061-b00-010301_web.pdf). In part 2 both opinions are reported before the discussion starts, as in the exam. The division into turns is ours. The tasks are written for Ustami and go through the usual [content review](0017-content-review.md).

## The partner

- A task defines the partner: name, background, opinion and preferences for the plan. So the answers stay consistent within the session.
- The model writes each line. It gets the task, the partner, the earlier turns and the purpose of this line from the table. A line has two to four sentences at the level of the exam, reacts to what the learner said and does not correct mistakes. Sentences are short, each has one new idea at most, and a question comes at the end of the line.
- **The task holds a prepared line for every turn of the partner.** It is used when the model or the answer check fails or the learner's turn was not recognised, so the conversation never stops halfway. Such a line cannot know what the learner said. It contains only what the task defines, such as the partner's introduction or the opinion on the other sheet, and goes on with a neutral question. It never objects to a proposal or claims to answer a question. It brings its own hint for the next turn.
- Google Text-to-Speech reads the lines with one voice for the whole session. It is already connected for [phrase cards](0026-my-phrases.md). If Google is not available, a German voice of the device reads the line, as for the cards. [ADR 0022](0022-human-recordings.md) stays in force: Hören uses only human recordings.
- The partner speaks a little slower than normal, at a `speakingRate` of about 0.9. In the exam the partner is another candidate and not a trained speaker. The final value is chosen by ear from the same line at 1.0, 0.9 and 0.85. We do not go below 0.85, so that the learner does not get used to unnatural speech. [Google describes the setting](https://docs.cloud.google.com/text-to-speech/docs/chirp3-hd) for Chirp 3 HD, but another page of its documentation says that these voices do not support it, so a trial request comes first.
- "Repeat" plays the partner's line again before the learner starts to speak. In the exam a candidate can ask the partner to repeat too. The app plays the same recording, so this costs nothing.
- The learner hears the partner and sees the text of the conversation only after the last turn.

## Recording and recognition

- The app records a turn and keeps the recording on the device. The server recognises it with an OpenAI transcription model, holds the audio only in memory and stores the text with the attempt.
- After a network error the same recording is sent again under the same key of session, turn and take, and a finished recognition is not paid twice. If no speech is recognised, the learner can record the turn once more. After a second failure the turn stays empty. If the partner speaks next, the conversation goes on with the prepared line. If it was the last turn of a part, the next part opens, and after part 3 the check of the text.
- **The learner checks the text before the feedback.** After the last turn the app shows the conversation with the recordings. The learner marks the places that were recognised wrongly and then taps "Get feedback". Nothing counts towards the skills before that. Photos of letters work the same way ([ADR 0005](0005-writing-photo-input.md)).

**Main risk.** A transcription model may silently correct the learner: "mit dem Auto" instead of the spoken "mit das Auto". Then the feedback cannot see the mistake. Before the development starts we record 20 to 30 turns with known mistakes, with the consent of the speakers, and compare the OpenAI models with the recognition on iOS and Android devices. We measure how many mistakes survive, how many appear that nobody made, the waiting time and the cost. The required share is set before the recordings are evaluated. If no variant reaches it, feedback covers the content and the interaction, but not grammar. Apple's newer recognition needs iOS 26, while the app supports iOS 18, so recognition on the device could only complement the server.

## Feedback

One model call reviews the whole conversation when the learner asks for feedback. It receives the marked places and which lines of the partner were prepared ones.

- **The points of each task** with a quote, as for letters in [AI.md](../../AI.md).
- **The interaction:** whether the learner answered the questions, asked their own, reacted to the objection and summed up the agreement. A fulfilled criterion has a quote. It is judged by the lines that the partner really said.
- **Mistakes** with a quote, a correction and a skill. The learner can listen to the turn again on the device. Skills lead to the same drills as after a letter.
- **Pronunciation is not rated**, and the result says so. The text does not show it.

**What could not be checked is not a failure.** If a prepared line replaced the objection or a turn was not recognised, the criteria that depend on it get the status "not checked". The server sets it from the record of the session, not the model. Such criteria do not count against the learner, and a later score in points is not calculated for a part that has one.

**Marks change the result without a new model call.** The server applies these rules to the answer of the model:

- A mistake whose quote lies in a marked place is dropped.
- A task point supported only by such a quote becomes `unconfirmed`. So does a missing point if the turn in which it was expected has a marked place.
- A criterion of the interaction that depends on a turn with a marked place becomes "not checked", for example "did not answer the question". It stays only if it is fulfilled and its quote lies outside the marked places. The plan of turns defines which turns a criterion depends on, not the model.
- The summary of the feedback is written by the model and cannot be corrected by rules. So it does not name single points, mistakes or criteria, and after a later mark the result says that the summary was written before it.

The learner can also mark a place after the feedback. Then the server applies the same rules to the saved feedback and recalculates the skills in Progress and the suggested next exercise. Exercises that are already done stay in the history.

The exam rates Ausdrucksfähigkeit, Aufgabenbewältigung, formale Richtigkeit, and Aussprache und Intonation. The first three give up to 60 points, pronunciation 15, and the pass mark is 45 of 75. Points for the first three can follow once the ratings of the model have been compared with a teacher's on the same conversations. Then the result can say how many pronunciation points the pass mark still needs, as [ADR 0023](0023-telc-points.md) does for Schreiben.

## Limits and cost

- **One session a day per learner**, counted apart from the 20 calls for letters. It counts once the first recording is accepted, for the day on which that happens. An interrupted session can be continued until the learner starts a new one, and continuing it on another day does not use up the session of that day.
- Estimated from the prices of January 2027, a session costs about $0.05. Most of it is the recognition of 7.5 minutes at [$0.0045 a minute](https://developers.openai.com/api/docs/pricing). The check of recognition replaces the estimate with measurements.
- **The maximum cost of the whole session is reserved before the preparation.** If the budget has no room, the learner hears about it then and not in the middle of the conversation. The reserve covers two takes of each of the eight turns, the five lines and one review. The recognition alone reserves about $0.07, more than a usual session costs in total.
- **The reserve is valid for 60 minutes**, enough for 20 minutes of preparation, the conversation and the check of the text. The session is one admitted operation in the sense of [ADR 0009](0009-ai-budget-and-admin-alerts.md): its day is fixed on admission, and all calls within the 60 minutes are charged to that day, also after midnight UTC. So a budget that others use up in the meantime does not stop a running session.
- **The rest of the reserve is released** after the feedback, when the learner ends the session or when the 60 minutes are over. Calls with an unknown outcome keep their part, as in ADR 0009.
- **After that, continuing needs a new admission** for the calls that are left, from the budget of the current day and again for 60 minutes. If it is refused, the session and its recordings stay, and the learner sees when to try again. The app says before a break that continuing later depends on the budget. A repeated review after an error is admitted in the same way if the reserve has no room for it.
- **The limit of $0.50 applies to the day of admission, not to the time of a call.** In the first hour after midnight UTC the provider can therefore receive calls from the budgets of two days. The extra amount is at most what running sessions had reserved before midnight, and every call counts towards exactly one day. A month can exceed 31 daily budgets by at most one more, $16 in total, which stays below the provider's monthly limit of $20. Moving the rest of a reserve to the new day was rejected, because the new day could then refuse a running session.
- With the acceptance of this decision ADR 0009 gets the reserve of a session and this rule about the day. It knows only reserves for single calls so far.
- The budget code knows one model with a price per token. Recognition needs its own tariff per minute, and the server measures the duration itself.

## Data

- Sending the voice to OpenAI and the partner's lines to Google needs a consent of its own. A line can repeat what the learner has said.
- Part 1 asks about name, family and home, so the app suggests answering as an invented person.
- The text and the feedback are deleted with the attempt, the recordings on the device with it. The [privacy policy](../../PRIVACY.md) changes together with the release.

## Rejected

- **A live voice conversation.** GPT-Live costs $0.05 a minute, up to $0.75 for 15 minutes, more than the daily budget of $0.50. The pauses would be shorter.
- **Only monologues.** Cheapest, but they leave out the interaction.
- **Only prepared lines of the partner.** They cannot answer the learner's question or object to the actual proposal. They stay as a fallback.

## Open questions

- The share of Sprechen in the daily budget. Phrase cards may already take $0.20 of $0.50, and ten sessions would use up the whole day. The reserves are higher than the cost, so fewer sessions can run at the same time.
- The waiting time between the turns. If it is too long, the line can be read sentence by sentence.

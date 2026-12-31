# ADR 0013. Unlimited letters and checking the practised skill

**Status: accepted for the pilot.** Extends [ADR 0004](0004-ai-writing-feedback.md). With several exams the previous reviews are those for the same exam, see [ADR 0028](0028-several-exams.md).

It used to be possible to submit only one repeated letter after a mock, and it was not compared with the first one.

- A letter is an ordinary attempt. It can be started from the home screen or after feedback on the previous one. The cycle "letter → feedback → drill → new letter" can be repeated any number of times. The server chooses the topic the learner has written about least often and longest ago, and does not repeat the previous one.
- Feedback returns a summary, the status of every task point and a list of mistakes with a quote, correction, skill and rule. The server shows only mistakes whose quote is really in the letter.
- The server chooses the skill to practise from the mistakes in this letter and the five previous reviews. The next linked letter checks exactly this skill. The statuses are `correct`, `repeated` and `not_observed`. Without a supporting quote the status is `not_observed`, and it does not count as progress.
- Only AI requests are paid. They are limited to 20 calls per learner and the shared daily budget of [ADR 0009](0009-ai-budget-and-admin-alerts.md). When the limit is used up, learners can go on writing, submitting and practising and request feedback later.
- In the pilot funnel, the repeated letter is the first letter linked to the mock. Later letters in the chain do not change it.

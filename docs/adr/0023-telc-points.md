# ADR 0023. telc points and the pass mark of the written exam

**Status: accepted and implemented.** Extends [ADR 0002](0002-attempts-and-scoring.md). [ADR 0030](0030-study-plan-and-readiness.md#points-for-a-letter) replaces the rule that a letter gets no score.

A learner saw only "7/10" for each part. The parts weigh differently in the exam, so the counts did not show how close the mock was to a pass.

- The server converts the answers of each part into telc points by the scheme "Punkte und Gewichtung" of the [official Übungstest](https://shop.telc.net/media/catalog/product/file/2/0/20201225_5061-b00-010301_web.pdf): Lesen 25 + 25 + 25, Sprachbausteine 15 + 15, Hören 25 + 25 + 25, Schreiben 45. Every item of a part weighs the same, so 7 of 10 in a part worth 25 gives 17.5.
- A mock result adds the points of Lesen, Sprachbausteine and Hören and the pass mark of the written exam: 60 % of 225, which is 135. The AI gives feedback on the letter, not a score. So instead of a total the result says how many of the 45 Schreiben points the pass mark still needs, or that it is reached or out of reach.
- The weights and the pass mark are in `written` of `exam.json`, apart from the part types. The review receipts of tasks include the part type, and a weight is not a property of a task.
- The weights, the pass mark, the Schreiben weight and the subtests go into the attempt snapshot, so a catalog change after the start does not move the pass mark of a started attempt. An attempt started before they existed gets no summary, because an incomplete total would look like a fail.
- A mock can end without a letter. Then the result does not ask for Schreiben points: it says that the letter was not submitted and whether the key-scored points reach the pass mark on their own.
- Both apps show the points.

## Consequences

- Sprechen is not in the app, so there is no oral result and no total of 300.
- The tasks have not been calibrated on learners yet ([ADR 0020](0020-task-pool-and-seen-tracking.md)), so points estimate the level and are not a prediction of the exam result.
- The letter got its estimated points later, in [ADR 0030](0030-study-plan-and-readiness.md#points-for-a-letter). Until a letter has feedback, the result still says how many Schreiben points the pass mark needs.

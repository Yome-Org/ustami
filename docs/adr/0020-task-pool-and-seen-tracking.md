# ADR 0020. A task pool and shared tracking of seen tasks

**Status: accepted and implemented.** Replaces the fixed mock variants `sets/*.json` of [ADR 0012](0012-content-format-and-snapshots.md).

A fixed mock can be taken honestly only once. Section practice took its tasks from the same variant, so the learner came to the mock with familiar texts, and the result was too high.

- The unit of content is one task of one type: `tasks/<type>/<id>.json`. The mock scheme, instructions, number of items and Hören item numbers are in `exam.json`. The narrator says the numbers aloud, so they belong to the type, and any tracks can be combined.
- The server builds a mock when the attempt starts: one task of every type and a letter. A practice section is built the same way.
- The `attempt_task` table stores which tasks an attempt received and when the learner saw them. Mocks and practice share the record. A block that was never opened uses up no tasks. Deleting an attempt also deletes its record, so a section left untouched on iOS uses up no tasks either, and opening it again right away gives the same ones.
- The order of selection: new tasks first, then those opened less often and longer ago. Among equals the server avoids shared topics within one mock, which is why tasks have `topics` from the exam's vocabulary. After that the order follows a hash of the learner and the task: it differs between learners, and tests stay reproducible.
- Practice leaves a tenth of each type for the mock, but no more than three new tasks. With 20 tasks that is two, and a pool smaller than ten has no reserve. A new letter leaves out the previous topic, which still counts towards the size of the pool.
- When there are no new tasks, the server gives the one seen longest ago. While a block is closed, the `repeated` field reflects the learner's current history. On first opening, the server fixes the flag, taking into account practice that happened after the snapshot was built. iOS warns that the result may be higher than usual. Android does not show the warning yet.
- Short practice has its own bank and its own record of seen exercises ([ADR 0029](0029-graded-short-practice.md)).
- The attempt snapshot of ADR 0012 stays. A started attempt does not depend on what happens to a task in the pool.

## Filling the pool

The goal for the pilot is 20 tasks of every type, 100–200 after that. The first goal is reached: 160 tasks of eight types and 20 letter topics are `validated`. No person has reviewed them yet. The [plan](../../content/PLAN.md) describes the sources, the order and the review.

## Consequences

- Earlier attempts continue from their snapshots. Migration V7 moved letter topics and drills into the new record. Reading texts and recordings of the earlier variant count as new: there were no external learners before the pilot.
- Two mocks of one learner consist of different tasks. Their scores can be compared only after the difficulty has been calibrated on collected answers.

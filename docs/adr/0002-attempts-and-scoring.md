# ADR 0002. Storing attempts, deadlines and repeated submission

**Status: accepted for the MVP.** Starting the timer and the sound check are described in [ADR 0014](0014-block-start-and-sound-check.md), telc points in [ADR 0023](0023-telc-points.md).

Answers may arrive twice after a network failure. A learner may also return to a mock after closing the app.

- The mobile client creates a stable attempt identifier and keeps the draft on the device. The server stores the current block, deadline, accepted answers and result in PostgreSQL.
- A block is submitted in a transaction that locks the attempt row. A repeated request for a block that was already accepted returns the current state without a second submission or extra points.
- The timer follows the server deadline, which is set when the block starts. In the current MVP a late answer is saved and marked as submitted after the deadline. The same applies to a photo of a letter. Recognition does not extend the deadline.
- Lesen, Sprachbausteine and Hören are scored on the server with keys. Schreiben gets separate study feedback. The result of the mock stays available when the AI provider fails.
- A finished attempt returns the reading text of each part next to its answers, so a learner can recheck a mistake. The text comes from the [snapshot of the attempt](0012-content-format-and-snapshots.md) when the result is read and is not saved with the score. Until the whole attempt is submitted there is no result and so no texts of finished blocks.
- A finished attempt also returns the recording of each Hören part with a transcript, because a missed detail can only be checked by hearing it again. Both follow the same rule: nothing is sent before the whole attempt is submitted. The recording is the one from the snapshot. The transcript is not part of the snapshot: the server takes it from the recipe the track was cut from and finds it by the hash of the recording. A corrected transcript therefore reaches earlier results too, and a recording that has since been replaced plays without a transcript instead of showing the words of the new one.

An end-to-end test checks parallel submission and that the result is the same. Recovery of the draft and audio after an interruption is checked on devices.

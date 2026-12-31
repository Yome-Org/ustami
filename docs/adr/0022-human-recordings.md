# ADR 0022. Human recordings for Hören

**Status: accepted and implemented.** Refines [ADR 0012](0012-content-format-and-snapshots.md) and [ADR 0017](0017-content-review.md) for audio.

One synthetic voice used to read the interview in the mock for both speakers at an even pace. Such a recording does not prepare for the exam: in a real conversation people interrupt each other, change their tempo and have different voices.

## Decision

- **People speak all the Hören texts.** Hören 1 and Hören 3 need at least three different voices, Hören 2 needs two. The requirement is in `exam.json`, and the validator rejects any other recording. Synthetic texts have been removed.
- **One narrator reads the instructions on all tracks**, Piper Thorsten High. The learner can tell an instruction from a text at once, and the wording and pauses are the same. The validator rejects any other narrator too.
- **One second of silence follows a text.** Longer pauses remain only for reading the statements and between the two plays of Hören 2. The learner starts each part with a button and can answer until the block is submitted, so time to mark answers inside the recording only delays. There is no long fade-out: the fact asked about is often in the last seconds of an excerpt.
- **Recordings come from open archives.** The licence must allow modification and distribution: CC0, CC BY or CC BY-SA. NC and ND do not fit, because we cut the recording and pass it on under a free licence.
- **Items are written for a finished recording.** We choose an excerpt with a clear fact, compare it with two independent transcripts and only then write the statement.

## Sources

| Part | From where | How much there is |
| --- | --- | --- |
| Hören 1 | [Deutsch im Blick](https://coerll.utexas.edu/dib/), University of Texas, CC BY 4.0. People answer the same question, as in the exam. The authors provide transcripts. | 116 clips by five native speakers of German, 100 of them used in 20 tasks |
| Hören 3 | [cba](https://cba.media), the archive of free radio stations in Austria. Each author chooses the licence. | 130 recordings of up to five minutes under CC BY or CC BY-SA in a trial sample |
| Hören 2 | cba and the [KIT podcast](https://doi.org/10.5445/IR/1000184148) | 442 recordings of 5 to 20 minutes in the same sample |

The sample was taken in December 2026 with twenty search words and counts only recordings in German with a transcript. Some of them will not fit because of the topic, dialect or level.

## Checking the licence

- We look at both the file and the page of the episode. For one cba recording they differed: the file was under CC BY, the page under CC BY-NC-ND. We do not take such a recording.
- The recipe `audio/<name>.cut.json` stores the page, a direct link, the SHA-256 of the original, the licence, the speakers and the bounds of the excerpts. If the original has changed, the build stops.
- The author's name and the licence are shown to the learner and written into the file itself.
- Excerpts contain no music, advertising or third-party inserts.
- At the request of a speaker or author we remove a recording from new versions, even if the licence does not require it.

## Why not YouTube

[YouTube's terms](https://www.youtube.com/t/terms) forbid downloading and distributing videos without permission from the service and the rights holder. A [Creative Commons](https://support.google.com/youtube/answer/2797468) label gives the right to use the work, but does not override the terms of the service. Services that show such videos usually embed the YouTube player: it needs a network, shows advertising and cannot play a recording exactly once. Publishers and telc record actors in a studio. The app needs a file, so we use archives that allow downloads.

## Consequences

- Real speech is harder in places than studio speech, and the cba recordings are mostly from Vorarlberg: Austrian words and pronunciation can be heard. This is useful, but we do not take excerpts in dialect.
- In thirteen of the twenty Hören 2 conversations one person asks the questions, and one station made most of the Hören 2 and 3 recordings. When extending the pool we look for other regions and hosts.
- The same five people speak in Hören 1. Tasks beyond the first twenty will need other voices.
- Our own recordings are possible, but the pool does not depend on them.

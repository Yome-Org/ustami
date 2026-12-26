# ADR 0014. Starting the timer when ready and the sound check before Hören

**Status: accepted for the MVP.** Extends [ADR 0002](0002-attempts-and-scoring.md).

The timer of the next section used to start right after the previous one was submitted. The Hören recording was loading while the timer ran, and it could count as played although the learner had not heard it.

- A timed block is closed until the client calls `POST /api/attempts/{id}/blocks/{step}/begin`. Before that the server returns the label, the duration and the list of audio, but not the tasks. A repeated call does not move the deadline. A closed block cannot be submitted.
- Before Hören the app downloads all recordings to the device and offers a short sample in the same voice. The screen warns about low volume, and iOS shows where the sound goes. The "Start" button becomes available once the recordings are downloaded and the learner has confirmed hearing the sample.
- In a mock each recording can be played once. It counts after it ends. A call, disconnected headphones or a restart keep the position, and the recording continues from there. In practice, pause and repeat are available. After submission the single play no longer applies: the result offers every recording for free playback ([ADR 0002](0002-attempts-and-scoring.md)).
- On iOS the sound plays in silent mode too. On Android the screen stays on while a recording plays.
- The app enforces the single play. The server does not control it: the mock is for preparation, not for issuing a certificate.

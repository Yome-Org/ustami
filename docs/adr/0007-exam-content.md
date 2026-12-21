# ADR 0007. Our own content in Git and server-side scoring with keys

**Status: accepted.** [ADR 0012](0012-content-format-and-snapshots.md) refines the file format and how versions are kept, [ADR 0020](0020-task-pool-and-seen-tracking.md) introduces single tasks, [ADR 0021](0021-media-and-images-on-github.md) covers the storage of recordings.

Authors and teachers must be able to fix an explanation or add a task through an ordinary open-source contribution.

- Texts, options, keys and audio scripts are stored in `content/`. Tests check the structure and media references. A teacher's review covers unambiguous keys, the language level and audio quality.
- Kotlin gives the client the question and the options. On submission the server applies the key of the chosen task. Links to official materials accompany our own tasks.
- A started attempt is opened and scored with the version of the task it began with. A change to a task, key or audio raises the version and applies to new attempts.

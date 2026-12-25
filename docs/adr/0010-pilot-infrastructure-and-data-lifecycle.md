# ADR 0010. Pilot infrastructure and the data life cycle

**Status: accepted, waiting for deployment. Deletion of attempts and the history is implemented.**

The Kotlin API and Express SSR run as separate processes on one host from [GitHub Container Registry images](0021-media-and-images-on-github.md). An HTTPS reverse proxy is the only public entry point. The API connects to a separate PostgreSQL server using TLS and restricted incoming connections. Use a private network where available. [Deployment instructions](../../README.md#deploy-with-docker-compose)

- Ustami gets its own database user. Migrations run as a controlled process with its own rights. OpenAI, Resend, Telegram and PostgreSQL secrets come from the deployment environment. Monitoring and the admin panel use aggregates and technical codes.
- PostgreSQL is backed up regularly, and restoring into a separate database is tested before learners are invited. The test includes reading attempts and a working report after the restore. The retention period of backups and technical logs is set in the deployment configuration before the pilot.
- A photo is used for recognition. The server processes the image within the operation, and the database stores the results of the attempt and the accepted text of the letter. The history contains letters, feedback and study progress. A learner can delete a single attempt with its feedback or clear the whole history. Deletion recalculates personal progress, while statistics that are already aggregated may remain if they cannot identify a user.
- Operational logs contain a minimal set of fields and are kept for a limited time. The procedure for user deletion takes restores from a backup and backup expiry into account. The provider's retention periods are checked separately from the policy of our own database.

## Deleting attempts and the history

- `DELETE /api/attempts/{id}` deletes one attempt of the learner, `DELETE /api/attempts` clears the whole history. Both answer `204` and can be repeated. The session stays, so the learner can start again. An attempt of another learner is not touched.
- Answers, letters, feedback and seen-task records go with the attempt. An attempt that continued a deleted one keeps working without the link. The recognised text of a photo is also dropped from server memory.
- `ai_call` keeps the operation, tokens and cost for the daily budget and loses the link to the attempt. It keeps the learner identifier until the end of its UTC day, so that clearing the history does not renew the learner's daily limit. An hourly job removes the identifier after that. `ai_budget` does not change.
- Deleting attempts, admitting a paid call and settling it first take one transaction-level advisory lock per learner, so no call record can appear or be locked halfway through a deletion. A call admitted after a deletion finds no attempt and gets `404`. Inside the deletion, call records are locked before attempts, and a continuing attempt before its parent, as submitting it does. Recognised photo text is dropped from memory after the deletion commits and is cached only while its attempt exists, so an answer that arrives after the deletion is not kept.
- The clients delete only with the current session. When it has ended they do not start a new guest, whose empty history would look deleted: they say the old history is out of reach, close the old attempt and keep local drafts until the learner chooses.
- A profile adds an email address. `DELETE /api/profile` deletes it with the whole history and every session. [Profiles](0024-email-profiles-and-learning-history.md)
- iOS and Android delete from the result screen and from the touch-and-hold menu of the history and the unfinished list, clear the history under "Privacy and data" and remove local drafts and recordings.
- The [privacy policy](../../PRIVACY.md) is published in the repository and linked from the app. The operator, a privacy contact and the retention periods of backups and logs are added there before the pilot. History is kept until the learner deletes it. Automatic removal of history after the session expires is not implemented.

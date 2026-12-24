# ADR 0010. Pilot infrastructure and the data life cycle

**Status: accepted, waiting for deployment.**

The Kotlin API and Express SSR run as separate processes on one host from [GitHub Container Registry images](0021-media-and-images-on-github.md). An HTTPS reverse proxy is the only public entry point. The API connects to a separate PostgreSQL server using TLS and restricted incoming connections. Use a private network where available. [Deployment instructions](../../README.md#deploy-with-docker-compose)

- Ustami gets its own database user. Migrations run as a controlled process with its own rights. OpenAI, Telegram and PostgreSQL secrets come from the deployment environment. Monitoring and the admin panel use aggregates and technical codes.
- PostgreSQL is backed up regularly, and restoring into a separate database is tested before learners are invited. The test includes reading attempts and a working report after the restore. The retention period of backups and technical logs is set in the deployment configuration before the pilot.
- A photo is used for recognition. The server processes the image within the operation, and the database stores the results of the attempt and the accepted text of the letter. The history contains letters, feedback and study progress. A learner can delete a single attempt with its feedback or clear the whole history. Deletion recalculates personal progress, while statistics that are already aggregated may remain if they cannot identify a user.
- Operational logs contain a minimal set of fields and are kept for a limited time. The procedure for user deletion takes restores from a backup and backup expiry into account. The provider's retention periods are checked separately from the policy of our own database.

This ADR describes the pilot deployment. Deleting attempts and the history still has to be implemented and checked end to end.

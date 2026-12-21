# ADR 0003. One analytics API for the admin panel and agents

**Status: accepted.**

The owner and agents must be able to reproduce one number with the same period and filters.

- The Kotlin API aggregates facts from PostgreSQL. The admin panel uses this API for HTML, tables and CSV. Codex and Claude can use the same contract through the CLI and get JSON or CSV.
- Metrics have stable identifiers and versions. The [JSON catalog](../../analytics/metrics.json) contains the plan and the definitions. The runtime catalog returns metrics that already have a named query. The summary has a separate contract.
- Dates in the current API have an inclusive start and an exclusive end in UTC. To interpret shares, look at the cohort, the denominator and the number of observations.
- An agent gets a separate secret for reading aggregates. Texts and photos are never part of analytics answers. The current SQL queries run inside the Kotlin application. A dedicated database role and views remain part of the deployment specification.

Formulas and interfaces are described in [ANALYTICS.md](../../ANALYTICS.md). Changing the meaning of a metric creates a new version.

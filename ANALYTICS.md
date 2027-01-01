# Analytics for the telc Deutsch B1 pilot

The pilot tests whether a written Modelltest helps a learner choose the next step and do better in a new task. The owner's admin panel, Codex and Claude Code get their numbers from one Kotlin API. The formulas live in the Kotlin service and its SQL queries to PostgreSQL. The admin panel is built with React, React Router and Vite and uses custom SSR on Node.js and Express. Express requests the aggregates from Kotlin on the first render. The [metric catalog](analytics/metrics.json) defines stable identifiers, definitions, units and available dimensions. Any change in the meaning of a metric gets a new version.

## The owner's admin panel

| Screen | Charts and tables | Details |
| --- | --- | --- |
| Overview | Cards with key figures and their change against the preceding period of equal length. Below them, the funnel from starting the mock to the repeated letter. Every step shows the number of learners and the conversion. | Opens the chosen step split by section, channel and app version where these dimensions apply. |
| Audience and demand | First attempts over time, a table of channels with started and submitted mocks, horizontal bars with demand by exam and level. | What share of learners from each channel reached a result, and which exam is chosen most often in the interest form. |
| Learning | Paired bars before and after practice by letter criterion. A table of frequent recurring mistakes with the number of observations. | Task version, skill, share of learners with a pair of letters, criterion and source of the assessment. |
| Reliability and AI | Time series for the failure rate, latency and AI cost. A table of the main failure causes by operation and client version. | Which versions had failures, how many requests were affected and how much one delivered review cost including repeated calls. |

The panel opens on the overview. Period, exam and level filters stay in the URL when moving between screens. Every chart has a table with the same values, a CSV export and a hint with the formula, sample size and time of update. An empty sample looks different from a zero result. Period comparison shows percentage points for shares and absolute change for counters. The funnel shows the steps of one cohort with a common observation window.

Until payments start, the business screen shows acquisition, activation, demand and operating costs. Once there are payments, the same catalog can take paid orders, conversion to payment, revenue and refunds based on billing facts.

## Access for Codex and Claude Code

- In the repository, agents find metric definitions and identifiers through `AGENTS.md` and `CLAUDE.md`. The catalog can be read without running the app and without access to an environment.
- The internal API returns the catalog from `GET /internal/analytics/v1/catalog` and runs read-only aggregate queries through `POST /internal/analytics/v1/query`. At present, `first_mock_starts` and `learning_cycle_completion_7d` are available with date bounds in UTC. The other metrics, the time zone, filters and dimensions in the catalog are planned. The admin panel uses the same API. The CLI returns its answer as JSON or CSV for the terminal and automation. If analytics is ever needed from a connected chat, an MCP adapter can use the same API. [Codex and MCP](https://developers.openai.com/learn/docs-mcp), [Claude Code and MCP](https://code.claude.com/docs/en/features-overview)
- An answer contains the metric identifier and version, the applied parameters, the freshness of the data, the grouping, the sample size, and a numerator and denominator where they are defined. For time and cost it also contains the unit or currency. Periods use explicit `[from, to)` bounds in the stated time zone. A JSON row in the answer matches a table row in the admin panel.
- The owner has a separate role for signing in to the admin panel. An agent gets a separate key that can only read aggregates. The server checks allowed metrics, filters and dimensions, so an agent requests a specific metric by its stable name. The public repository contains the catalog, the contract and synthetic development data.

## Metrics and decisions

| Question | What we measure | What we decide |
| --- | --- | --- |
| Where do we lose learners? | The funnel from starting the mock through submitting it, viewing the result and finishing the recommended practice to submitting a new letter. Every step shows a numerator and a denominator. | Which step to simplify or fix first. |
| Who completes the whole learning cycle? | The share of learners who, within 7 days of starting their first mock, got a result, did the recommended practice and submitted a new letter without hints. The denominator includes only learners whose observation window has ended. | Whether personal practice is useful enough to come back for. |
| Did the letter get better? | For pairs of comparable letters before and after practice we compare the scores for each criterion and the share of repeated practised mistakes among answers that gave a chance to use the construction. We show the sample size and the share of learners with a pair. | Which drills to improve and which skills to cover next. |
| Where to find the next learners? | For every known acquisition channel, how many people started and finished the mock. For requests about other exams, demand by exam and level. | Which channel to develop and which format to add next. |
| What gets in the way of using the app? | The rate and number of failures when saving, submitting, loading audio and getting AI feedback. Operation time at p50 and p95 with the sample size. App version, platform and error code help to locate the cause. | What to fix before the next pilot group. |
| What does processing one letter cost? | The number of calls, retries and tokens and the total cost per delivered review. We record the model version, the criteria version and the tariff at the time of the request if a paid provider is used. | Whether feedback fits the pilot budget. |

For a sample check of progress, a teacher scores both letters on the same scale without knowing their order. A new answer may avoid the construction, so such an observation is counted separately from correct use. The pilot shows the observed change among participants who submitted again. Estimating a causal effect would need a comparable control group.

## Data from the first release

| Action | Source | Fields for analysis |
| --- | --- | --- |
| `mock_started`, `section_submitted`, `mock_submitted` | Attempt state on the server | Attempt identifier, assigned tasks with versions and a repeat flag, section, mode, time, points for tasks with a key. |
| `result_viewed` | Mobile app or web | Event identifier, attempt identifier, client version. Recorded when the result is shown. |
| `practice_assigned`, `practice_completed`, `retest_submitted` | State of recommendations and attempts on the server | The link between the original attempt, the recommendation and the new attempt, skill identifier, task version, a flag for the mode without hints. |
| `feedback_completed`, `feedback_failed` | Server | Operation identifier, duration, status, error category, model, criteria version, tokens used and cost if known. |
| `audio_load_failed` | Mobile app or web | Task identifier, client version, platform type, error category. |
| `exam_interest_submitted` | Server | Exam, level and channel if known. |

Product reports take the main facts from the application's records. A repeated request from a phone must update or return the same attempt, so completions are counted by unique attempt identifiers. Events that only the client sees use an event identifier and deduplication. An event stores both the time of the action and the time the server received it, so late delivery from a phone does not change the date of the action. The funnel is built from linked attempts of one learner. The channel is recorded on entry to the pilot, and an unknown channel is counted separately. To calculate failure rates, we record the outcome of every measured call, audio loading included. The AI cost needs a record of every provider call with a common review identifier.

Analytics uses an internal pseudonymous identifier to link attempts. A learner can delete attempts or the whole history, and metrics are calculated from what remains: a deleted first mock leaves the funnel, and the learner's next mock becomes the first one. The iOS app also deletes an attempt that was opened and left untouched, so a mock left before its timer starts is not counted as started. When a guest signs in to an existing profile, their attempts join it: two learners become one, and the earliest mock is the first one. Records of AI calls stay without the link to the attempt, so spending and failure rates do not change. At the end of their UTC day they also lose the learner identifier. Reports and technical logs contain codes, numbers and versions. Letter texts, voice recordings, email addresses and full AI requests stay out of reports and logs. The analytics service reads dedicated views through a role with `SELECT` rights. Debugging uses structured server logs with an operation identifier and a limited set of fields.

## What is measured now

The summary `GET /internal/analytics/v1/summary` returns the funnel of first mocks, submissions of other attempts, feedback and recognition calls, AI spending and reserves in microdollars, budget refusals, calls with an unknown outcome and undelivered notifications. The admin screen shows the funnel, the number of submitted practice sections and how feedback works.

The report `GET /internal/analytics/v1/usage` returns the limits and the use of OpenAI and Google Text-to-Speech: today and this month, the days of a `[from, to)` period of up to 366 days in UTC, by default the last 30, the operations with their tokens, cost and p95, the number of calls whose usage the provider has reported and the estimated part of the cost for answers without it, the errors and the latest alerts. The page `/admin/usage` shows it and exports the days as CSV. The numbers are records of our server, the bill of the provider can differ. Speech is counted by day since migration V15, earlier days show zero, and the page names the first counted day.

In the funnel, the repeated letter is the first submitted letter linked to the mock. Later letters in the chain do not affect it. The skill check is stored in the feedback on each letter, so `writing_error_recurrence_7d` can be calculated from existing data.

## Order of implementation

1. Together with the first attempt, save its life cycle, the assigned tasks and the links between the mock, practice and the repeated letter.
2. Add the client event for viewing the result, structured errors of the main operations and records of AI time and spending.
3. Implement the catalog metrics as one set of queries and expose it through the internal API and the CLI. Use synthetic data to check repeated submissions, the bounds of the seven-day window, a zero denominator, the cost of repeated AI calls and read permissions.
4. Build `/admin/analytics`, starting with the overview, the funnel and reliability. Add the demand and learning screens when their data sources exist. For the same query, compare the API result, the CSV and the chart values.

The admin panel and the API are part of the application code. On an existing machine the pilot needs no separate analytics subscription. Hosting, backup storage and calls to an external AI model are budgeted separately. [PostgreSQL licence](https://www.postgresql.org/about/licence/)

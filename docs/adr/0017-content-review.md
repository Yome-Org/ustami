# ADR 0017. Transparent review of study content

**Status: accepted for the pilot.**

Materials by people and by AI go through one process. First, CI checks the structure. Publication also needs a receipt for the exact version of a task.

- `draft` is an editorial draft. CI shows whether its structure is valid.
- `validated` means an independent automated review of the key, the alternatives, natural wording, the level and the explanations. The reviewer first solves the task without the keys, then compares them and looks for ambiguity. The reviewer profile includes the model and the version of the instructions, or the version of the rules. For Hören the automated stage takes into account the transcript and the recognised text of the actual recording. The format check is counted separately.
- `reviewed` means a review by a person. A teacher opens a standalone HTML page from a run of the main branch or gets a page built locally for proposed changes. They solve the tasks, reveal the keys, read the explanations and listen to the recordings. The finished JSON receipt is downloaded from the same page.

CI compares the review method, version, completed receipt and digest of the content, including the linked letter, audio and transcript. A change in meaning needs a new receipt. In a public environment `USTAMI_PUBLISHED_CONTENT_ONLY=true` serves only published materials. Drafts are available in development. If the API listens on an external address or is behind a proxy, the server requires an explicit choice: without this variable it does not start, so that drafts cannot reach learners by oversight.

For the MVP the status `validated` after an independent content review is enough. The receipts of the pilot pool name the `codex-pilot-v1` profile, and tasks with translated explanations also `en-explanations-v1`. Both are described in the [content plan](../../content/PLAN.md#how-the-pilot-pool-was-checked). The status `reviewed` remains available for a teacher's review. Whether the pool is suitable for assessing a level will be calibrated by the results of the pilot.

The ready sets of [phrase cards](0026-my-phrases.md#new-sets-by-topic) follow the same rule: they need the status `validated`, and the checking model has to be a different one from the model that wrote the cards. Their translations are part of the check, because a card with a wrong translation teaches a mistake. Each set has a receipt for every language, and its digest covers the German cards together with the translations and explanations in that language. A change to a translation therefore needs a new check of that language, and a change to the German text a new check of all languages. Until then CI rejects the set as `validated`, and a server that serves only published materials does not offer it in that language. Cards generated for one learner are private and get no receipt.

For tasks the digest covers the task files with their English explanations. Their translations in `locales/` are tied to the task version, but have no receipt of their own.

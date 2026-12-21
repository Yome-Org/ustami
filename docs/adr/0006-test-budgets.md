# ADR 0006. Test budget and scenario review

**Status: accepted.**

Agents need a fast and reproducible signal about regressions in every layer. End-to-end and visual checks have limited capacity.

- Rules, states and edge cases are checked at the cheapest level that catches the failure. Critical user paths are checked end to end. Screens that change have reproducible visual references.
- When a limit is exceeded, first remove a duplicate or outdated scenario or replace an expensive check with a more precise one. A replacement states how critical coverage is preserved. Changing the budget itself is a separate decision with measurements.
- On a mismatch a screenshot is compared with its reference. An intended replacement comes with an explanation and images from before and after. Paid AI calls are replaced by test answers in CI.

[TESTING.md](../../TESTING.md#test-budget-and-scenario-review) contains the current time budgets, the number of end-to-end scenarios and the number of references.

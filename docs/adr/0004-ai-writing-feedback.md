# ADR 0004. OpenAI feedback on Schreiben at the learner's request

**Status: accepted for the pilot.** The feedback format and the letter cycle are described in [ADR 0013](0013-open-ended-writing-cycle.md).

A letter needs feedback on several criteria. The learner must see the result of the objective sections even when the AI is unavailable.

- Kotlin calls the OpenAI Responses API when the learner taps "Get feedback on the letter" after submitting a non-empty letter. The initial model is `gpt-6-luna`, the server configuration can override it.
- The `writing_feedback` request uses a strict JSON schema and `store: false`. It returns a summary, the status of the points and mistakes with skills. Kotlin checks the quotes and chooses a drill.
- Successful feedback is saved with the attempt. A repeated request returns the saved result. The learner waits within one request, but the call runs outside a transaction and holds no database connection. A repeat while it is running gets the code `ai_in_progress`. Before the first upload the app asks for consent, which can be withdrawn. Technical analytics records the outcome of the call, its duration and the available token counts.
- The feedback is for study. The quality of the model is checked on letters annotated by a teacher. Changing the model needs a comparison run on the same set.

The triggers for feedback, a repeated letter and future scenarios are listed in [AI.md](../../AI.md).

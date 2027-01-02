# ADR 0009. Daily AI budget and Telegram alerts

**Status: accepted and implemented.** Not yet tested with the real model and a real Telegram chat.

The shared Ustami limit for OpenAI is **$0.50 per calendar day in UTC**. One budget covers photo recognition, letter feedback and any future paid AI operations. The learner sees the reset time in their local time. With the budget used up, it is still possible to load tasks, type, submit attempts and get saved results.

## Admitting a paid request

1. Kotlin checks the right to the operation, individual limits and an existing result by the stable request identifier. For a finished operation the saved result is used. For a running operation its status is returned.
2. Before generation we calculate the maximum cost from the actual input, including the image and the answer schema, and from `max_output_tokens`, including reasoning tokens. The calculation uses a versioned model tariff and the agreed service tier. The number of input tokens comes from the provider's counter or a proven upper estimate. The cost of any preliminary request counts towards the same budget. If the upper bound cannot be justified, generation is refused.
3. One PostgreSQL transaction reserves this amount in whole microdollars, rounded up. The day's budget and the operation record are updated together. A reserve is admitted when the amount already spent, the amount reserved and the new reserve add up to no more than 500,000 microdollars. The network request to OpenAI runs after the reserve is committed, outside the transaction. The day is assigned to the operation on admission.
4. The actual cost from the returned `usage` is charged and the rest of the reserve is released. After a timeout or an unknown result the reserve stays until it is reconciled. Repeating a paid request after an error goes through admission again. If the budget storage is unavailable, a new model call is blocked. [OpenAI token counting](https://developers.openai.com/api/docs/guides/token-counting), [reserving the cost of requests](https://developers.openai.com/cookbook/articles/per_run_spending_controller_responses_api)

## Refusal and notification

- When the budget refuses a request, the API returns HTTP `429` with the stable code `ai_daily_budget_exhausted` and the time of the next reset. The interface shows a clear message in the language of the app. The letter stays in the draft or in the saved attempt. If active reserves take up the room, the message suggests trying later, because part of a reserve may be released before the reset.
- When spending reaches the limit or the budget refuses for the first time that day, one notification for the administrator's private chat is queued through the Telegram Bot API. Deduplication by event kind and UTC date is stored in PostgreSQL. Sending and delivery retries are separate from the learner's request. The message names the reason, environment, limit, amount spent, active reserves, affected operation and reset time. The bot token and chat ID are set on the server. Letters, photos and credentials are never sent to Telegram. [Telegram Bot API `sendMessage`](https://core.telegram.org/bots/api#sendmessage)
- The admin panel and the analytics API show the amounts spent and reserved, refusals and the delivery status of alerts. Using fake providers, we check parallel access to the last available microdollars, crossing midnight, a repeated request, an OpenAI timeout and a Telegram failure.

## The provider's backup limit

The pilot uses a separate API project and key. In the OpenAI project settings, `Enforce a hard limit` is turned on for the monthly budget. The initial guideline is $20 a month with a notification at $10. At $0.50 on every day of a 31-day month, the total Ustami budget is $15.50. OpenAI applies the monthly limit with a delay. Ustami still checks daily admission before every paid call. [Limits of OpenAI projects and keys](https://help.openai.com/en/articles/9186755-managing-projects-in-the-api-platform)

## What is implemented

- All paid calls go through `AiGateway`. It first checks the budget, the learner limit and whether the same operation is running, so that a refused letter or photo is never sent to the provider. The free `POST /responses/input_tokens` then receives the model, instructions, input and answer schema of the coming request. If counting fails, generation does not start. The reserve is made in a transaction that checks the limits once more and looks again for the result of an equal request, which may have finished meanwhile. Such a result is returned and nothing is paid. [Conditions of token counting](https://help.openai.com/en/articles/4936856-understanding-and-counting-tokens)
- If the provider reports a cost above the calculated reserve, we record the actual cost, block new calls until the next day and queue an alert. It has its own kind, so an earlier alert about a used-up budget does not hide it. The learner still gets a usable answer that has already been paid for.
- An answer is limited to 8,000 tokens for feedback and 6,000 for recognition, reasoning included. One review reserves about half a cent, the actual cost is usually lower.
- If the model answered but the result is unusable, the cost is charged all the same. After a timeout the call gets the status `unknown`, and its reserve stays until the end of the day. There is no automatic reconciliation with the provider.
- A learner has 20 calls a day. [Phrase cards](0026-my-phrases.md) have their own limit of 30 requests and may take up to $0.20 of the daily budget, together with the check of their options, which is not counted as a request. The tariff is stored in the call record. Another model needs `ustami.ai.tariff`, without it paid calls are switched off.
- The analytics summary returns the amounts spent and reserved, refusals, calls with an unknown outcome and undelivered notifications. The page `/admin/usage` shows what is used and left today, the month, every day of a period, the operations, the errors and the latest alerts. It also says when alerts have nowhere to go, because the Telegram settings are missing.

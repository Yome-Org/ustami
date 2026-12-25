# Ustami privacy policy

**Version of 24 December 2026.** This policy covers the Ustami app and its server during the pilot. Changes are published in this file, and its history in Git shows every earlier version.

Ustami helps you prepare for telc Deutsch B1. You use it as a guest: there is no account, and the app never asks for your name, email or phone number.

## Who is responsible

Ustami is an independent open-source project and is not affiliated with telc gGmbH. The operator of the pilot service and a contact for privacy requests will be named here before the pilot opens.

## What is stored on your device

- **A session key** in the iOS keychain or in Android storage encrypted with a Keystore key. It connects the app to your history on the server. On iOS it is not copied to backups or other devices.
- **Drafts** of unfinished attempts, the playback position and downloaded Hören recordings. A draft is removed once the server confirms the submission.
- **Your choice** about sending letters and photos to OpenAI.

## What is stored on the server

- **A guest session.** A random guest identifier, the hash of your session key, and when the session was created, expires and was revoked. A session expires 180 days after it was last used.
- **Your attempts.** The tasks you received, your answers, letters, scores, AI feedback, the skill suggested for practice, and when you started, submitted and opened each attempt. The server also remembers which tasks you have seen, so that new mocks bring new tasks.
- **Records of AI calls.** The operation, the model, the number of tokens, the cost, the duration and a technical status. They contain no letters, photos or feedback. They keep the daily AI budget and the per-learner limits working.

Photos of letters are not saved on the server. The server checks the image, sends it to OpenAI and keeps the recognised text in memory for up to one hour, so that the same photo is not paid for twice. The text becomes part of your attempt only when you insert it into your letter and submit it.

For protection against overload the server counts requests by network address in memory. These counters are forgotten after two hours without requests and are not written to the database. Backups of the database and the logs of the server and its HTTPS proxy are kept for a limited period. The periods will be listed here before the pilot opens.

Ustami has no advertising, no third-party analytics or tracking libraries and does not sell data. Statistics for the owner, such as how many learners finished a mock, are calculated on the server from the data above and show only totals.

## OpenAI

Letters and photos go to OpenAI only after you agree in the app. You can withdraw your consent at any time under **Privacy and data**: in **Settings** on iPhone and iPad, on the home screen on Android. Nothing more is sent after that.

- **Feedback.** The task and the text of your letter are sent, together with the language of the app.
- **Text recognition.** The photo of your letter is sent.

Ustami does not send your guest identifier, session key or contact details. Write letters with made-up names and do not photograph anything except the letter. Ustami asks OpenAI not to store the request for later use (`store: false`). Under OpenAI's API policy, API data is not used to train models by default and may be kept for up to 30 days to detect abuse. OpenAI processes data in the United States. [OpenAI: your data in the API](https://platform.openai.com/docs/guides/your-data)

## Who else receives data

- **The hosting provider** runs the server and the database on behalf of the operator.
- **Telegram** delivers alerts about the AI budget to the administrator. These messages contain amounts and technical codes and never contain letters, photos or keys.

## Deleting your data

- **One attempt.** Open it and tap **Delete this attempt**, or touch and hold it in the list (on iPhone and iPad also swipe it in **Progress**). Its answers, letter, feedback and the record of the tasks it showed are deleted from the server and its draft from your device. Attempts that continued it stay.
- **The whole history.** Open **Privacy and data** (in **Settings** on iPhone and iPad, on the home screen on Android) and tap **Delete all history**. Every attempt is deleted from the server and every draft from your device. Records of AI calls stay for the daily budget. Until the end of the day in UTC they keep your guest identifier, so that today's AI limit still applies, and after that they no longer contain it.
- **An ended session.** If your session has ended, the app cannot reach the old history and says so instead of reporting it deleted. Drafts on your device stay until you choose to delete them.
- **Deleting the app** removes drafts and recordings from your device. On iOS the session key may stay in the keychain and connect a reinstalled app to the same history, so clear the history first if you want it gone.

Deletion happens at once and cannot be undone. Your skill progress and the owner's statistics are calculated from what remains, and only the amounts spent on AI stay. A deleted attempt stays in database backups until they expire.

Your history stays on the server until you delete it. Without an account Ustami can find your data only through the session key in your app.

## Why the data is processed

- To provide the service you use: sessions, attempts, scores and your history.
- With your consent: sending letters and photos to OpenAI.
- In the legitimate interest of keeping the service working: request limits, the AI budget, security and aggregate statistics.

Depending on where you live, you may have the right to access, correct, delete, restrict or move your data, to object to processing, to withdraw consent and to complain to a data protection authority. The app shows your whole history and lets you delete it yourself. For other requests use the contact that will be named above.

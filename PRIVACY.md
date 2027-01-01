# Ustami privacy policy

**Version of 1 January 2027.** This policy covers the Ustami app and its server during the pilot. Changes are published in this file, and its history in Git shows every earlier version.

Ustami helps you prepare for telc Deutsch B1. You can use it as a guest, without giving any personal details. If you want to open your progress on another device, you can create a profile with your email address. The app never asks for your name or phone number.

## Who is responsible

Ustami is an independent open-source project and is not affiliated with telc gGmbH. The pilot service is operated by Yome Network UG (haftungsbeschränkt), Kolonnenstraße 8, 10827 Berlin, Germany. For privacy requests write to [info@yome.network](mailto:info@yome.network). [Imprint](https://yome.network/legal/imprint)

## What is stored on your device

- **A session key** in the iOS keychain or in Android storage encrypted with a Keystore key. It connects the app to your history on the server. On iOS it is not copied to backups or other devices.
- **Drafts** of unfinished attempts, the playback position, downloaded Hören recordings and the sounds of your cards. A deck you export is a temporary file in the app, which stays for some time so that the app you share it with can read it. A draft is removed once the server confirms the submission.
- **Your choices** about sending letters and photos to OpenAI and phrases to OpenAI and Google, the language of your cards, and whether you use a profile.

## What is stored on the server

- **Your email address**, only if you create a profile. It is used to send you sign-in codes and to find your history, and for nothing else: there are no newsletters. The form **Report a problem** fills it in for you, and it is sent with a report only if you leave it there. An address is saved only after its code has been entered. Until then the address and the code stay in the memory of the server for up to 15 minutes.
- **Records of sent emails.** The kind of email, its language, the day and whether sending succeeded, without the address.
- **A session.** A random identifier, the hash of your session key, and when the session was created, expires and was revoked. A session expires 180 days after it was last used. If you have practised as a guest and then sign in to a profile you already have, the profile keeps a number calculated from the identifier of the guest. We need it only to delete this history again if a restored backup brings it back. It is deleted with the profile.
- **Your attempts.** The tasks you received, your answers, letters, scores, AI feedback, the skill suggested for practice, and when you started, submitted and opened each attempt. The server also remembers which tasks and exercises you have seen and which you got wrong, so that new mocks bring new tasks and practice returns to your mistakes. For each skill it keeps the level of your short practice, which follows your first choice and your answers.
- **Your phrases.** Your decks, the cards with their texts, tags and recordings, and every answer with its time, how long it took and the next date. Decks you import from Anki are stored with their texts, pictures, sounds, videos and history of answers. The file itself is deleted after the import. Nobody else sees your cards.
- **Records of AI calls.** The operation, the model, the number of tokens, the cost, the duration and a technical status. They contain no letters, photos, feedback or phrases. They keep the daily AI budget and the per-learner limits working.

Photos of letters are not saved on the server. The server checks the photos, sends them to OpenAI and keeps the recognised text in memory for up to one hour. Repeating recognition with the same photos in the same order reuses that text. The text becomes part of your attempt only when you insert it into your letter and submit it.

For protection against overload the server counts requests by network address, and sign-in codes also by email address, in memory. These counters are forgotten after two hours without requests and are not written to the database. Encrypted backups of the database are kept for up to 13 months, and the logs of the server and its HTTPS proxy for up to 30 days.

Ustami has no advertising, no third-party analytics or tracking libraries and does not sell data. Statistics for the owner, such as how many learners finished a mock, are calculated on the server from the data above and show only totals.

## Reporting a problem

When you send the form **Report a problem**, your message goes by email to the support team at support@yome.network. Sent with it are the version of the app, the model of your device, its system and the language of the app, and your email address if you give one. The address is used only to answer you. Your answers, letters and identifier are not attached.

The server forwards the report and does not save it. The email stays in the support mailbox. To have it deleted, write to the same address.

## OpenAI

Letters, photos and phrases go to OpenAI only after you agree in the app. Phrases have a consent of their own, which also covers Google. You can withdraw your consent at any time under **Privacy and data** in **Settings**. Nothing more is sent after that.

- **Feedback.** The task and the text of your letter are sent, together with the language of the app.
- **Text recognition.** Up to two selected photos of your letter are sent.
- **Phrase cards.** The words and phrases you enter are sent, together with the language you chose for the explanations.

Ustami does not send your identifier, session key or email address. Write letters with made-up names, do not photograph anything except the letter and do not enter personal data as a phrase. Imported decks are not sent to OpenAI or Google. Ustami asks OpenAI not to store the request for later use (`store: false`). Under OpenAI's API policy, API data is not used to train models by default and may be kept for up to 30 days to detect abuse. OpenAI processes data in the United States. [OpenAI: your data in the API](https://platform.openai.com/docs/guides/your-data)

## Who else receives data

- **Google** reads the German texts of your phrase cards aloud through Cloud Text-to-Speech in the European Union, only after you agree. It receives the text without your identifier or email address. The recording is made once and stored with your card. If a recording is not available, a voice of your device reads the text without sending it anywhere. If you withdraw your consent, the app plays no more recordings of cards. [Google Cloud: data processing terms](https://cloud.google.com/terms/data-processing-addendum)
- **The hosting provider** runs the server and the database on behalf of the operator.
- **Resend** delivers the emails with sign-in codes and the problem reports. It receives your email address and the text of the email, only when you ask for a code or send a report, and processes them in the United States. Resend keeps its own log of sent emails under its own rules, so deleting your profile does not remove entries from that log. [Resend: privacy policy](https://resend.com/legal/privacy-policy)
- **Telegram** delivers alerts about the AI budget and failed emails to the administrator. These messages contain amounts and technical codes and never contain letters, photos, addresses or keys.

## Deleting your data

- **One attempt.** Open it and tap **Delete this attempt**, or touch and hold it in **Progress** (on iPhone and iPad you can also swipe it). Its answers, letter, feedback and the record of the tasks it showed are deleted from the server and its draft from your device. Attempts that continued it stay.
- **One card or deck.** Open the card or the deck in **Phrases** and choose **Delete**. The texts, recordings and answers are deleted from the server. Deleting a deck also deletes its subdecks. The pictures, sounds and videos of an imported deck are kept together and are deleted with the last card of that import.
- **The whole history.** Open **Privacy and data** in **Settings** and tap **Delete all history**. Every attempt, deck and card and the levels of your skills are deleted from the server and every draft from your device. Records of AI calls stay for the daily budget. Until the end of the day in UTC they keep your guest identifier, so that today's AI limit still applies. It is removed within about an hour after that.
- **The profile.** Tap **Delete profile** in **Settings**. Your email address, the whole history and the access of all your devices are deleted from the server.
- **The profile, without the app.** Write to [support@yome.network](mailto:support@yome.network) from the address of your profile. We send a code to that address, and you confirm the request by repeating it in your answer from the same address. Without this answer nothing is deleted. After it the same data is deleted, at the latest one month after your request. We keep the numbers of the profile and of the guest histories in it, and the date of the deletion, for 13 months, without your address, only to delete this data again if a restored backup brings it back. We cannot find the data of a guest this way. Your request stays in the support mailbox until you ask us to delete it. [How to request deletion](https://ustami.org/delete-profile)
- **Signing out** deletes the session key, drafts and recordings from this device. Your history stays in your profile.
- **Signing out other devices.** On iPhone and iPad, tap **Sign out other devices** in **Settings**. Their session keys stop working, and the history stays in your profile. Drafts and recordings already on those devices stay there.
- **An ended session.** With a profile you sign in again and your history is back. If a guest session has ended, the app cannot reach the old history and says so instead of reporting it deleted. Drafts on your device stay until you choose to delete them.
- **Deleting the app** removes drafts and recordings from your device. On iOS the session key may stay in the keychain and connect a reinstalled app to the same history, so clear the history first if you want it gone.

Deletion in the app happens at once. No deletion can be undone. Your skill progress and the owner's statistics are calculated from what remains, and only the amounts spent on AI stay. A deleted attempt stays in database backups until they expire, for up to 13 months.

Your history stays on the server until you delete it. Without a profile Ustami can find your data only through the session key in your app.

## Why the data is processed

- To provide the service you use: sessions, attempts, scores, your history, answers to your reports and, if you create one, your profile.
- With your consent: sending letters and photos to OpenAI, and phrases to OpenAI and Google.
- In the legitimate interest of keeping the service working: request limits, the AI budget, security and aggregate statistics.

Depending on where you live, you may have the right to access, correct, delete, restrict or move your data, to object to processing, to withdraw consent and to complain to a data protection authority. The app shows your whole history, exports your decks as a file for Anki and lets you delete everything yourself. For other requests write to [info@yome.network](mailto:info@yome.network).

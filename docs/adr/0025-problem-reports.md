# ADR 0025. Problem reports from the apps

**Status: accepted and implemented.** Extends the emails of [ADR 0024](0024-email-profiles-and-learning-history.md) and the limits of [ADR 0008](0008-guest-access-and-api-abuse-controls.md). It is an exception to [ADR 0015](0015-pilot-platform-focus.md): the form appears on iOS and Android together, because the pilot needs to hear from learners on both.

A learner who meets a problem had no way to tell anyone from the app. A link to the email app would lose people who do not use one on the phone, and would leave out the version and the device.

## Decision

- **A short form inside the app.** The message is required. The email address is optional and serves only for the answer. In a profile it is filled in, visible and can be removed.
- **The form shows what is sent with the message:** the version of the app, the model of the device, its system and the language of the app. Answers and letters are never attached.
- **The server forwards the report to the support address and keeps no copy.** `POST /api/reports` sends an email through the same `Mailer` as the sign-in codes. `Reply-To` is the address of the learner. Only the usual record without content and address stays in `mail_delivery`.
- **No session is needed.** A report is not connected to a history, and a learner whose session has ended can still write.
- **Nothing typed is lost.** The text stays after a failed attempt, after closing the form and after opening an exercise, until the report is sent. Signing out removes it from the device. The form also shows the support address for the case when the server cannot be reached.

## Limits

- 10 reports an hour from one network and 30 a day for the whole server. The daily limit is part of the common email limit, so reports cannot use up the emails with sign-in codes. The administrator gets an alert when it is reached.
- A message has up to 4000 characters. It is inserted into the email as escaped text.

## Consequences

- The support address is in `USTAMI_SUPPORT_EMAIL`. Without it, or without the Resend settings, the form answers that the report could not be sent and offers the address. The address shown in the apps is a constant, so a fork changes both.
- Resend receives the report. The [privacy policy](../../PRIVACY.md) and the App Store answers describe it.
- There is no status of a report in the app and no screenshot attachment. We return to them if the pilot shows a need.

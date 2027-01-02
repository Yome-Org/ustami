# ADR 0024. Profiles by email code and the learning history

**Status: accepted and implemented.** Extends [ADR 0008](0008-guest-access-and-api-abuse-controls.md) and [ADR 0010](0010-pilot-infrastructure-and-data-lifecycle.md). Sign-in and the learning history work on iOS and Android alike, because a profile is meant to open the same history on another device.

A guest loses the history with the phone. A profile keeps it, but learning must stay possible without one, and a password would be one more thing to forget and to protect.

## Decision

- **A profile is an email address attached to a learner's history.** There is no password and no other personal field. Signing in and creating a profile are the same two steps: the address, then a six-digit code from an email.
- **A guest has everything except the second device.** Attempts, feedback, the score trend and the learning history work the same way. On the first launch the app asks once, offers both ways and starts a guest session only after the choice. Learners who already had a session are not asked.
- **The guest history joins the profile.** A new profile takes over the guest's identifier. When the address already has a profile, the guest's attempts and records of AI calls move to it. A task that both have opened stays new only in the attempt that opened it first. The history of one profile never joins another.
- **Signing in replaces the session key.** The guest key stops working. Signing out revokes the key of this device and removes drafts, recordings and the AI consent from it, while the history stays in the profile. A learner who lost a phone can sign out all other devices at once (`DELETE /api/sessions/others`). There is no list of devices, because it would need device names and activity dates that the server does not store. Deleting the profile removes the address, the history and the access of every device.
- **An ended session of a profile asks to sign in again.** Starting a guest silently would show an empty history. Drafts wait on the device.
- **Support can delete a profile without the app.** Somebody who lost the phone asks by email. The owner finds the address on `/admin/profiles` and deletes the profile with the same code as the app. The panel shows only the number of the profile and when it was created. The deletion takes this number and not the address, so repeating it after a lost answer cannot reach a new profile that the person has created since. The number is calculated from the identifier of the learner, so a profile that returns with any backup has the same one, and it is not stored. When a guest joins an existing profile, the number of the guest is kept with the profile, because a backup from before that sign-in has the same history under it. The panel shows these numbers before the deletion and refuses it if another guest has joined since. The identifier itself used to be a session key and is not shown. An email can be forged, so the person first repeats a code that we send to the address. The [instructions](../profile-deletion-requests.md) describe the steps. An agent key cannot do this.

## Codes

- A code lives for 15 minutes, works once and allows five mistakes. The next email to the same address is possible after 60 seconds, five an hour at most. Requests are also limited by network address.
- The answer does not say whether the address has a profile.
- Codes and unconfirmed addresses are kept only in the memory of the process, like the request counters. After a restart the learner asks for a new code. This holds while the pilot API runs as one process. With a second process they move to the database together with the counters.

## Emails

- Emails are sent through [Resend](https://resend.com/docs/api-reference/emails/send-email). Without `RESEND_API_KEY` and `USTAMI_MAIL_FROM` signing in answers `mail_unavailable` and guests are not affected.
- Templates are files of the API in `apps/api/src/main/resources/mail`, texts are in `mail/locales/<language>.json`. They have no images, tracking or external links. The admin page `/admin/emails` shows every template in every language, built by the same code as the emails themselves, and today's numbers.
- `mail_delivery` records the template, language, day and result of every email without the address. It holds the daily limit, 100 by default like the free Resend plan. A failure or a reached limit alerts the administrator through the same queue as the [AI budget](0009-ai-budget-and-admin-alerts.md).

## Learning history

- `GET /api/attempts` adds what every attempt changed: a mistake **found**, **repeated**, **practised** or **fixed**, with the quote and its correction. A skill is open, practised or fixed since a certain date.
- Everything is calculated from saved answers and reviews. Nothing extra is stored, so deleting an attempt also removes it from the history.
- "Fixed" means that a later letter used the skill correctly, not that a drill was solved. The number of letters that prove a mastered skill remains [open](README.md#open-decisions).

## Consequences

- The project now processes an email address, and Resend is one more recipient. The [privacy policy](../../PRIVACY.md) describes both. The apps offer deleting the profile, as the [App Store requires](https://developer.apple.com/support/offering-account-deletion-in-your-app/). Google Play also asks for a [way without the app](https://support.google.com/googleplay/android-developer/answer/13327111): the website explains at `/delete-profile` how to request deletion by email from the address of the profile and that nothing is deleted until the person confirms the request from there.
- When a guest joins an existing profile, analytics counts one learner instead of two, and the earliest mock becomes the first one. A closed period can change slightly.
- Whoever can read the mailbox can open the profile. For a study history this is an acceptable risk. Owner sign-in still needs MFA.

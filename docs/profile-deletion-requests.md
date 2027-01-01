# Requests to delete a profile by email

For the person who reads the support mailbox and has the owner key of the admin panel. Learners who still have the app delete the profile themselves in **Settings**, which is faster and needs no email.

The profile has to be deleted within one month of the request. The person is also told what was done within that month. [GDPR, Article 12](https://eur-lex.europa.eu/eli/reg/2016/679/oj)

## Steps

1. **Take the address the request came from.** That is the only address that counts. If the text names another one, ask the person to write from that address.
2. **Confirm that the request is real.** The sender of an email can be forged, so an email alone proves nothing. Write a new email to the address of the profile, do not use a reply address that differs from it. Put a random six-digit number into the email, a new one for every request:

   > You asked us to delete your Ustami profile. This removes your email address, your whole history and your decks, and it cannot be undone. To confirm, answer this email and repeat the number 000000. If you did not ask for this, do nothing, and your profile stays.

3. **Wait for the answer.** Continue only if it comes from the same address and repeats the number. Without an answer nothing is deleted. Ask once more after a week.
4. **Delete the profile.** Open **Profiles** in the admin panel, enter the address and press **Find**. Compare the address on the screen with the one in the email, tick the box and press **Delete the profile**.
5. **Check.** Press **Find** again. The panel has to say that no profile has this address.
6. **Answer the person.** Say that the profile is deleted and that backups with it expire after 13 months at the latest. If they ask for it, delete the emails as well.

## Special cases

- **No profile has the address.** Ask which address they signed in with. The data of a guest cannot be found by email. Tell them so, and that the app itself can delete it.
- **The server did not confirm the deletion.** Press **Find**. If the profile is still there, repeat step 4. A deletion is done completely or not at all.
- **The person signs in again later.** This creates a new, empty profile. It needs a new request.
- **The database was restored from a backup.** Repeat step 4 for every confirmed request that is newer than the backup.

Never delete a profile with SQL. The admin panel uses the same code as the app, which also removes decks, recordings and sessions and keeps the records of the AI budget correct. Do not copy addresses into issues, chats or this repository.

## What is deleted

The same as with **Delete profile** in the app. See [Deleting your data](../PRIVACY.md#deleting-your-data) and [ADR 0024](adr/0024-email-profiles-and-learning-history.md).

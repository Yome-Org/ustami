# Requests to delete a profile by email

For the person who reads the support mailbox and has the owner key of the admin panel. Learners who still have the app delete the profile themselves in **Settings**, which is faster and needs no email.

The profile has to be deleted within one month of the request. The person is also told what was done within that month. [GDPR, Article 12](https://eur-lex.europa.eu/eli/reg/2016/679/oj)

## Steps

1. **Take the address the request came from.** That is the only address that counts. If the text names another one, ask the person to write from that address.
2. **Find the profile at once.** Open **Profiles** in the admin panel, enter the address and press **Find**. Copy the profile number. It names this one profile: if the person deletes it and signs in again, the new profile has another number.
3. **Confirm that the request is real.** The sender of an email can be forged, so an email alone proves nothing. Write a new email to the address of the profile, do not use a reply address that differs from it. Put in the profile number and a random code of six digits, a new one for every request:

   > You asked us to delete your Ustami profile. This removes your email address, your whole history and your decks, and it cannot be undone. To confirm, answer this email and repeat the code 000000. If you did not ask for this, do nothing, and your profile stays.
   >
   > Profile number: 00000000-0000-0000-0000-000000000000

4. **Wait for the answer.** Continue only if it comes from the same address and repeats the code. Without an answer nothing is deleted. Ask once more after a week.
5. **Find the profile again and add it to the list of deletions.** Compare the profile number with the one in our email. Only if they are the same, write down the date, the profile number and all numbers of guests that the panel shows below it, without the address. These guests are the same person: their history was made without a profile and joined it at a sign-in. Keep the list outside the database and its backups, where only the people who can restore a backup have access. Remove an entry after 13 months, when no backup contains the profile anymore.
6. **Delete the profile.** Tick both boxes and press **Delete the profile**. If the panel says that another guest has joined, nothing is deleted yet: press **Find** and add the new number first.
7. **Answer the person.** Say that the profile is deleted and that backups with it expire after 13 months at the latest. If they ask for it, delete the emails as well. The list is enough to repeat the deletion.

## Special cases

- **No profile has the address.** Ask which address they signed in with. The data of a guest cannot be found by email. Tell them so, and that the app itself can delete it.
- **The profile number is not the one in our email.** The profile from the request is already gone, and the person has created a new one since. Do not delete it. Tell them that the earlier profile is deleted, and ask whether the new one should go too. That is a new request with a new code.
- **The server did not confirm the deletion.** Press **Delete the profile** again on the same page. This cannot reach another profile. If the page is closed, start again at step 5 and compare the number. If no profile has the address, the deletion worked. A deletion is done completely or not at all.

## After a restore from a backup

A backup brings back every profile that was deleted after it was made. Do this before learners can use the server again:

1. Take all entries of the list from the day of the backup on. What counts is the date of the deletion, not of the request.
2. Enter **every** number of an entry in **Profiles**, one after the other, and press **Find**. This includes the numbers of guests: if the backup is older than a sign-in, the history is still there as that of a guest, and the key on the device of the guest opens it again. Numbers are the same in every backup, whatever version of the server made it.
3. Delete what is found. The person has confirmed this already, so no new email is needed. If a number finds nothing, the backup does not contain it or it was deleted with the profile.
4. Check requests that were confirmed but are not on the list yet. They go on with step 5 above.

### Backups from before the migration `V16__joined_guests.sql`

**Never open the server to learners with such a backup.** The numbers of joined guests are recorded only since this migration. For a guest who joined earlier the list has no number, so nobody can tell this history from that of a guest who is still learning.

1. Make a new backup right after the migration, restore it into a separate database and check it. From then on this is the oldest backup the server may be opened with. A guest who joined before it is part of the profile there, so the list is complete.
2. Use older backups only in a closed database, for example to look for lost data, and remove them when they expire or earlier.
3. If no newer backup can be restored, keep the server closed. First decide how to treat all histories without a profile, for example delete every one of them, and test it on a copy.

Never delete a profile with SQL. The admin panel uses the same code as the app, which also removes decks, recordings and sessions and keeps the records of the AI budget correct. Do not copy addresses into issues, chats or this repository.

## What is deleted

The same as with **Delete profile** in the app. See [Deleting your data](../PRIVACY.md#deleting-your-data) and [ADR 0024](adr/0024-email-profiles-and-learning-history.md).

# ADR 0026. My phrases: decks, cards and spaced repetition

**Status: accepted. The first two steps are implemented on the server, on iOS and on Android.** Work starts before the end of the pilot, because the owner and the first testers can use it every day.

Verbs with prepositions and set phrases matter in Sprachbausteine and Schreiben. Learners who keep them in Anki write the sentences, explanations and audio themselves. Ustami can prepare a card from a word and later connect it with the learner's own mistakes and the exam.

The proposal of December 2026 had fixed intervals and no lists, decks or import. This version replaces it: a learner moves only if the schedule is as good as before and the existing decks can come along.

## Order of work

1. **The base.** Decks, the schedule, entering phrases, generated cards, audio and the review screen.
2. **Import and export of `.apkg`** with decks, fields, tags, media and progress, checked in both directions with files from Anki, among them decks in other languages than German. Cards scheduled by the older algorithm of Anki get their FSRS state from the history of answers. Ordinary and cloze cards are shown properly, complex templates in a simplified form, and JavaScript from a deck never runs. Imported decks are private, because the rights to them are unknown. The format is read by our own code, code of Anki is not copied.
3. **Phrases from the learner's own work.** After feedback on a letter the app suggests phrases from its corrections, later also from the texts and gaps of submitted tasks. The learner picks them with a tap, nothing enters a deck unasked, because a deck full of unwanted cards is soon abandoned. A wrong preposition or word becomes a card, word order stays with the exercises. The next letter checks the phrase by the rule of [ADR 0013](0013-open-ended-writing-cycle.md).
4. **Starter sets for more learners.** A learner with fewer than 10 cards chooses a level, A2, B1 or B2, and topics such as work, housing, health, studies or everyday speech. The sets are prepared once in every card language and reviewed before they are published, because everybody gets them. They open at once, cost nothing per learner and send nothing to OpenAI. Choosing the words needs a prompt of its own, the cards come from the existing one.

After step 2 we stop and look: do the first learners still open Anki, and do they come back to the cards in the second week? If they do not come back, we do not extend the feature.

Filtered decks, add-ons, a template editor, detailed statistics and shared decks are out of scope. Links to examples in videos, for example through YouGlish, may come later.

The screens ship together with the consent to send phrases to OpenAI and Google, the change of the [privacy policy](../../PRIVACY.md) and the new text of "Delete all history", which also removes decks. Both apps say the same, because a profile can be shared between them.

## Cards

- **Entering.** The screen shows one field, and "+" adds another. Pasted lines fill several fields. One request takes up to 10 phrases of up to 120 characters, one paid call writes all the cards, and a second one checks their options.
- **A generated card** has the meaning, the prepositions and cases it requires, an explanation, two examples with translations and an estimated level from A1 to C2. Verb forms, up to three other uses of the word with another construction, a typical mistake and a colloquial variant appear only when there is one. [ADR 0018](0018-spoken-register.md) describes the idea of the colloquial variant. An unknown word gets no card and is returned to the learner.
- **The front is a sentence with a gap**, and the learner recalls the missing part. For prepositions, conjunctions and similar words the card offers three options. The model marks the gap with brackets in the sentence, and the server checks that it stands there exactly once. For "warten auf" or "auf etwas warten" the gap is the preposition. The model often marks the verb instead, so the server moves the gap to the preposition if the sentence has it once as a separate word. It stays where it is if the same word clearly belongs to another part, as in "Ich habe an der Haltestelle daran gedacht". Options that do not fit the gap are left out, and the learner recalls the word without them. An app knows one right answer, so the server also removes options that are correct as well, such as "unter" for "leiden an" or "wenn" for "falls". It has a list of the common ones, which cannot be complete. Without a usable gap, or if the gap is the whole example or only a pronoun or an article, the card asks for the phrase by its meaning. A weak gap never costs the learner the card. The sentence is read aloud only after the answer, because it contains the missing part.
- **A second call checks the options.** The model that writes a card offers wrong words that are sometimes right, such as "für" in "Sie arbeitet bei Siemens", and a wording of the prompt does not prevent it. In a short second call it sees every finished sentence with each option and says whether a German could say it with the meaning of the translation. Only options that it calls wrong stay. If the server has moved the gap to the preposition of the phrase, the call also says whether this word belongs to the phrase, which the form alone does not show in "In Berlin hat er sich sofort verliebt". If not, the gap goes back to the word that the first call marked, usually the verb. The cards are saved without options before the check, so a failure, a used-up budget or a long wait costs only the options. A result that comes after the answer to the learner still reaches the cards. The check is not perfect, so the list of common pairs stays as a second net. On made-up sentences it removed every option that was right as well and kept every right preposition, but missed a quarter of the foreign ones, mostly "auf" in "Ich warte auf Station". Such a card still has one right answer.
- **The card language** is the language of meanings, explanations and translations: English, Russian or Ukrainian. It starts as the language of the app and can be changed where phrases are entered. A learner who uses the app in German has to choose before the first cards, because a German sentence with a German translation teaches nothing. The choice stays on the device and applies to new cards.
- **It is marked as made by AI** and can be edited or deleted. A learner may not notice a wrong explanation, so the interface must not present it as checked. The cards of a learner are private, nobody reviews them. The quality of the generator is checked on test phrases.
- **A note holds the content, a card has the schedule.** A generated note has one card. Imported notes can have several.
- **Imported decks can be in any languages**, for example Japanese with Czech translations. The app language, the card language and the exam do not restrict an import. Fields are kept as they are, in any script and direction, without translation or generation, and an export returns them unchanged. Scheduling and studying work as for every other card. Such cards play only the sound that came with the deck, because our voice is German. Generated phrases stay German, also in a deck that was imported.

## Import and export

- **The server reads the package**, so that Android and the website can use the same code later. An import is one transaction: either everything arrives or nothing changes. All three formats of `.apkg` are read, the current one and the two older ones. An export has the older format, which every current Anki opens.
- **Notes keep their fields, note types and media unchanged.** Only when two different files have one name, an export gives the second one another name, in the fields, templates and styles that use it. The server fills the templates, the way Anki does for ordinary cards, clozes, conditions, hints and readings above characters, and removes scripts, forms, frames and outside addresses. The app shows the result in a web view without JavaScript and without access to the network. Pictures, sounds and fonts come from the note only.
- **Dates stay as Anki promised them.** The FSRS state of a card is taken from Anki if it is there, otherwise calculated from the history of answers, and without a history estimated from the interval and the ease. The history comes along.
- **A note that is already here is recognised by its Anki identifier** and left unchanged with its progress. The same file can be imported again without duplicates, and deleted cards come back with it, also a single card of a note whose other cards stayed. Changes made in Anki later do not overwrite a note here.
- **An export contains the schedule, the history, the media and the FSRS state.** Our generated cards become ordinary Anki cards with their recordings. Anki does not change the schedule of cards it already has, so moving back with progress needs an empty profile or the deletion of the old cards in Anki. The app says that such cards keep their dates.
- **Limits.** A package has up to 200 MB and its database up to 300 MB unpacked. A learner has up to 50,000 notes, 500 decks in up to 10 levels and 200 MB of imported media, one media file up to 10 MB. One package takes up to 150,000 cards and 1,000,000 answers. A note with more than 300,000 characters is skipped and counted. One package at a time is worked on.

These parts are simplified:

- Templates that need JavaScript show what remains without it, or the plain fields if nothing remains.
- `{{Deck}}`, `{{Subdeck}}` and `{{tts}}` stay empty, formulas in LaTeX appear as their source, and image occlusion shows the picture without its masks.
- Answers from cramming and manual changes of dates are not stored.
- An imported note can be moved, tagged, paused and deleted, but its text is not edited in the app.
- A generated card that is exported and imported by another learner becomes an ordinary imported card.

[tools/anki-decks.py](../../tools/anki-decks.py) makes the test packages with Anki itself, with Japanese, Czech and Arabic cards, and opens our export in Anki.

## Schedule

- **FSRS-6 with its default parameters**, target retention of 90%, learning steps of 1 and 10 minutes and the answers Again, Hard, Good and Easy. Anki offers the same algorithm. It knows nothing about the exam and needs no model call.
- **The code is a small port of [py-fsrs](https://github.com/open-spaced-repetition/py-fsrs).** The latest release of java-fsrs, 1.0.0, has older parameters and differs in the formulas for Hard and for difficulty. A test compares our results with py-fsrs on 60 generated histories. [tools/fsrs-reference.py](../../tools/fsrs-reference.py) creates them.
- **Hard means that the learner remembered.** Learners who press it after forgetting get intervals that are too long, so the interface explains that Again is the answer for a forgotten card.
- **A study day ends at four in the morning** in the time zone of the device. A card answered in the evening is due the next morning and not 24 hours later.
- **Studying needs a connection.** The next card appears at once while the answer is being saved. If it is not saved, the app says so and keeps it until the next attempt, also after the study screen is closed or a guest signs in, and no further answers are taken meanwhile. An answer that still waits when the app quits is lost, and the card comes again.
- **The interval on a button is the one the learner gets.** The small random spread is fixed for the card and the number of the answer.
- **Every answer is stored** with its state, interval and time. The schedule can be recalculated, exported and later tuned to the learner.
- A deck and its subdecks have daily limits, 20 new cards and 200 reviews by default.

## Cost

- Cards take at most $0.20 of the daily $0.50 from [ADR 0009](0009-ai-budget-and-admin-alerts.md), so letters always keep the rest. A learner has 30 card requests a day, counted apart from the 20 calls for letters. The check of the options is paid from the same share and is not counted as a request of the learner.
- Before the prompt or the model changes, `./gradlew phraseCards` in `apps/api` writes cards for a list of phrases with the real model, so that people can compare them. Checks of the format do not find a wrong rule, so somebody reads the cards. Phrases named in the prompt are no evidence, the list needs others too.
- A card is generated once. Opening and repeating it is free, and so is a repeated request with the same identifier, even if it produced no card.

## Voice

- Cards use a synthetic voice, Google Chirp 3 HD through the European endpoint. [ADR 0022](0022-human-recordings.md) about human recordings stays in force for Hören.
- A recording is made at the first listening and stored with the note. The monthly limit of 500,000 characters is half of the free million, because all projects of a Google billing account share it. When it is reached, the administrator gets an alert and no new recordings are made until the next month.
- Eight voices with the accent of Germany are spread over the texts: Aoede, Kore, Leda and Zephyr are female, Charon, Fenrir, Orus and Puck are male. One text always has the same voice. A change of the list gives many texts another voice, and they are recorded and counted again at the next listening.
- The server signs in with the key of a service account. Without the key there are no recordings.
- **Without a recording the device reads the text.** When the limit is used up, Google fails, the server has no key or there is no connection, the app uses a German voice of the phone. It is free and sends the text nowhere, so a card without recordings is read without the consent for Google. It sounds simpler than the recordings and differs from phone to phone. On Android only voices that work offline are used, and a phone without a German one shows that the recording is not available. The next listening asks the server again. There is no second paid provider.
- Google has no monthly limit that stops this service, its own quotas count requests per minute. The quotas of the project are therefore set just above the need of the pilot, those of the other voice types to zero, and a budget alert reports the first cost. Only the limit of our server stops the spending of a month, so the key must not be used elsewhere.

## Data

- Decks, cards and answers move with the guest history into a profile. They are deleted with the whole history or the profile. A single deck or note can be deleted too.
- A card and its recordings belong to one learner and are not shared with others.
- Imported decks are stored like the learner's own cards and are sent neither to OpenAI nor to Google. Their media stay in the database until the last note of the import is deleted.
- Before learners move their decks here, the database needs working backups.

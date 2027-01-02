# ADR 0026. My phrases: decks, cards and spaced repetition

**Status: accepted. The first two steps are implemented on the server, on iOS and on Android.** Work starts before the end of the pilot, because the owner and the first testers can use it every day.

Verbs with prepositions and set phrases matter in Sprachbausteine and Schreiben. Learners who keep them in Anki write the sentences, explanations and audio themselves. Ustami can prepare a card from a word and later connect it with the learner's own mistakes and the exam.

The proposal of December 2026 had fixed intervals and no lists, decks or import. This version replaces it: a learner moves only if the schedule is as good as before and the existing decks can come along.

## Order of work

1. **The base.** Decks, the schedule, entering phrases, generated cards, audio and the review screen.
2. **Import and export of `.apkg`** with decks, fields, tags, media and progress, checked in both directions with files from Anki, among them decks in other languages than German. Cards scheduled by the older algorithm of Anki get their FSRS state from the history of answers. Ordinary and cloze cards are shown properly, complex templates in a simplified form, and JavaScript from a deck never runs. Imported decks are private, because the rights to them are unknown. The format is read by our own code, code of Anki is not copied.
3. **Phrases from the learner's own work.** After feedback on a letter the app suggests phrases from its corrections, later also from the texts and gaps of submitted tasks. The learner picks them with a tap, nothing enters a deck unasked, because a deck full of unwanted cards is soon abandoned. A wrong preposition or word becomes a card, word order stays with the exercises. The next letter checks the phrase by the rule of [ADR 0013](0013-open-ended-writing-cycle.md).
4. **New sets by topic.** The learner chooses a level and topics and picks phrases from a list. Topics of the app open ready sets, a topic of the learner's own is generated. This replaces the earlier plan, which had ready sets only for learners with fewer than 10 cards. [Details](#new-sets-by-topic)

After step 2 we stop and look: do the first learners still open Anki, and do they come back to the cards in the second week? If they do not come back, we do not extend the feature. Step 4 does not wait for this answer, because an empty tab gives a newcomer nothing to come back to.

Filtered decks, add-ons, a template editor, detailed statistics and shared decks are out of scope. Links to examples in videos, for example through YouGlish, may come later.

The screens ship together with the consent to send phrases to OpenAI and Google, the change of the [privacy policy](../../PRIVACY.md) and the new text of "Delete all history", which also removes decks. Both apps say the same, because a profile can be shared between them.

## Cards

- **Entering.** The screen shows one field, and "+" adds another. Pasted lines fill several fields. One request takes up to 10 phrases of up to 120 characters, and one paid call writes all the cards.
- **A generated card** has the meaning, the prepositions and cases it requires, an explanation, two examples with translations and an estimated level from A1 to C2. Verb forms, up to three other uses of the word with another construction, a typical mistake and a colloquial variant appear only when there is one. [ADR 0018](0018-spoken-register.md) describes the idea of the colloquial variant. An unknown word gets no card and is returned to the learner.
- **The front is a sentence with a gap**, and the learner recalls the missing part. For prepositions, conjunctions and similar words the card offers three options. The model marks the gap with brackets in the sentence, and the server checks that it stands there exactly once. Without a usable gap the card asks for the phrase by its meaning. The sentence is read aloud only after the answer, because it contains the missing part.
- **The card language** is the language of meanings, explanations and translations: English, Russian or Ukrainian. It starts as the language of the app and can be changed where phrases are entered. A learner who uses the app in German has to choose before the first cards, because a German sentence with a German translation teaches nothing. The choice stays on the device and applies to new cards.
- **It is marked as made by AI** and can be edited or deleted. A learner may not notice a wrong explanation, so the interface must not present it as checked. The cards of a learner are private, nobody reviews them. The quality of the generator is checked on test phrases.
- **A note holds the content, a card has the schedule.** A generated note has one card. Imported notes can have several.
- **Imported decks can be in any languages**, for example Japanese with Czech translations. The app language, the card language and the exam do not restrict an import. Fields are kept as they are, in any script and direction, without translation or generation, and an export returns them unchanged. Scheduling and studying work as for every other card. Such cards play only the sound that came with the deck, because our voice is German. Generated phrases stay German, also in a deck that was imported.

## New sets by topic

**Accepted in January 2027, not implemented yet.** The empty tab offers a new set as its first action, and learners who already have cards find it next to "Add phrases".

1. The learner chooses a level, A2, B1 or B2, and one or more topics. The level of the exam is preselected, and so is "Verbs with prepositions" for the first set.
2. The app shows a list of phrases with translations, without those already in the learner's decks. This is reliable only for cards made in Ustami. Notes from Anki can have the phrase in any field, with an article or inside a sentence, so some of them are not recognised and the learner unticks the phrase. With several topics the list takes phrases evenly from each.
3. The learner unticks what they know or do not want and keeps up to 30. Only these become cards, in a new deck or a chosen one.

**The topics** are the same on all three levels:

| Life in Germany | Language and exam |
| --- | --- |
| Work and colleagues | Verbs with prepositions |
| Finding a job and interviews | Phrases for letters |
| Housing and neighbours | Opinions, agreeing and disagreeing |
| Doctor and health | Everyday speech |
| Authorities and documents | |
| Studies and courses | |
| Family, children and school | |
| Shopping, orders and returns | |
| Transport and travel | |
| Free time and meeting people | |

**Ready sets.**

- Each topic has 30 phrases on each level: 42 sets with 1,260 phrases, and 3,780 cards in English, Russian and Ukrainian. All three levels are published together.
- They open at once, cost nothing per learner, have no daily limit and send nothing to OpenAI.
- One model writes the cards and a different one checks them, without a review by a person. The checking model first fills the gap without the answer. Then it checks the meaning, the case and preposition, the level, the translation and the spelling. Each pack contains a few damaged cards, and a review that misses one of them does not count. A card that fails is written again or left out. The rule for publication is in [ADR 0017](0017-content-review.md).
- The cards are still marked as made by AI, and a learner can edit or delete their own copy.
- They are prepared once with [a tool](../../tools/phrase-sets/README.md) outside the server and its daily budget. It adds stricter rules to the prompt of the server and refuses cards by rules in code, for example if the gap of "warten auf" is not "auf". At the token limit and the tariff of December 2026 the answers of the writing model cost about $3, the check comes on top.

**A topic of the learner's own**, for example "job interview in IT" or "caring for the elderly":

- The learner gets one such set a day. A list that failed does not count as this set. Calls that were paid or whose outcome is unknown are limited to three a day, and a failure without a cost is not one of them ([ADR 0009](0009-ai-budget-and-admin-alerts.md#what-is-implemented)). Going on with an earlier set is not a new one.
- One short call suggests about 40 phrases. The existing request then writes the chosen cards in packs of 10, and studying can begin after the first pack. Ten cards took 19 to 35 seconds in the tests.
- The calls for cards count towards the 30 requests of the learner, and all calls of a set, also the one for the list, towards the $0.20 a day for cards ([ADR 0009](0009-ai-budget-and-admin-alerts.md#what-is-implemented)). 30 cards cost at most about $0.025, so the daily amount covers about eight sets of all learners together in the worst case. If it runs out between two packs, the finished cards stay and the rest of the list waits for the next day.
- The decks are not sent to OpenAI: the server removes the phrases the learner already has after the answer.

**Going on with an unfinished set.** The server keeps the set, so it survives a restart of the app, and a guest's set moves to the profile on sign-in like the decks.

- The app chooses the identifier of the set before it asks for the list. The topic, the level and the card language are saved with the list. A repeated request with it returns the saved list and is not paid again.
- When the learner confirms the choice, the server saves the chosen phrases, the target deck and the division into packs, each with its own identifier. None of this changes afterwards.
- The app asks for the packs one after another through the existing request, always with the saved identifier. After a lost connection the server returns the cards that are ready or says that the pack is still being written. A pack is finished when its request is saved, even if a phrase got no card or the learner has since deleted one. Only if the server never received or saved the answer of the model is the pack paid for again.
- As long as packs are missing, **Phrases** shows the set with its progress and the actions to continue or to discard the rest. Nothing is generated without the learner's tap. A new topic is possible once the set is finished or discarded, within the daily limit.
- Deleting the target deck discards the rest of the set, and "Delete all history" removes it too. The server deletes the topic and the list when the set is finished or discarded. The finished cards stay in the deck.

**Consent for a topic.** A topic is free text and can say more about a person than a phrase, so the consent given for phrases does not cover it.

- The dialog, the switch in Settings and its explanation change in both apps, in all languages. They name what is sent: the topic, the level and the language for the list, then the chosen phrases for the cards. They ask the learner not to enter personal data as a topic.
- The apps remember which version of the text the learner agreed to. An earlier consent stays valid for cards and recordings. Before the first topic is sent, the app shows the new dialog, also to those who agreed before. Whoever declines keeps the earlier consent, and ready sets and their own phrases work as before.
- Withdrawing the consent in Settings withdraws both versions.
- [PRIVACY.md](../../PRIVACY.md) changes in the same release. It adds the topic, level and language to the data sent to OpenAI, and the topic and list to the data kept on the server, with the time of their deletion.

**To settle before the implementation:** where the sets and their translations are stored in the repository, and whether recordings of ready sets are shared between learners. Today every recording belongs to one learner, so popular sets would use up the monthly limit for the voice faster.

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

- Cards take at most $0.20 of the daily $0.50 from [ADR 0009](0009-ai-budget-and-admin-alerts.md), so letters always keep the rest. A learner has 30 card requests a day, counted apart from the 20 calls for letters.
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

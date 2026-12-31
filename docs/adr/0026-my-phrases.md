# ADR 0026. My phrases: decks, cards and spaced repetition

**Status: accepted. The server part of the first step is implemented, the iOS screens are next.** An exception to [ADR 0015](0015-pilot-platform-focus.md): work starts before the end of the pilot, because the owner and the first testers can use it every day.

Verbs with prepositions and set phrases matter in Sprachbausteine and Schreiben. Learners who keep them in Anki write the sentences, explanations and audio themselves. Ustami can prepare a card from a word and later connect it with the learner's own mistakes and the exam.

The proposal of December 2026 had fixed intervals and no lists, decks or import. This version replaces it: a learner moves only if the schedule is as good as before and the existing decks can come along.

## Order of work

1. **The base.** Decks, the schedule, entering phrases, generated cards, audio and the review screen on iOS.
2. **Import and export of `.apkg`** with decks, fields, tags, media and progress, checked in both directions with files from Anki. Cards scheduled by the older algorithm of Anki get their FSRS state from the history of answers. Ordinary and cloze cards are shown properly, complex templates in a simplified form, and JavaScript from a deck never runs. Imported decks are private, because the rights to them are unknown. The format is read by our own code, code of Anki is not copied.
3. **More learners.** A teacher checks a sample of generated cards, and the acceptable share of mistakes is agreed before the check. The case and preposition are compared with a reviewed list of verbs.
4. **The exam.** Phrases from corrections in letters and from texts of submitted tasks, and a check in the next letter by the rule of [ADR 0013](0013-open-ended-writing-cycle.md).

After step 2 we stop and look: do the first learners still open Anki, and do they come back to the cards in the second week? If they do not come back, we do not extend the feature.

Filtered decks, add-ons, a template editor, detailed statistics and shared decks are out of scope. Links to examples in videos, for example through YouGlish, may come later.

The first iOS screens ship together with the consent to send phrases to OpenAI and Google, the change of the [privacy policy](../../PRIVACY.md) and the new text of "Delete all history", which also removes decks.

## Cards

- **Entering.** The screen shows one field, and "+" adds another. Pasted lines fill several fields. One request takes up to 10 phrases of up to 120 characters, and one paid call writes all the cards.
- **A generated card** has the meaning, the prepositions and cases it requires, an explanation, two examples with translations and an estimated level from A1 to C2. Verb forms, up to three other uses of the word with another construction, a typical mistake and a colloquial variant appear only when there is one. [ADR 0018](0018-spoken-register.md) describes the idea of the colloquial variant. An unknown word gets no card and is returned to the learner.
- **The front is a sentence with a gap**, and the learner recalls the missing part. For prepositions, conjunctions and similar words the card offers three options. The model marks the gap with brackets in the sentence, and the server checks that it stands there exactly once. Without a usable gap the card asks for the phrase by its meaning. The sentence is read aloud only after the answer, because it contains the missing part.
- **It is marked as made by AI** and can be edited or deleted. A learner may not notice a wrong explanation, so the interface must not present it as checked.
- **A note holds the content, a card has the schedule.** A generated note has one card. Imported notes can have several.

## Schedule

- **FSRS-6 with its default parameters**, target retention of 90%, learning steps of 1 and 10 minutes and the answers Again, Hard, Good and Easy. Anki offers the same algorithm. It knows nothing about the exam and needs no model call.
- **The code is a small port of [py-fsrs](https://github.com/open-spaced-repetition/py-fsrs).** The latest release of java-fsrs, 1.0.0, has older parameters and differs in the formulas for Hard and for difficulty. A test compares our results with py-fsrs on 60 generated histories. [tools/fsrs-reference.py](../../tools/fsrs-reference.py) creates them.
- **Hard means that the learner remembered.** Learners who press it after forgetting get intervals that are too long, so the interface explains that Again is the answer for a forgotten card.
- **A study day ends at four in the morning** in the time zone of the device. A card answered in the evening is due the next morning and not 24 hours later.
- **The interval on a button is the one the learner gets.** The small random spread is fixed for the card and the number of the answer.
- **Every answer is stored** with its state, interval and time. The schedule can be recalculated, exported and later tuned to the learner.
- A deck and its subdecks have daily limits, 20 new cards and 200 reviews by default.

## Cost

- Cards take at most $0.20 of the daily $0.50 from [ADR 0009](0009-ai-budget-and-admin-alerts.md), so letters always keep the rest. A learner has 30 card requests a day, counted apart from the 20 calls for letters.
- Before the prompt or the model changes, `./gradlew phraseCards` in `apps/api` writes cards for a list of phrases with the real model, so that people can compare them. Checks of the format do not find a wrong rule, so somebody reads the cards. Phrases named in the prompt are no evidence, the list needs others too.
- A card is generated once. Opening and repeating it is free, and so is a repeated request with the same identifier.

## Voice

- Cards use a synthetic voice, Google Chirp 3 HD through the European endpoint. [ADR 0022](0022-human-recordings.md) about human recordings stays in force for Hören.
- A recording is made at the first listening and stored with the note. The monthly limit of 900,000 characters stays below the free million. When it is reached, the administrator gets an alert and new cards have no sound.
- Two voices take turns by text, and one text always has the same voice.
- The server signs in with the key of a service account. Without the key cards work without sound. There is no second provider for now.

## Data

- Decks, cards and answers move with the guest history into a profile. They are deleted with the whole history or the profile. A single deck or note can be deleted too.
- A card and its recordings belong to one learner and are not shared with others.
- Before learners move their decks here, the database needs working backups.

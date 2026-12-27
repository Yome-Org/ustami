# ADR 0026. My phrases: practising saved words and phrases

**Status: proposed.** To be decided after the pilot. Until then the [MVP](../../MVP.md) still leaves spaced repetition cards out, and [ADR 0015](0015-pilot-platform-focus.md) sets the order of work.

Verbs with prepositions and set phrases matter in Sprachbausteine and Schreiben. Learners meet them in corrections and texts, but the app has no place to keep and repeat them. General flashcard apps already repeat any list well. Ustami knows the learner's own mistakes and the exam, so the proposal starts there.

## The first version

- **"My phrases" is a section of Practice.** A phrase gets there in three ways: from a correction in letter feedback, from a text of a submitted task, or typed by hand. In a timed mock nothing can be saved before submission.
- **A card is short.** It has the meaning, the case or preposition the phrase needs, two or three sentences at B1 level, one typical mistake and audio. If another preposition changes the meaning, the card shows the contrast with an example.
- **Practice asks for the phrase.** The learner fills in the missing preposition or writes a sentence. A gap is checked with a key and needs no model call.
- **Repetition follows fixed intervals.** The starting point is 1, 3, 7 and 21 days, and a mistake returns the phrase to the first interval. The server calculates the dates by rules.
- **The next letter can confirm a phrase.** Feedback looks for a practised phrase in the same call and with the same rule as in [ADR 0013](0013-open-ended-writing-cycle.md): without a quote the result is `not_observed`. A solved gap alone does not count as mastered.

Importing long lists, shared decks, export and an adaptive repetition algorithm are not part of the first version.

## Correct explanations

A learner at B1 cannot notice a wrong explanation, and a generated card does not go through the [content review](0017-content-review.md).

- Phrases from our own tasks get cards prepared in advance and reviewed like other content. They open without a model call.
- For other phrases the model fills in a fixed schema. The case and preposition are compared with a reviewed list of verbs. If the verb is not in the list, the card says that this note has not been checked.
- A generated card is marked as made by AI. The learner can edit it, delete it or report a mistake, and sees what the report contains before sending it.
- Before release, a teacher checks a sample of generated cards. The acceptable share of mistakes is agreed before the check.

## Cost

- A card is generated once, when the learner asks for it, and then saved. Opening and repeating it is free.
- The call goes through the admission and accounting of [ADR 0009](0009-ai-budget-and-admin-alerts.md). Cards get their own share of the daily budget and their own learner limit, so that they cannot use up the money for letter feedback.

## Voice

- Cards may use a synthetic voice. The rule of [ADR 0022](0022-human-recordings.md) about human recordings stays in force for Hören.
- The first candidate is Google Chirp 3 HD, with Piper Thorsten High as the fallback. The [audio notes](../../content/telc-b1/audio/README.md#providers-and-fallback-voices) list the providers. Prices, quotas and terms are checked again before the choice. Only services whose terms allow use in a public app are considered.
- Audio is created once per sentence and stored. Synthesis has its own monthly limit. If it is unavailable, the card works without sound.

## Data

- Saved phrases and repetition results are new stored data. Until now the learning history has been calculated from attempts ([ADR 0024](0024-email-profiles-and-learning-history.md)). Phrases move with the guest history into a profile and are deleted with the whole history or the profile.
- Before release we decide what happens to a phrase when the attempt it came from is deleted.
- A typed phrase can contain personal details. The card and its audio belong to one learner. Only cards for phrases from our own content are shared.
- The present consent covers letters and photos. Sending phrases to OpenAI needs an extended consent, and a cloud voice adds a recipient. The [privacy policy](../../PRIVACY.md) changes before release.

## When to decide

We return to this after the pilot. Work starts if:

- participants come back to the existing drills, first of all to [prepositions](../../content/telc-b1/drills/praepositionen.json)
- participants say that they lack a place for words and phrases, and tell us what they use now
- letter feedback has been checked with the real model and its cost leaves room for another scenario

If learners do not return to the drills, a card generator is unlikely to change that, and the proposal is rejected or reduced to more written drills.

When it is accepted, the MVP scope, [AI.md](../../AI.md), the metric catalog and the privacy policy are updated in the same change. The feature appears on iOS first.

# Ready phrase sets

`tools/phrase-sets.mjs` prepares the [ready sets of phrase cards](../../docs/adr/0026-my-phrases.md#new-sets-by-topic), 30 cards for each topic and level. The result stays in `build/phrase-sets/`, which is not in Git. Storing the sets in `content/`, the translations into the other languages and serving them to the apps are separate steps.

```
node tools/phrase-sets.mjs b1 ru verbs offices speech
```

The command needs Java for the generator of the server and [Codex](https://developers.openai.com/codex/cli), signed in. Codex runs the same model as the server, so no API key is involved and nothing counts towards the daily budget of the learners. Run the same command again after each review until every set has 30 checked cards:

1. **Phrases.** The model suggests 70 phrases by [choose.md](choose.md) and [topics.json](topics.json). The code keeps those of the level, without repeats inside the topic and in the other sets of the language. When refusals have used up the spare phrases, it asks for another list and names the phrases that are taken.
2. **Cards.** `./gradlew phraseCards` writes them with the prompt, the schema and the checks of the server. The tool adds [stricter rules](rules.md) and, for a card that was refused, the reason.
3. **Checks without a model.** They run again on every start, so a new rule also reaches cards that were written before it. A card needs two examples and a gap that leaves at least three words of the sentence and is not only a pronoun or an article. A phrase with a preposition has to name it with its case in the pattern and ask for it with options, a verb that splits shows its present form, and prepositions with one case have it. Invisible characters and constructions that say nothing about the phrase are removed.
4. **Review.** The cards go into packs in `build/phrase-sets/<language>/<level>/review/`, mixed with three damaged ones. They are made from cards outside the pack, so a single new set is split into two packs, and cards wait if there are too few others. A model of another provider follows `instructions.md` in the folder of the pack, which comes from [review.md](review.md). It has to start without any other context, for example as a new agent for each pack.
5. **Result.** A review counts only if it is well formed, gives a reason for every `error` and `minor` and none for an `ok`, answered every question, has a verdict for every card and found every damaged one. Otherwise its cards go into a new pack. Where the reviewer did not choose the option of the card, or called another one correct as well, the card fails whatever the verdict says. A card that fails here or in the review gets three attempts in all, then it is left out and the next phrase takes its place. A card with minor remarks is written again as well, but it is kept and comes back if no later one passes.

Every set file names the version of these instructions and the model of the writer. Raise `VERSION` in the tool when the prompts or the checks change.

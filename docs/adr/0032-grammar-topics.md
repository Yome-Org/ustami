# ADR 0032. A list of grammar topics with results and practice

**Status: proposed.** Builds on [ADR 0029](0029-graded-short-practice.md) and [ADR 0030](0030-study-plan-and-readiness.md). Once accepted, it refines the rule of ADR 0029 that practice offers no choice of level. It comes to iOS and Android together, by [ADR 0015](0015-pilot-platform-focus.md).

Every sentence of the exercise bank names the rule it trains, and every rule has an explanation in all four interface languages. The learner sees that explanation only after an answer. They cannot look a rule up, see which rules they know, or practise just one of them. They also cannot tell which rules matter for speaking and which they will only ever read.

## Decision

- **Grammar is a list of topics, not of rules.** The bank has 139 rules, cut to fit the explanation after an answer: the passive alone has three. A topic joins the rules that a learner would look up together. The [draft](../review/grammar-rules/topics.md) has 95 topics. 76 of them come from the rules of the bank. The 12 rules about letters and forms of address stay out.
- **The list follows what textbooks teach, not what the bank happens to have.** A comparison with six grammar books and two exam inventories found [19 topics with a gap](../review/grammar-rules/topics.md#topics-with-a-gap), 12 of them on A1 to B1, such as possessives, *man* and *jemand*, and *lassen* with an infinitive. They belong to this decision and get rules and sentences of their own.
- **A topic has an explanation, typical mistakes, tips, examples, a level, its use in speech, a result and a button to practise it.** All texts are in every interface language.
- **The use in speech and the need for the exam are two different things.** One scale would mislead: the Präteritum of most verbs is hardly spoken, but learners meet it in the texts of telc B1.
- **The result is a percentage for each level of a topic**, calculated from the answers the server already has. Without enough answers there is no number.
- **Practice of a topic does not change the level of a skill.**
- **A wrong answer leads to its topic.** The explanation after an answer links to it. We expect more learners to come this way than through the list.
- **Nothing here calls a model while the app runs**, so the [AI budget](0009-ai-budget-and-admin-alerts.md) is not affected.

## The list

![The list and its filters](../review/grammar-rules/list.png)

**Grammar** opens from **Practice**, next to mixed practice and **My mistakes**. The topics are grouped by skill and ordered by level. The three topics of **Letter register** stand under **Style**: modal particles, nominal style and fixed pairs of noun and verb. The search finds the title, the German term and the words a topic is about, such as *weil*.

| Filter | Values |
| --- | --- |
| Level | A1 to C2, several at once. A topic has one level here, the one on which it begins |
| In speech | The four steps below, several at once |
| Only for the exam | Topics that begin at or below the level of the chosen exam. For telc B1 these are 62 of the 95 |
| Hide what I know | Leaves out topics with a full result of at least 90 percent on every level up to the exam |

Nothing is filtered at first. The filters stay on the device.

### Use in speech

| Step | Meaning | Example |
| --- | --- | --- |
| Essential | Everyday conversation does not work without it | Verb in second place, Perfekt |
| Common | Heard every day, but there is an easier way to say it | Um … zu and damit, passive |
| Rare | Native speakers use it now and then | Plusquamperfekt, Futur II |
| Mostly written | Hardly ever said, even by native speakers, but found in texts | Konjunktiv I, verbs with the genitive |

- The step is part of the content and has the same meaning on every level of a topic.
- The app shows it in words and with a symbol, never by colour alone.
- The steps are an editorial estimate. The app gives no frequencies, because we have not measured any.

The need for the exam is not written by hand. It follows from the level of the topic and the level of the exam, so a second exam needs no new data.

## The topic

![A topic, a mistake that leads to it and a topic above the exam](../review/grammar-rules/topic.png)

- The screen starts with the short explanation and a scheme of the sentence, then the result, typical mistakes, tips, examples and related topics. The button to practise stays at the bottom edge.
- **Examples are not taken from the bank.** Otherwise the learner would read the solution of an exercise before meeting it. The content check refuses an example that is also in the bank.
- A tip may say how people really speak. *Weil* with the verb in second place is common in conversation and a mistake in a letter, and the learner should know both.
- A topic above the level of the exam says that the exam does not need it. Practice stays available.

## The result in percent

**The result of a level is the share of right answers among the last ten in this topic on this level.**

- All short practice counts: a round on the topic, on a skill, mixed practice and **My mistakes**. Answers given before this feature count too, because `attempt_exercise` names the exercise and the exercise names its rule.
- Only the first answer to a question counts, because after it the learner has read the solution. Once every question of the topic on this level has been answered, the last ten answers of any kind count. This is the rule of the [skill bars](0030-study-plan-and-readiness.md#all-bars).
- With fewer than five answers there is no number, only "3 of 5 answers". Five to nine answers are a first estimate and are drawn lighter, as in Progress. Percentages are rounded to 5.
- The list shows the result of the level that the button would practise. The topic shows all its levels.
- **The number describes exercises and not free speech or letters.** The screen calls it "Your result" and not "mastered". A skill still needs a letter to reach 100 percent.
- The result does not enter the readiness for the exam, for the same reason as the skills: the same mistakes would count twice.

## Practice of a topic

- A round has up to ten questions of the topic on one level, new ones first. A level is offered from five questions. In the draft 74 of the 76 topics from the bank have at least one such level, and there are 156 such levels in total. **Apposition**, **Futur II** and the 19 topics with a gap appear once they have enough sentences. Until then the list leaves them out, because a topic without practice would look like a mistake.
- **The button suggests the level**: the learner's level of the skill or, if the topic has no questions there, the nearest one, the lower one first. A level with a full result of at least 90 percent is skipped in favour of the next one of the topic, up to the level of the exam. A learner who has not chosen where to start gets the first level of the topic.
- **The learner can choose another level of the topic.** ADR 0029 offers no choice, because a level picked too high brings only mistakes in everything that follows. Here the choice covers one round.
- **The levels of the skills stay as they are.** Nine right answers in one easy topic say little about the whole skill. Without this rule a learner could move **Cases and endings** up by practising nothing but the plural.
- Wrong answers join **My mistakes** and leave it as usual.

## What has to change

- **Content.** A file for each topic in `content/<exam>/grammar/`: `id`, `version`, `status`, `skill`, `speech`, its `rules`, the German term, the search words and the English texts. Translations join `locales/`. The level is not written down: it is the first one with at least five sentences. A rule belongs to one topic at most. The content check makes sure of it and names the rules without a topic. The list itself changes neither `rules.json` nor the bank, so their receipts stay valid.
- **Rules and sentences for the gaps.** They join the six skills: pronouns and numbers go to **Cases and endings**, particles to **Letter register**. Every changed file of the bank needs a new receipt. The new sentences also appear in practice of the skill and in mixed practice.
- **Review.** A topic gets a receipt like a task ([ADR 0017](0017-content-review.md)). `validated` is enough: one model writes, another one checks the explanation, the examples, the typical mistakes and the use in speech. A public server leaves out topics without a receipt.
- **`GET /api/grammar`** returns the topics of an exam in the language of the app, with the levels and results of the learner. One answer holds the list and the texts, so an opened list can be read without a connection.
- **`POST /api/attempts`** accepts `topic` and `level` for a drill. The attempt keeps the topic in a new column, and `practice` gets the value `topic`, which the check constraint of `V14__exercises.sql` does not allow yet.
- **`SkillLevels`** leaves out answers from rounds on a topic. A question first answered there is no longer new for the skill.
- **An exercise** names its topic, so that the explanation can link to it.
- **Older apps** do not know the value `topic`. By their code they show such a round from the history like mixed practice and offer a mixed round next. A test has to confirm it.
- **Metrics**: the share of learners who open a topic, whether they came from the list or from a mistake, and the share of opened topics that lead to a round. Their definitions join the catalog with the implementation.
- **Tests**: the result and the suggested level get fast tests. On each platform the list and the topic replace existing screenshots, so the test budget stays the same.

Nothing new about the learner is stored apart from the topic of an attempt, which is deleted with it.

## Order of work

1. **The list, the filters, the topic, the result and practice** on both platforms, with the 74 topics that can be practised today. A topic shows the explanations of its rules that exist. New are the titles, the use in speech and two or three examples for each topic.
2. **The 12 missing topics of A1 to B1**, each with a rule and at least ten sentences. They come before the longer texts, because learners need them from the first weeks and the exam expects them.
3. **Full texts for the 62 topics of A1 to B1**: one explanation instead of several short ones, the scheme, typical mistakes and tips. 21 of the levels offered up to B1 have fewer than ten questions, and 51 new sentences fill them.
4. **Everything from B2**: the 7 missing topics with at least ten sentences each, full texts for all 33 topics, and 126 sentences for the 36 levels that have five to nine.
5. **Topics in the plan.** ADR 0030 can then suggest a weak topic instead of a whole skill, and a mistake in a letter can lead to a topic. The feedback names only a skill so far.

Step 1 does not depend on the open steps of ADR 0030 and can come before them.

## Consequences

- **Most of the work is writing.** Every topic needs its text in four languages, and a wrong explanation harms more than a missing one. That is why the full texts come after the list and in two parts.
- **The list is not proven to be complete.** It was compared with tables of contents, not with chapters or course books, and no source names C2 as its level. A topic that learners search for and do not find is the best hint at the next gap.
- Until step 2 is done the list has no topic for possessives or the dative of pronouns. The app should not call it complete before that.
- New sentences make a level of a skill longer. A learner who had answered all its questions gets new ones again, and the next change of level follows those.
- Ten answers are few. A learner who really knows 70 percent of a topic reaches at least 90 percent by chance in about 15 of 100 cases. The number shows where to look and proves nothing.
- Rounds on a topic use up the same sentences as rounds on a skill. A learner who practises a lot by topic leaves fewer new questions to move the level of the skill, and after that only repeated ones can move it up.
- Questions about one topic in a row are easier than mixed ones, because the learner already knows which rule is meant. The result can therefore be too high after a round on the topic. Compare it in the pilot with the answers to the same topic in mixed practice.
- The use in speech can be disputed, and it differs by region: the Präteritum is more common in speech in the north. The texts of the topics say so where it matters.
- The grouping can change later. Results follow the rules of the exercises, so a rule that moves to another topic takes its answers along.

## Not part of this decision

- A general grammar course with an order of lessons. The list is for looking things up and for practice, and the plan decides what comes next.
- Explanations written by a model on request.
- Word formation. Textbooks have it, but ADR 0029 leaves it out as closer to vocabulary.
- Spelling and punctuation.

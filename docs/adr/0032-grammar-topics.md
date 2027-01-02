# ADR 0032. A list of grammar topics with results and practice

**Status: proposed.** Builds on [ADR 0029](0029-graded-short-practice.md) and [ADR 0030](0030-study-plan-and-readiness.md). Once accepted, it refines the rule of ADR 0029 that practice offers no choice of level. It comes to iOS and Android together, by [ADR 0015](0015-pilot-platform-focus.md).

Every sentence of the exercise bank names the rule it trains, and every rule has an explanation in all four interface languages. The learner sees that explanation only after an answer. They cannot look a rule up, see which rules they know, or practise just one of them. They also cannot tell which rules matter for speaking and which they will only ever read.

## Decision

- **Grammar is a list of topics, not of rules.** The bank has 139 rules, cut to fit the explanation after an answer: the passive alone has three. A topic joins the rules that a learner would look up together. The [draft](../review/grammar-rules/topics.md) has 96 topics. 77 of them come from the rules of the bank. The 12 rules about letters and forms of address stay out.
- **The list follows what textbooks teach, not what the bank happens to have.** A comparison with seven grammar books and two exam inventories found [19 topics with a gap](../review/grammar-rules/topics.md#topics-with-a-gap), 12 of them on A1 to B1, such as possessives, *man* and *jemand*, and *lassen* with an infinitive. They belong to this decision and get rules and sentences of their own.
- **A topic has an explanation, typical mistakes, tips, examples, a level, its use in speech, a result and a button to practise it.** All texts are in every interface language.
- **The use in speech and the need for the exam are two different things.** One scale would mislead: the Präteritum of most verbs is hardly spoken, but learners meet it in the texts of telc B1.
- **The level, the need for the exam and the practice on offer are three different things too.** The first two are written down for each topic. Only the third follows from the number of sentences, so new sentences never change what the app says about the exam.
- **Every question of a topic practises what the topic explains.** A rule that mixes two constructions is split before its topic appears. A topic that the bank covers only in part has a title that names just that part, so neither its result nor **Hide what I know** claims more than the learner has practised.
- **The result is a percentage for each level of a topic**, calculated from the answers the server already has. Without enough answers there is no number.
- **Practice of a topic does not change the level of a skill.**
- **A wrong answer leads to its topic.** The explanation after an answer links to it. We expect more learners to come this way than through the list.
- **Nothing here calls a model while the app runs**, so the [AI budget](0009-ai-budget-and-admin-alerts.md) is not affected.

## The list

![The list and its filters](../review/grammar-rules/list.png)

**Grammar** opens from **Practice**, next to mixed practice and **My mistakes**. The topics are grouped by skill and ordered by level. The three topics of **Letter register** stand under **Style**: modal particles, nominal style and fixed pairs of noun and verb. The search finds the title, the German term and the words a topic is about, such as *weil*.

| Filter | Values |
| --- | --- |
| Level | A1 to C2, several at once. A topic has one level here, the one on which it is first taught |
| In speech | The four steps below, several at once |
| Only for the exam | Topics that the chosen exam asks learners to use or to understand. For telc B1 these are 81 of the 96 |
| Hide what I know | Leaves out topics with a full result of at least 90 percent on every level up to the exam that can be practised. A topic without such a level stays |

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

### Level and need for the exam

**The level** is the lowest one on which a textbook teaches the topic or an exam asks for it. The number of sentences plays no part. *Dessen* and *deren* belong to B1 even though the bank has only one sentence for them there.

**The need for the exam** has three values:

| Value | Meaning | telc B1 |
| --- | --- | --- |
| Use | Learners should form it themselves in the letter, in Sprachbausteine or in Sprechen | 67 topics, such as Perfekt and nouns with prepositions |
| Understand | It is enough to understand it in texts and recordings | 14 topics, such as *deren* and reported speech |
| No | The exam does not need it | 15 topics, such as Futur II |

The rules apply in this order:

1. **A topic that a gap in Sprachbausteine tests has the value Use**, and its level is not above the level of the exam. The gap in *Angst* **vor** *den großen Maschinen* asks learners to choose the preposition, so understanding the noun is not enough. What counts is the gap itself. The rest of the letter is text to read, and a gap that asks only for a word, such as *erreichbar*, does not test the form behind it.
2. Any other topic up to the level of the exam has the value Use, unless there is a reason why understanding is enough, for example an inventory that says so.
3. Any other topic above the level of the exam has the value No, unless a published task contains it. Then it has the value Understand. This applies to eight topics.

For the draft all 400 gaps of our 40 Sprachbausteine tasks were read one by one. They moved three topics to Use on B1: nouns with prepositions, fixed phrases with a preposition (**im** *Voraus*) and fixed pairs of noun and verb (*Spaß* **gemacht**). The [draft](../review/grammar-rules/topics.md#levels-and-the-need-for-the-exam) gives the reason for each exception.

The value belongs to one exam. A second exam needs its own values, and it changes a level only if it asks learners to use a topic earlier.

## The topic

![A topic, a mistake that leads to it and a topic that is enough to understand](../review/grammar-rules/topic.png)

- The screen starts with the short explanation and a scheme of the sentence, then the result, typical mistakes, tips, examples and related topics. The button to practise stays at the bottom edge.
- **Examples are not taken from the bank.** Otherwise the learner would read the solution of an exercise before meeting it. The content check refuses an example that is also in the bank.
- A tip may say how people really speak. *Weil* with the verb in second place is common in conversation and a mistake in a letter, and the learner should know both.
- The topic says what the exam asks for: to use it, only to understand it, or neither. Practice stays available in all three cases.

## The result in percent

**The result of a level is the share of right answers among the last ten in this topic on this level.**

- **Only exercises of the bank count**, in every kind of round: on the topic, on a skill, in mixed practice and in **My mistakes**. Answers given before this feature count too, because `attempt_exercise` names the exercise and the exercise names its rule and its level.
- **Gaps from Sprachbausteine do not count.** Mixed practice and **My mistakes** repeat gaps that the learner got wrong in a task, such as **Je** *früher man kommt*. Such a gap has neither a rule nor a level. Its answer is always a repeated one too, because the learner has already seen the solution. The levels of the skills leave these gaps out for the same reason. They still close the mistake as they do today.
- Only the first answer to a question counts, because after it the learner has read the solution. Once every question of the topic on this level has been answered, the last ten answers of any kind count. This is the rule of the [skill bars](0030-study-plan-and-readiness.md#all-bars).
- With fewer than five answers there is no number, only "3 of 5 answers". Five to nine answers are a first estimate and are drawn lighter, as in Progress. Percentages are rounded to 5.
- The list shows the result of the level that the button would practise and names that level, as in **B1 · 70 %**. The level on which the topic begins is written as **From A2**, so the two cannot be confused. The topic shows all levels that can be practised.
- **The number describes exercises and not free speech or letters.** The screen calls it "Your result" and not "mastered". A skill still needs a letter to reach 100 percent.
- The result does not enter the readiness for the exam, for the same reason as the skills: the same mistakes would count twice.

## Practice of a topic

- A round has up to ten questions of the topic on one level, new ones first. **A level is available from five questions.** In the draft 76 of the 96 topics have at least one such level, and there are 157 such levels in total. The list shows only these topics, because a topic without practice would look like a mistake there. The other 20 join it once they have enough sentences.
- **The button suggests a level, and only among the available ones:**
  1. It starts from the learner's level of the skill. If that level is not available, it takes the nearest available one below, and if there is none below, the nearest one above. A learner who has not chosen where to start gets the lowest available level.
  2. While that level has a full result of at least 90 percent, it moves to the next available one, but not above the level of the exam. If there is none, it stays.

  Perfekt with *haben* or *sein* has 16 questions on A1, 17 on A2 and 3 on B1. A learner on B1 gets A2. *Je … desto* has questions only on B2, so the same learner gets B2.
- **The learner can choose another available level of the topic.** ADR 0029 offers no choice, because a level picked too high brings only mistakes in everything that follows. Here the choice covers one round.
- **The levels of the skills stay as they are.** Nine right answers in one easy topic say little about the whole skill. Without this rule a learner could move **Cases and endings** up by practising nothing but the plural.
- Wrong answers join **My mistakes** and leave it as usual.

### From a mistake to the topic

- **The explanation of every exercise whose rule belongs to a topic links to that topic**, even if the list does not show the topic yet. Seven topics have sentences but no level with five: possessives, *nicht brauchen zu*, relative clauses with *was*, *wo* and *wer*, *scheinen zu*, participial clauses, apposition and Futur II. Their sentences stay in practice of the skill and in mixed practice, so learners make mistakes in them.
- **Such a topic opens with its explanation and examples, but without a result and without the button.** In their place it says "No exercises for this topic yet". It joins the list as soon as one level has five questions, and no one has to switch it on.
- The 12 rules about letters and forms of address have no topic, so their exercises have no link.
- A gap from Sprachbausteine keeps the explanation of its task and has no link either. Step 5 of the order of work can add one.

## What has to change

- **Content.** A file for each topic in `content/<exam>/grammar/`: `id`, `version`, `status`, `skill`, `level`, `exam`, `speech`, its `rules`, the German term, the search words and the English texts. Translations join `locales/`. `exam` is `use`, `understand` or `no`. The available levels are not written down: the server counts the sentences. A rule belongs to one topic at most. The content check makes sure of it and names the rules without a topic.
- **Mixed rules.** Reading the bank showed [23 sentences](../review/grammar-rules/topics.md#sentences-that-change-their-rule) that practise something else than their topic. `comparison_clause`, for example, has five sentences with *je … desto* and three with *als* or *wie*. Without a split, a mistake with *als* would lower the result of **Je … desto** and lead to the wrong explanation. These sentences get a rule that fits, with its own explanation. They keep their `id`, skill and level, so earlier answers move with them and the levels of the skills do not change. Eight files of the bank and `rules.json` change and need new receipts.
- **Rules and sentences for the gaps.** They join the six skills: pronouns and numbers go to **Cases and endings**, particles to **Letter register**. Every changed file of the bank needs a new receipt. The new sentences also appear in practice of the skill and in mixed practice.
- **Review.** A topic gets a receipt like a task ([ADR 0017](0017-content-review.md)). `validated` is enough: one model writes, another one checks the explanation, the examples, the typical mistakes, the level, the need for the exam and the use in speech. For the need for the exam it looks at what each gap in Sprachbausteine tests and not only at whether a text contains the topic. It also reads every sentence of the topic's rules and asks whether the explanation answers it, because the content check cannot see a mixed rule. A new sentence in the bank is checked the same way. A public server leaves out topics without a receipt.
- **`GET /api/grammar`** returns the topics of an exam in the language of the app, with the available levels, the suggested level and the results of the learner. It also returns topics that have sentences but no available level. Their list of levels is empty and they have no suggested level, so the apps leave them out of the list and open them only from a mistake. The server suggests the level, so both apps show the same one. One answer holds the list and the texts, so an opened list can be read without a connection.
- **`POST /api/attempts`** accepts `topic` and `level` for a drill. The attempt keeps the topic in a new column, and `practice` gets the value `topic`, which the check constraint of `V14__exercises.sql` does not allow yet.
- **`SkillLevels`** leaves out answers from rounds on a topic. A question first answered there is no longer new for the skill.
- **An exercise** names its topic, so that the explanation can link to it. For a letter rule and for a gap from Sprachbausteine this field is empty.
- **Older apps** do not know the value `topic`. By their code they show such a round from the history like mixed practice and offer a mixed round next. A test has to confirm it.
- **Metrics**: the share of learners who open a topic, whether they came from the list or from a mistake, and the share of opened topics that lead to a round. Their definitions join the catalog with the implementation.
- **Tests**: the result and the suggested level get fast tests. They cover a level with one to four questions, a topic that can be practised only above the learner's level, and a topic with at least 90 percent on every level up to the exam. They also check that a level with six questions and a full result falls back to a first estimate when new sentences join it, that an answer to a gap from Sprachbausteine changes no result, and that a topic without an available level is returned with no levels and no suggestion. Another test adds sentences to a topic and expects its level and its need for the exam to stay the same. On each platform the list and the topic replace existing screenshots, so the test budget stays the same.

Nothing new about the learner is stored apart from the topic of an attempt, which is deleted with it.

## Order of work

1. **The split of the mixed rules**, which the results depend on. Then **the list, the filters, the topic, the result and practice** on both platforms, with the 76 topics that can be practised today. The pronouns start as **Personal pronouns in the accusative**, because all six sentences practise only that, and the text of the topic says that the dative is still to come. The seven topics that open only from a mistake are part of this step too. A topic shows the explanations of its rules that exist. New are the titles, the use in speech and two or three examples for each topic.
2. **The 12 missing topics of A1 to B1**, each with a rule and at least ten sentences. They come before the longer texts, because learners need them from the first weeks and the exam expects them. With the dative the topic of the pronouns becomes **Personal pronouns: mich, mir, ihm** and keeps its `id`. The new sentences are unanswered, so a learner who had hidden the topic by **Hide what I know** sees it again: the six earlier answers are no longer a full result.
3. **Full texts for the 73 topics of A1 to B1**: one explanation instead of several short ones, the scheme, typical mistakes and tips. Eleven of these topics, such as *je … desto* and nouns with prepositions, can be practised only from B2 or higher and need 107 sentences on B1. 22 more levels up to B1 have five to nine questions, and 57 new sentences fill them.
4. **Everything from B2**: the 7 missing topics with at least ten sentences each, full texts for all 23 topics, 120 sentences for the 36 levels that have five to nine, and 12 for apposition and Futur II, which have only four each on C1.
5. **Topics in the plan.** ADR 0030 can then suggest a weak topic instead of a whole skill, and a mistake in a letter or in a gap of Sprachbausteine can lead to a topic. The feedback on a letter names only a skill so far. The gaps need a topic in the task files, and with it new receipts for 40 tasks.

Step 1 does not depend on the open steps of ADR 0030 and can come before them.

## Consequences

- **Most of the work is writing.** Every topic needs its text in four languages, and a wrong explanation harms more than a missing one. That is why the full texts come after the list and in two parts.
- **The list is not proven to be complete.** It was compared with tables of contents, not with chapters or course books, and no source names C2 as its level. A topic that learners search for and do not find is the best hint at the next gap.
- Until step 2 is done the list has no topic for possessives and no dative of pronouns. The app should not call it complete before that.
- New sentences make a level of a skill longer. A learner who had answered all its questions gets new ones again, and the next change of level follows those.
- Ten answers are few. A learner who really knows 70 percent of a topic reaches at least 90 percent by chance in about 15 of 100 cases. The number shows where to look and proves nothing.
- Rounds on a topic use up the same sentences as rounds on a skill. A learner who practises a lot by topic leaves fewer new questions to move the level of the skill, and after that only repeated ones can move it up.
- Until step 3 a learner on B1 practises eleven topics of B1 with harder sentences: nine with sentences of B2, fixed pairs of noun and verb with C1 and fixed phrases with a preposition with C2. The button names the level, so they can see it.
- The level and the need for the exam are editorial too. Our own tasks show what they contain and test, but not everything an official exam may. A topic marked No or Understand gets a new value if an official mock exam contains it or tests it in a gap.
- Questions about one topic in a row are easier than mixed ones, because the learner already knows which rule is meant. The result can therefore be too high after a round on the topic. Compare it in the pilot with the answers to the same topic in mixed practice.
- The use in speech can be disputed, and it differs by region: the Präteritum is more common in speech in the north. The texts of the topics say so where it matters.
- The grouping can change later. Results follow the rules of the exercises, so a rule or a sentence that moves to another topic takes its answers along.

## Not part of this decision

- A general grammar course with an order of lessons. The list is for looking things up and for practice, and the plan decides what comes next.
- Explanations written by a model on request.
- Word formation. Textbooks have it, but ADR 0029 leaves it out as closer to vocabulary.
- Spelling and punctuation.

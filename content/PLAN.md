# The telc Deutsch B1 task pool

The public catalog has enough tasks for a new learner to take twenty written mocks without repeats. Each mock uses one task of each of the eight types and one letter topic. Practice also uses up new tasks of its type.

| Type | Checked | Source |
| --- | --- | --- |
| Lesen 1, 2, 3 | 20 each | Written for the project |
| Sprachbausteine 1, 2 | 20 each | Written for the project |
| Hören 1 | 20 | Deutsch im Blick |
| Hören 2 | 20 | 19 conversations from cba and one from the KIT podcast |
| Hören 3 | 20 | 100 announcements and tips from cba |
| Schreiben | 20 | Letter topics written for the project, four points each |
| Drills | 6 | Grammar practice outside the mock |
| Exercises | 2474 sentences for 5153 exercises | Written for the project |
| Reserve | 1 | One Hören 2 conversation above B1, not offered in the app |

## How the pilot pool was checked

The `codex-pilot-v1` receipts refer to specific file versions. Codex solved the Lesen and Sprachbausteine tasks from the text before comparing the answers with the keys and checked the alternatives. For drills it checked the answers, for Schreiben the situations, the register and whether the four points can be covered. Ambiguous options were clarified.

For Hören all statements and keys were compared with the transcripts of the chosen excerpts. All 61 exam and practice tracks and the sound check sample were decoded and run through local Vosk speech recognition (`vosk-model-small-de-0.15`). The recognised text was used to compare the content and the narrator's lines, and excerpts with a low match were checked by key words and their order in the recording. The narrator announces both plays of the interview in Hören 2 and the repeat of each of the five items in Hören 3. The hashes of released files are checked on download. [Format, sources and licences](telc-b1/audio/SOURCES.md)

This check gave the `validated` status. How intelligible the recordings are and how well the difficulty matches the real exam will be calibrated in the pilot, using learners' answers and people listening to the tracks.

### Exercise bank

In December 2026 Claude wrote the [exercises for short practice](README.md#exercises-for-short-practice): six skills on six levels, with rules in four languages.

| Level | A1 | A2 | B1 | B2 | C1 | C2 |
| --- | --- | --- | --- | --- | --- | --- |
| Sentences | 324 | 558 | 582 | 516 | 257 | 237 |
| Exercises | 697 | 1189 | 1214 | 1032 | 532 | 489 |

A separate agent that had not written the sentences reviewed the first 2195 of them in December 2026 under [ADR 0017](../docs/adr/0017-content-review.md). It first answered all 2360 questions without the keys and wrote down every option, typed word and word order it considered right. Only then did it see the keys, the notes and the rules.

- No key was wrong. In two sentences the reviewer had chosen another ending and withdrew it after the comparison.
- 63 questions had a second correct option, often because "sie" can mean she or they. 20 typed words and 17 word orders were right but not accepted. These sentences were changed or now accept the answer, and the changed ones were solved again without the keys.
- About 200 remarks concerned explanations, notes and levels. Rules were rewritten or added, notes were written, and 28 sentences moved to another level. The reviewer read the changed texts again.
- A script then compared every sentence in its final form with the answers given without the keys.

The bank then got 279 sentences and 16 rules for topics it had left out: the present tense, the imperative, Futur I, the present passive, both forms of the Konjunktiv, gender and plural, the use of articles, `kein` and `nicht`, and comparison. A separate agent reviewed them in the same way.

- No key was wrong. Two sentences had a wrong option that could pass as right, and one typed word was right but not accepted. These and five other sentences were changed.
- With the keys in sight it found eleven sentences in which another word could be corrected just as well, and 46 in which the pronoun could change instead of the verb: *Ich wohnt* becomes *Ich wohne* or *Er wohnt*. They got another wrong word or lost the format `fix`.
- Ten rules were incomplete or too broad and were rewritten. This time the reviewer read the rules in all four languages, and then the final text of the changed sentences and rules.
- A later reading found one more accepted form (*dünkler*, standard in Austria) and two rules that were still too broad: the endings of the Konjunktiv I and the dative of foreign plurals such as *Praktika*. The reviewer then searched all new sentences for other standard variants. Four typed forms with *würde* were added.

In January 2027 the 1082 older sentences with the format `fix` were read again, by the author and by a separate agent that did not see the author's list. The question was whether the sentence is already correct with the planted word, or becomes correct with the second word on offer. Such a word is also a wrong option in `choice`.

- 69 sentences got other wrong words. In some the key was only one of two right answers: *Er kommt nach Italien* was counted as a mistake for *aus Italien*, and *Unsere Eltern besuchen wir* for *uns*.
- Seven typed answers were added, rarer forms recorded as standard such as *dem Nachbar*.
- Four sentences with a first name and *Sie* stay as they are. Some workplaces use this form, but the skill teaches one consistent form of address. Six more remarks were about unlikely readings and were left out.
- The second review above was too strict about `fix`: a learner can put in only the two words on offer, so *Er wohnt* was never possible for *Ich wohnt*. 49 sentences had lost the format without need. They were read again and have it back.

The other 739 older sentences with `choice` were then read in the same way. The author marked 23, the agent 63, and 19 were on both lists.

- No key was wrong. 54 sentences got other wrong options: *Bis sie umgezogen ist, sehen wir uns selten* was counted as a mistake for *Seitdem*. *Wohnst du hier?* became *Seit wann wohnst du hier?*, because *Du wohnst hier?* is a correct question too.
- Older standard forms such as *schneller denn* and *je länger, je teurer* are no longer wrong options.
- 13 remarks led to no change. The options are possible only with another meaning or a rarer word order, and most of them are typical mistakes of learners: *aber* for *sondern*, *dass* for *ob*.

A later reading of these changes found two more problems.

- *Wenn er die Wahrheit wusste, wäre er enttäuscht* is possible when the speaker does not know whether he knew. The indicative is no longer on offer there or in two similar sentences.
- Some accepted forms seemed to contradict the rule shown after the answer, for example *kommen gehört*. Five sentences now have a note that names both forms. *Schneiden gelassen* and *reparieren gelassen* are not accepted: Duden shows the rarer *gelassen* only with *laufen*, and the two sentences practise the infinitive. *Niemand wusste es außer meinem Bruder* also got a new word order, because the sources show *außer mein Bruder* only after the main clause. The forms with *lassen*, *sehen*, *hören*, *verbleichen* and *Nachbar* were looked up in Duden, and *außer* in Duden and the IDS dictionary of connectors.

A reviewer of the website then found two more wrong options that can be right: *Ich trinke Tee, oder mein Bruder trinkt Kaffee* and *Trotzdem es regnet, gehen wir spazieren*. Later in January 2027 all 2100 sentences with wrong options were therefore read once more, in `choice` and `fix`. The author read them with the keys. Three separate agents first answered them without the keys and wrote down every option a careful speaker could accept. The base form in `hint` was left out of account, because the app shows it only in `input`.

- No key was wrong. 123 sentences were changed: 62 got other wrong options and 66 a situation in `context`, some of them both.
- 57 of them are about register. There the wrong option was often correct German that is only too direct or too informal, such as *Ich brauche sofort eine kurze Antwort*, and nothing told the learner to be polite or formal.
- *Trotzdem* is no longer a wrong option for *obwohl*, because Duden lists this use as colloquial.
- *Kennte*, *nennte* and similar forms are rare but correct forms of the Konjunktiv II. Their sentences now have a context in the past.
- Typical mistakes that the standard language rejects stay, although people say them: *weil ich bin krank*, *größer wie ich*, *dem Tourist*, the Perfekt after *nachdem* with a main clause in the past, and *Nehm eine Jacke mit*.
- The same agents then answered the changed sentences without the keys and read all 24 changed files in full with the keys, notes and rules. They found 15 sentences that rejected a natural word order, three that accepted an unnatural one and four that rejected a correct typed word. These were corrected as well.
- A fourth agent that had not seen the bank before answered the final form of the changed sentences without the keys, compared it with the keys and read every changed order, typed word and note. It found no second right answer.
- A reading of the pull request still found one: *Die Schüler, die Eltern zugestimmt haben* is correct when *Eltern* is a dative without an article. The same reading found a rejected word order, *die Prüfung hat er deswegen bestanden*, and a hint that asked for the Konjunktiv II where the Konjunktiv I is accepted too. Four sentences with *als* now name both forms. Another agent then read the four files concerned in full, first without the keys. It found one more rejected word order and the rejected form *wäret*, and both are accepted now. It also called 14 accepted orders marked, such as *ein Haus nächstes Jahr zu bauen*. They stay accepted, because rejecting a correct sentence does more harm.
- A second reading of the pull request found three rejected orders with a phrase after the verb, such as *Er hat seine Freunde eingeladen zum Essen*. According to the IDS grammar, phrases with a preposition often stand there. An agent graded all 76 such orders of the bank without knowing which were proposed. The grammatical ones are accepted from B1 on, and the note marks them as less common. The goal of a movement, a place with *sein* and short subordinate clauses that look like a main clause are still rejected there.
- Two other agents then read the 12 files concerned in full, first without the keys. They found more rejected orders and two wrong options that were right: *Er lernt viel, damit besteht er die Prüfung* is correct when *damit* is an adverb. In one sentence every order had become correct, so it was replaced, and the validator now rejects such exercises. Four rules that were too strict for accepted answers were reworded, among them the one about *deshalb* and *deswegen*.
- The owner then decided that rare orders do not count on A1 and A2, because these levels practise the basic order: *Ich stehe auf um sieben Uhr* is rejected there. The author and an agent separately graded all 80 additional orders of these levels, and another agent then read the four files concerned in full. The 37 orders that two of them called rare are no longer accepted, some of them from before this re-read, such as *Ich habe nicht das Buch gelesen*. Where they disagreed, as with *Ich fahre morgen nach Köln mit dem Zug*, the order still counts.
- Some shared rules in `rules.json` do not name every word they are used for, such as *soweit ich weiß* or *dadurch, dass*. They stay for now, because a change to a rule needs a new review of every file that uses it.

Word formation is still missing.

The receipts carry the profile `claude-opus-5-6-adr-0017-v1`. The author and the reviewer are models of the same family, so they can share a blind spot, and apart from the forms named above the reviewer judged usage from memory without a dictionary. The Russian, Ukrainian and German texts of the rules in the first bank have not been reviewed by anyone but the author. No person has checked the bank, and the levels have not been calibrated on learners' answers.

### English explanations

The review above covered explanations in Russian. The repository then moved to English: the reviewed Russian texts became the translation in `telc-b1/locales/ru.json`, and another model translated them into English. A script confirmed that German texts, options, keys and recordings had not changed, and that every quotation from a Lesen or Hören text appears word for word in the passage, the transcript or the options. Receipts for these versions carry the profile `codex-pilot-v1+en-explanations-v1`. No independent reviewer has read the English wording of these versions yet. Tasks whose English explanations were corrected later are solved and reviewed again under [ADR 0017](../docs/adr/0017-content-review.md). Their receipts carry the profile `codex-gpt-6-adr-0017-v1`.

### Shorter silence in Hören

In December 2026 the silence after the texts was cut to one second in all 61 tracks. A script removed only silent AAC packets without encoding the sound again. The decoded samples of every new track are identical to the earlier one apart from the removed digital silence. Statements, keys, explanations and transcripts did not change and were not reviewed again. Receipts for these versions add `claude-silence-cut-v1` to the earlier profile.

### German and Ukrainian explanations

In December 2026 a model translated the explanations from the reviewed Russian texts into German and Ukrainian, see `telc-b1/locales/de.json` and `uk.json`. A script copied the German quotations over word for word, and the validator confirmed that every published task is covered. No person has reviewed these texts yet.

### Classified ads in Lesen 3

In December 2026 Codex revised 131 of the 240 ads and two situations, then compared all 200 answers with the texts again. Receipts for these versions carry the profile `codex-lesen-3-ad-realism-v1`. The same pass wrote and checked the changes, so it was not independent of them.

Claude, a different model, then read all 20 tasks with the keys visible. It found a possible second answer in `anzeigen-reise`, a repeated phrase in `anzeigen-mai` and an ad in `anzeigen-wohnen` whose headline the app split in the wrong place. It corrected all three and read these tasks again. Their receipts carry `codex-lesen-3-ad-realism-v1+claude-lesen-3-fixes-v1`. A script confirmed that the keys had not changed and that every quotation in the explanations appears in the task. This review did not solve the tasks without the keys, and no person has reviewed the revised texts yet.

## How we check new tasks

1. **Draft.** Choose a topic and write the texts, items and explanations in the [project format](README.md).
2. **Sound.** For Hören choose a recording with a suitable licence, cut an excerpt, and check the transcript and the instructions on the finished track.
3. **Content.** Solve the tasks before comparing with the keys and check the alternatives. A mismatch with the key, a second suitable answer or an unclear excerpt needs a fix.
4. **Repeats.** Compare the new texts and options with the pool, so that tasks stay different.
5. **Publication.** Attach a [receipt](../docs/adr/0017-content-review.md) to the task version. An independent automated review gives `validated`, a review by a person gives `reviewed`.

For new recordings, extend the range of voices and sources from the [Hören catalog](telc-b1/audio/SOURCES.md#candidates-for-new-tasks). Conversations that are too hard stay in reserve and are not offered in the app.

# Topics proposed for the grammar list

The draft behind [ADR 0032](../../adr/0032-grammar-topics.md): 96 topics. The exercise bank covers 77 of them, and [19 have a gap](#topics-with-a-gap). Together they use 127 of the 139 rules in `content/telc-b1/exercises/rules.json`.

- **Level** is the lowest one on which a textbook teaches the topic or an exam asks for it. It does not depend on the number of sentences. [Eleven levels](#levels-and-the-need-for-the-exam) differ from the bank.
- **telc B1** says what the exam asks for: to use the topic, only to understand it, or neither.
- **Sentences by level** counts the [exercise bank](../../../content/README.md) on 2 January 2027, after the [mixed rules](#sentences-that-change-their-rule) have been split. A level with fewer than five sentences stands in brackets, because the topic cannot be practised on it yet.

The columns "Level", "telc B1" and "In speech" are a first estimate by a model and have not been reviewed. With the implementation the topics move to `content/`, and this file is no longer updated.

## Word order

| Topic | German term | Level | telc B1 | In speech | Sentences by level | Rules |
| --- | --- | --- | --- | --- | --- | --- |
| Verb in second place | Verbzweitstellung | A1 | Use | Essential | A1 13, B2 10, C1 7, C2 8 | `verb_second`, `adverbial_first`, `emphasis_first` |
| Questions | Fragesätze | A1 | Use | Essential | A1 24 | `yes_no_question`, `w_question`, `question_word` |
| Separable verbs | Trennbare Verben | A1 | Use | Essential | A1 6, A2 11 | `separable` |
| Nicht and kein | Negation | A1 | Use | Essential | A1 9, A2 13, B1 6 | `negation`, `kein_nicht` |
| Clauses with weil, dass, wenn | Nebensätze | A2 | Use | Essential | A2 42, B1 24, B2 10, (C1 2), (C2 2) | `subordinate`, `weil_dass`, `clause_first` |
| Indirect questions | Indirekte Fragen | A2 | Use | Common | A2 20, B1 8 | `indirect_question`, `ob_question` |
| Order of time, reason and place | Angaben im Mittelfeld | A2 | Use | Common | A2 10, B1 7 | `time_place` |
| Dative and accusative together | Zwei Objekte | A2 | Use | Essential | A2 21, B1 8 | `two_objects`, `dat_object` |
| Infinitive with zu | Infinitiv mit zu | B1 | Use | Essential | B1 14, B2 9, C1 5, (C2 3) | `zu_infinitive` |
| Relative clauses | Relativsätze | B1 | Use | Essential | B1 22, B2 14 | `relative_clause`, `rel_pronoun` |
| Participles as adjectives | Partizipien als Adjektive | B1 | Understand | Common | B2 11 | `adj_participle` |
| Long attributes before a noun | Erweiterte Partizipialattribute | C1 | No | Mostly written | C1 10, C2 5 | `participial`, `adj_complex` |
| However hard it is: so … auch, mag | Irrelevante Bedingungen | C1 | No | Rare | C1 7, C2 9 | `concessive_order` |

## Cases and endings

| Topic | German term | Level | telc B1 | In speech | Sentences by level | Rules |
| --- | --- | --- | --- | --- | --- | --- |
| Nominative and accusative | Nominativ und Akkusativ | A1 | Use | Essential | A1 26 | `nom_subject`, `acc_masc`, `acc_same` |
| Ein, der or no article | Artikelgebrauch | A1 | Use | Essential | A1 8, A2 8, B1 8 | `article_use` |
| Gender of nouns | Genus | A1 | Use | Essential | A1 12, A2 10, B1 6 | `noun_gender` |
| Plural of nouns | Plural | A1 | Use | Essential | A1 10, A2 18, B1 5 | `noun_plural`, `plural_dative` |
| Prepositions with one case | Präpositionen mit Akkusativ oder Dativ | A1 | Use | Essential | A1 6, A2 10, B2 8 | `acc_prep`, `dat_prep` |
| Verbs with the dative | Verben mit Dativ | A2 | Use | Essential | A2 17 | `dat_verb` |
| Two-way prepositions | Wechselpräpositionen | A2 | Use | Essential | A2 19 | `two_way` |
| Reflexive verbs | Reflexive Verben | A2 | Use | Essential | A2 7, B1 10 | `reflexive`, `reflexive_place` |
| Adjective endings | Adjektivdeklination | A2 | Use | Common | A2 23, B1 32, B2 12 | `adj_ein`, `adj_der`, `adj_zero`, `adj_plural` |
| Comparison | Komparativ und Superlativ | A2 | Use | Essential | A2 24, B1 19, (B2 3) | `comparative_form`, `comparative_ending`, `comparison` |
| Genitive | Genitiv | B1 | Use | Common | B1 9 | `gen_article` |
| Wegen, trotz, während | Präpositionen mit Genitiv | B1 | Use | Common | B1 16, B2 13 | `gen_prep`, `case_prep` |
| Nouns with -n: den Kollegen | n-Deklination | B1 | Use | Common | B1 9, B2 9 | `n_noun` |
| Nouns from adjectives | Nominalisierte Adjektive | B1 | Use | Common | B2 11, (C1 4) | `noun_adj` |
| Dessen and deren | Relativpronomen im Genitiv | B1 | Understand | Mostly written | (B1 1), B2 11, (C1 1) | `rel_gen` |
| Formal prepositions and their case | Präpositionen der Schriftsprache | C1 | No | Mostly written | (B2 1), C1 13, C2 12 | `gen_prep_formal`, `dat_prep_formal` |
| Verbs with the genitive | Verben mit Genitiv | C1 | No | Mostly written | C1 7, C2 9 | `verb_gen` |
| Adjectives that fix a case | Adjektive mit Kasus | C1 | No | Rare | (B1 2), C1 5, C2 8 | `adj_case` |
| Apposition | Apposition | C1 | Understand | Mostly written | (C1 4), (C2 3) | `apposition` |
| Eines Tages, meines Wissens | Adverbialer Genitiv | C2 | No | Rare | (B1 1), C2 5 | `adverbial_case` |

## Prepositions

| Topic | German term | Level | telc B1 | In speech | Sentences by level | Rules |
| --- | --- | --- | --- | --- | --- | --- |
| Prepositions of time | Temporale Präpositionen | A1 | Use | Essential | A1 11, A2 18 | `time_prep` |
| Prepositions of place | Lokale Präpositionen | A1 | Use | Essential | A1 20, A2 19 | `place_prep`, `place_position` |
| Mit, für, ohne, von | Grundpräpositionen | A1 | Use | Essential | A1 8, A2 13 | `basic_prep` |
| Verbs with prepositions | Verben mit Präpositionen | A2 | Use | Essential | A2 27, B1 46, B2 34, C1 18, C2 20 | `verb_prep` |
| Darauf, worauf | Pronominaladverbien | B1 | Use | Essential | B1 18 | `da_compound` |
| Adjectives with prepositions | Adjektive mit Präpositionen | B1 | Use | Common | B1 15, B2 12, C1 6, C2 5 | `adj_prep` |
| Nouns with prepositions | Nomen mit Präpositionen | B1 | Use | Common | (A2 1), (B1 1), B2 21, C1 9, C2 6 | `noun_prep` |
| Fixed phrases with a preposition | Feste Wendungen | B1 | Use | Common | (B2 3), C2 13 | `fixed_prep` |
| Prepositions in formal texts | Präpositionen im formellen Stil | B2 | Understand | Mostly written | B2 14, C1 6 | `formal_prep` |

## Tenses and verb forms

| Topic | German term | Level | telc B1 | In speech | Sentences by level | Rules |
| --- | --- | --- | --- | --- | --- | --- |
| Present tense | Präsens | A1 | Use | Essential | A1 35, A2 14 | `present_regular`, `present_irregular`, `present_vowel` |
| Modal verbs | Modalverben | A1 | Use | Essential | A1 16, A2 24 | `present_modal`, `modal`, `modal_past` |
| Imperative | Imperativ | A1 | Use | Essential | A1 8, A2 12, (B1 4) | `imperative_form`, `imperative` |
| Perfekt with haben or sein | Perfekt | A1 | Use | Essential | A1 16, A2 17, (B1 3), (C2 4) | `perfect`, `perfect_aux`, `aux_meaning` |
| Past participles | Partizip II | A1 | Use | Essential | A1 18, A2 35, B1 14, (C2 1) | `participle_regular`, `participle_irregular`, `participle_separable`, `participle_no_ge` |
| War, hatte, es gab | Präteritum häufiger Verben | A1 | Use | Essential | A1 10, A2 12 | `war_hatte`, `praet_common` |
| Present tense with seit | Präsens mit seit | B1 | Use | Essential | B1 10 | `present_since` |
| Futur I | Futur I | B1 | Use | Common | B1 10 | `future_werden` |
| Präteritum of other verbs | Präteritum | B1 | Understand | Mostly written | B1 38, B2 28, C1 12 | `praet_irregular`, `praet_mixed` |
| Plusquamperfekt | Plusquamperfekt | B1 | Understand | Rare | B1 14, B2 9 | `pluperfect` |
| Passive | Passiv | B1 | Use | Common | B1 28, B2 22, C1 5, (C2 3) | `passive`, `passive_present`, `passive_past` |
| Würde, wäre, hätte, könnte | Konjunktiv II | B1 | Use | Essential | B1 24, B2 10 | `konj2_present`, `konjunktiv` |
| Hätte gemacht, wäre gegangen | Konjunktiv II der Vergangenheit | B1 | Understand | Common | B2 21, C1 6, (C2 1) | `konj2_past` |
| Hat kommen müssen | Ersatzinfinitiv | B2 | Understand | Rare | B2 25, C1 13, C2 8 | `modal_perfect`, `double_infinitive` |
| Reported speech | Konjunktiv I | B2 | Understand | Mostly written | B2 10, C1 18, (C2 4) | `konj1_present`, `konj1_past` |
| Er soll gesagt haben | Subjektive Modalverben | C1 | No | Rare | C1 8, (C2 1) | `modal_subjective` |
| Futur II | Futur II | C1 | No | Rare | (C1 4), (C2 3) | `future_perfect` |
| Rare strong verbs | Seltene starke Verben | C2 | No | Mostly written | C2 17 | `praet_rare`, `participle_rare` |

## Connectors

| Topic | German term | Level | telc B1 | In speech | Sentences by level | Rules |
| --- | --- | --- | --- | --- | --- | --- |
| Und, aber, denn, sondern | Nebenordnende Konjunktionen | A1 | Use | Essential | A1 18, A2 8 | `coordinating` |
| Deshalb, trotzdem, dann | Konjunktionaladverbien | A1 | Use | Essential | A1 5, A2 15, B1 7 | `sequence`, `deshalb_trotzdem`, `connector_adverb` |
| Wenn or als | Wenn und als | A2 | Use | Essential | A2 15 | `wenn_als` |
| Um … zu and damit | Finalsätze | B1 | Use | Common | B1 12 | `purpose` |
| Bevor, nachdem, während | Temporalsätze | B1 | Use | Common | B1 16, B2 10, (C1 2), (C2 3) | `temporal` |
| Obwohl and dennoch | Konzessivsätze | B1 | Use | Common | B1 10, B2 7, (C1 4), C2 5 | `concessive` |
| Sodass, darum, folglich | Konsekutivsätze | B1 | Use | Common | B1 9, B2 10, C1 6, (C2 3) | `consequence` |
| Falls, sonst, es sei denn | Konditionalsätze | B1 | Use | Common | B1 8, B2 11, C1 5, (C2 4) | `condition` |
| Entweder … oder, zwar … aber | Zweiteilige Konnektoren | B1 | Use | Common | B1 18, B2 10, (C1 3), C2 5 | `two_part`, `two_part_order` |
| Da, nämlich, zumal | Kausalsätze | B1 | Use | Common | B2 7, C1 5, (C2 3) | `causal` |
| Je … desto | Proportionalsätze | B1 | Use | Common | B2 13 | `proportional`, `comparison_clause` |
| Indem, ohne dass, als ob | Modalsätze | B1 | Use | Common | B2 18, (C1 3), (C2 4) | `modal_clause`, `als_verb` |
| Während, hingegen, jedoch | Adversativsätze | B1 | Understand | Mostly written | B2 10, C1 6 | `adversative` |
| Conditions without wenn | Uneingeleitete Konditionalsätze | B2 | No | Mostly written | B2 11, C1 5, (C2 3) | `verb_first_condition` |
| Geschweige denn, nur dass | Einschränkung und Steigerung | C2 | No | Rare | (C1 3), C2 10 | `escalation`, `restriction` |

## Style

| Topic | German term | Level | telc B1 | In speech | Sentences by level | Rules |
| --- | --- | --- | --- | --- | --- | --- |
| Fixed pairs of noun and verb | Nomen-Verb-Verbindungen | B1 | Use | Common | (B1 1), (B2 2), C1 12, C2 12 | `verb_noun` |
| Nouns instead of clauses | Nominalstil | B2 | Understand | Mostly written | B2 7, C1 7, C2 6 | `nominal_style` |

## Topics with a gap

Textbooks and exam lists have these topics, and the bank trains them hardly or only in part. Their level comes from the [sources](#what-the-list-was-compared-with) too. **Personal pronouns** can already be practised, but only with the accusative. Until the dative is added, the topic is called **Personal pronouns in the accusative**.

| Topic | German term | Group | Level | telc B1 | In speech | Sentences by level | What is missing |
| --- | --- | --- | --- | --- | --- | --- | --- |
| Personal pronouns: mich, mir, ihm | Personalpronomen | Cases and endings | A1 | Use | Essential | A1 6 | The dative. The rule covers only the accusative |
| Mein, dein, sein, ihr | Possessivartikel | Cases and endings | A1 | Use | Essential | (A1 2) | The forms and their endings. The rule has two sentences |
| Dieser, jeder, welcher, derselbe | Demonstrativ- und Frageartikel | Cases and endings | A1 | Use | Essential | None | A rule and sentences |
| Man, jemand, etwas, einer, keiner | Indefinitpronomen | Cases and endings | A1 | Use | Essential | None | A rule and sentences |
| Numbers, ordinals and dates | Zahlwörter und Datum | Cases and endings | A1 | Use | Essential | None | A rule and sentences |
| The word es: es gibt, es regnet | Das Pronomen es | Cases and endings | A2 | Use | Essential | None | A rule and sentences |
| Hin and her, da and dort, raus and rein | Lokaladverbien | Prepositions | A2 | Use | Essential | None | A rule and sentences |
| Doch, mal, ja, eben | Modalpartikeln | Style | A2 | Use | Common | None | A rule and sentences |
| Lassen, gehen, hören with an infinitive | Infinitiv ohne zu | Tenses and verb forms | A2 | Use | Essential | None | A rule and sentences. The bank has only the Perfekt, in Hat kommen müssen |
| Nicht brauchen zu, haben zu, sein zu | Modale Infinitive | Tenses and verb forms | B1 | Use | Common | (B1 1) | A rule. One sentence stands under `negation`, others under further rules |
| Relative clauses with was, wo, wer | Relativsätze mit was, wo, wer | Word order | B1 | Use | Common | (B2 4), (C1 3) | A rule. Seven sentences stand under `relative_clause`, four on B2 and three on C1 |
| Die Tür ist geöffnet | Zustandspassiv | Tenses and verb forms | B1 | Use | Common | None | A rule and sentences |
| Sich lassen, -bar and other ways to avoid the passive | Passiversatzformen | Tenses and verb forms | B2 | Understand | Common | None | A rule. Single sentences stand under other rules |
| Das muss, dürfte, soll stimmen | Vermutungen mit Modalverben | Tenses and verb forms | B2 | Understand | Common | None | A rule and sentences. The bank has only guesses about the past |
| Wäre ich doch …, hätte ich bloß … | Irreale Wunschsätze | Tenses and verb forms | B2 | No | Common | None | A rule and sentences |
| Übersetzen or übersetzen: über-, um-, unter-, durch- | Trennbare und untrennbare Verben | Tenses and verb forms | B2 | No | Common | None | A rule and sentences |
| Aus Angst, vor Freude | Kausales aus und vor | Prepositions | B2 | Understand | Common | None | A rule and sentences |
| Scheinen, pflegen, drohen with zu | Modalitätsverben | Tenses and verb forms | C1 | No | Rare | (B2 1), (C2 1) | A rule. Two sentences stand under `zu_infinitive` |
| Participial clauses | Partizipialsätze | Word order | C1 | No | Mostly written | (C1 1), (C2 2) | A rule. Three sentences stand under `clause_first` |

Smaller points from the same sources belong to topics that exist, and their texts should cover them: *sich* and *einander* for each other (Reflexive verbs), *Annas Auto* (Genitive), *legen* and *liegen*, *stellen* and *stehen* (Two-way prepositions), *erst*, *schon* and *nur* (Doch, mal, ja, eben).

## Levels and the need for the exam

A topic up to B1 is to be used in the exam, and a topic above B1 is not needed. The topics below are exceptions, or their level differs from the first one with five sentences in the bank. DTZ is the Deutsch-Test für Zuwanderer (A2 to B1).

The 161 telc B1 tasks of this repository were checked in two ways:

- **The 400 gaps of the 40 Sprachbausteine tasks were read one by one.** A gap asks learners to use what it tests, so its topic gets Use and a level of B1 at most. What else stands in the letter counts only as text. A gap that tests a word, such as *erreichbar*, does not count for the topic the word is an example of.
- **All texts were searched for typical words and forms**, with the gaps filled in. The numbers of tasks are therefore a lower limit.

| Topic | Level | Bank starts | telc B1 | Why |
| --- | --- | --- | --- | --- |
| Participles as adjectives | B1 | B2 | Understand | In Duden A1 to B1. Five tasks, such as *der sprechende Vogel*. DTZ does not ask learners to form the Partizip I |
| Nouns from adjectives | B1 | B2 | Use | In DTZ (*Reisende*) and Duden A1 to B1 |
| Dessen and deren | B1 | B2 | Understand | In the index of Duden A1 to B1 as a relative pronoun. Two tasks in Lesen 1: *Kinder, deren Eltern …* |
| Hätte gemacht, wäre gegangen | B1 | B2 | Understand | In the index of Duden A1 to B1, not in DTZ. Two tasks |
| Da, nämlich, zumal | B1 | B2 | Use | *Da* is in DTZ and Duden A1 to B1. Four tasks have *nämlich* |
| Je … desto | B1 | B2 | Use | In DTZ and Duden A1 to B1 |
| Indem, ohne dass, als ob | B1 | B2 | Use | *(An)statt … zu* is in DTZ, *indem* in Duden A1 to B1. Five tasks have *ohne … zu* or *ohne dass* |
| Während, hingegen, jedoch | B1 | B2 | Understand | Clauses of contrast are in Hueber A1 to B1. Seven tasks have *jedoch* or *allerdings* |
| Präteritum of other verbs | B1 | B1 | Understand | DTZ asks learners only to understand the Präteritum of most verbs |
| Plusquamperfekt | B1 | B1 | Understand | DTZ asks learners only to understand it |
| Nouns with prepositions | B1 | B2 | Use | Gaps test *Angst* **vor** *den Maschinen*, *eine Frage* **zur** *Rechnung*, *Dank* **für** *Ihre Antwort* and *den Schlüssel* **für** *die Halle* |
| Prepositions in formal texts | B2 | B2 | Understand | *Außerhalb* is in DTZ. Three tasks have *innerhalb* or *außerhalb* |
| Reported speech | B2 | B2 | Understand | DTZ does not ask learners to form it. One task in Lesen 2: *im Notfall sei dann niemand da* |
| Fixed pairs of noun and verb | B1 | C1 | Use | Gaps test *Spaß* **gemacht** (twice) and *in* **Rente** *gehen*. Seven tasks have *Bescheid sagen*, *Bescheid wissen* or *zur Verfügung stehen* |
| Fixed phrases with a preposition | B1 | C2 | Use | Gaps test **im** *Voraus*, **per** *E-Mail* (twice) and **zum** *halben Preis* |
| Hat kommen müssen | B2 | B2 | Understand | One task in Sprachbausteine 2: *habe ich meine Tasche liegen lassen*. The gap asks for the word *liegen*, not for the form |
| Nouns instead of clauses | B2 | B2 | Understand | Nine tasks have short forms such as *Bei Regen fällt das Fest aus* |
| Sich lassen, -bar and other ways to avoid the passive | B2 | None | Understand | Seven tasks, such as *lässt sich öffnen* and *erreichbar*. One gap asks for the word *erreichbar*, not for the form |
| Das muss, dürfte, soll stimmen | B2 | None | Understand | Two tasks: *Es soll bald schneien* and *es soll noch regnen*. The gap in the second asks for the word *regnen*, not for the meaning of *soll* |
| Aus Angst, vor Freude | B2 | None | Understand | One task in Lesen 2: *vor Freude weint* |
| Apposition | C1 | Not enough | Understand | Four tasks, such as *Das Rote Haus, ein Verein aus der Nordstadt, …* and *am Freitag, dem 12. Juni, …* |

## Sentences that change their rule

A model read all sentences of the rules in this list and asked of each one whether the explanation of its topic answers it. 23 sentences practise something else than their topic. They get another rule before the list appears, and the table above already counts them there.

| Rule today | Topic they move to | What they practise | Sentences |
| --- | --- | --- | --- |
| `comparison_clause` | Comparison | Clauses with *als* and *wie* | `verb_order-b2-20`, `verb_order-b2-61`, `verb_order-b2-63` |
| `relative_clause` | Relative clauses with was, wo, wer | Relative clauses with *was*, *wer* and *wo(r)-* | `verb_order-b2-22`, `verb_order-b2-24`, `verb_order-b2-25`, `verb_order-b2-64`, `verb_order-c1-39`, `verb_order-c1-41`, `verb_order-c1-42` |
| `relative_clause` | Dessen and deren | Relative clauses with *dessen* | `verb_order-b2-23`, `verb_order-c1-40` |
| `concessive` | However hard it is: so … auch, mag | *So … auch*, *wie … auch* and *mag … auch* | `connectors-c1-22`, `connectors-c1-23`, `connectors-c2-6` |
| `clause_first` | Participial clauses | Participial clauses in front | `verb_order-c1-22`, `verb_order-c2-21`, `verb_order-c2-23` |
| `zu_infinitive` | Scheinen, pflegen, drohen with zu | *Scheinen* with *zu* | `verb_order-b2-50`, `verb_order-c2-36` |
| `negation` | Nicht brauchen zu, haben zu, sein zu | *Nicht brauchen zu* | `verb_order-b1-45` |
| `verb_prep` | Nouns with prepositions | *Angst vor*, a noun and not a verb | `prepositions-a2-32` |
| `konj2_past` | However hard it is: so … auch, mag | *Wie dem auch … mag* | `tenses-c2-35` |

Two rules are wide but practise one thing, so they stay whole and their topics say so in title and text: `subordinate` has the verb at the end after every such word and not only after *weil* and *dass*, and `consequence` has *darum* and *folglich* next to *sodass*.

## What the list was compared with

On 2 January 2027 the topics were compared with the tables of contents of seven grammar books and two exam inventories:

- Hueber, Übungsgrammatik für die [Grundstufe](https://shop.hueber.de/media/hueber_dateien/Internet_Inhaltsverz/Red7/978-3-19-107448-7_Inhalt.pdf) (A1 to B1), [Mittelstufe](https://shop.hueber.de/media/hueber_dateien/Internet_Inhaltsverz/Red7/978-3-19-011657-7_Inhalt.pdf), [für Fortgeschrittene](https://shop.hueber.de/media/hueber_dateien/Internet_Inhaltsverz/Red7/9783190074488_Inhalt.pdf) and [Oberstufe](https://shop.hueber.de/media/hueber_dateien/Internet_Inhaltsverz/Red7/978-3-19-207448-6_Inhalt.pdf)
- Duden, [Lern- und Übungsgrammatik Deutsch als Fremdsprache](https://shop.duden.de/media/f7/ea/51/1687343756/Leseprobe_9783411755202_Lern_und_%C3%9Cbungsgrammatik_Deutsch_als_Fremdsprache.pdf) (A1 to B1), contents and index
- two more grammars in the catalogue of the German National Library: [1](https://d-nb.info/1257720813/04), [2](https://d-nb.info/1220171182/04)
- the structures of [Goethe Start Deutsch 1](https://goethe.de/pro/relaunch/prf/et/Pruefungsziele_Testbeschreibung_A1_SD1.pdf) (A1) and of the [Deutsch-Test für Zuwanderer](https://www.goethe.de/resources/files/pdf209/dtz_pruefungshandbuch.pdf) (A2 to B1)

The comparison used the headings and not the chapters, and no course books. None of the sources names C2 as its level, so the list may still have gaps there.

## Not in the list

- The 12 rules about letters and forms of address: `du_sie`, `greeting_spoken`, `greeting_letter`, `closing`, `polite_request`, `polite_words`, `phrase_choice`, `subject_line`, `letter_order`, `letter_purpose`, `neutral_opinion`, `elevated_word`. They stay in the practice of **Letter register**.
- Word formation. The sources have it, but [ADR 0029](../../adr/0029-graded-short-practice.md) leaves it out as closer to vocabulary.
- Spelling and punctuation.

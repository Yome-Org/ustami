# Topics proposed for the grammar list

The draft behind [ADR 0032](../../adr/0032-grammar-topics.md): 95 topics. The exercise bank covers 76 of them, and [19 have a gap](#topics-with-a-gap). Together they use 127 of the 139 rules in `content/telc-b1/exercises/rules.json`.

The numbers count the sentences of the [exercise bank](../../../content/README.md) on 2 January 2027. A level with fewer than five sentences stands in brackets, because a topic cannot be practised on it yet. The first level without brackets is the level of the topic.

The column "In speech" is a first estimate by a model and has not been reviewed. With the implementation the topics move to `content/`, and this file is no longer updated.

## Word order

| Topic | German term | In speech | Sentences by level | Rules |
| --- | --- | --- | --- | --- |
| Verb in second place | Verbzweitstellung | Essential | A1 18, B2 10, C1 7, C2 8 | `verb_second`, `sequence`, `adverbial_first`, `emphasis_first` |
| Questions | Fragesätze | Essential | A1 24 | `yes_no_question`, `w_question`, `question_word` |
| Separable verbs | Trennbare Verben | Essential | A1 6, A2 11 | `separable` |
| Nicht and kein | Negation | Essential | A1 9, A2 13, B1 7 | `negation`, `kein_nicht` |
| Clauses with weil and dass | Nebensätze | Essential | A2 42, B1 24, B2 10, (C1 3), (C2 4) | `subordinate`, `weil_dass`, `clause_first` |
| Indirect questions | Indirekte Fragen | Common | A2 20, B1 8 | `indirect_question`, `ob_question` |
| Order of time, reason and place | Angaben im Mittelfeld | Common | A2 10, B1 7 | `time_place` |
| Dative and accusative together | Zwei Objekte | Essential | A2 21, B1 8 | `two_objects`, `dat_object` |
| Infinitive with zu | Infinitiv mit zu | Essential | B1 14, B2 10, C1 5, (C2 4) | `zu_infinitive` |
| Relative clauses | Relativsätze | Essential | B1 22, B2 19, (C1 4) | `relative_clause`, `rel_pronoun` |
| Participles and long attributes before a noun | Partizipialattribute | Mostly written | B2 11, C1 10, C2 5 | `participial`, `adj_participle`, `adj_complex` |
| However hard it is: so … auch, mag | Irrelevante Bedingungen | Rare | C1 5, C2 7 | `concessive_order` |

## Cases and endings

| Topic | German term | In speech | Sentences by level | Rules |
| --- | --- | --- | --- | --- |
| Nominative and accusative | Nominativ und Akkusativ | Essential | A1 26 | `nom_subject`, `acc_masc`, `acc_same` |
| Ein, der or no article | Artikelgebrauch | Essential | A1 8, A2 8, B1 8 | `article_use` |
| Gender of nouns | Genus | Essential | A1 12, A2 10, B1 6 | `noun_gender` |
| Plural of nouns | Plural | Essential | A1 10, A2 18, B1 5 | `noun_plural`, `plural_dative` |
| Prepositions with one case | Präpositionen mit Akkusativ oder Dativ | Essential | A1 6, A2 10, B2 8 | `acc_prep`, `dat_prep` |
| Verbs with the dative | Verben mit Dativ | Essential | A2 17 | `dat_verb` |
| Two-way prepositions | Wechselpräpositionen | Essential | A2 19 | `two_way` |
| Reflexive verbs | Reflexive Verben | Essential | A2 7, B1 10 | `reflexive`, `reflexive_place` |
| Adjective endings | Adjektivdeklination | Common | A2 23, B1 32, B2 12 | `adj_ein`, `adj_der`, `adj_zero`, `adj_plural` |
| Comparison | Komparativ und Superlativ | Essential | A2 24, B1 19 | `comparative_form`, `comparative_ending`, `comparison` |
| Genitive | Genitiv | Common | B1 9 | `gen_article` |
| Wegen, trotz, während | Präpositionen mit Genitiv | Common | B1 16, B2 13 | `gen_prep`, `case_prep` |
| Nouns with -n: den Kollegen | n-Deklination | Common | B1 9, B2 9 | `n_noun` |
| Nouns from adjectives | Nominalisierte Adjektive | Common | B2 11, (C1 4) | `noun_adj` |
| Dessen and deren | Relativpronomen im Genitiv | Mostly written | (B1 1), B2 10 | `rel_gen` |
| Formal prepositions and their case | Präpositionen der Schriftsprache | Mostly written | (B2 1), C1 13, C2 12 | `gen_prep_formal`, `dat_prep_formal` |
| Verbs with the genitive | Verben mit Genitiv | Mostly written | C1 7, C2 9 | `verb_gen` |
| Adjectives that fix a case | Adjektive mit Kasus | Rare | (B1 2), C1 5, C2 8 | `adj_case` |
| Apposition | Apposition | Mostly written | (C1 4), (C2 3) | `apposition` |
| Eines Tages, meines Wissens | Adverbialer Genitiv | Rare | (B1 1), C2 5 | `adverbial_case` |

## Prepositions

| Topic | German term | In speech | Sentences by level | Rules |
| --- | --- | --- | --- | --- |
| Prepositions of time | Temporale Präpositionen | Essential | A1 11, A2 18 | `time_prep` |
| Prepositions of place | Lokale Präpositionen | Essential | A1 20, A2 19 | `place_prep`, `place_position` |
| Mit, für, ohne, von | Grundpräpositionen | Essential | A1 8, A2 13 | `basic_prep` |
| Verbs with prepositions | Verben mit Präpositionen | Essential | A2 28, B1 46, B2 34, C1 18, C2 20 | `verb_prep` |
| Darauf, worauf | Pronominaladverbien | Essential | B1 18 | `da_compound` |
| Adjectives with prepositions | Adjektive mit Präpositionen | Common | B1 15, B2 12, C1 6, C2 5 | `adj_prep` |
| Nouns with prepositions | Nomen mit Präpositionen | Common | (B1 1), B2 21, C1 9, C2 6 | `noun_prep` |
| Prepositions in formal texts | Präpositionen im formellen Stil | Mostly written | B2 14, C1 6 | `formal_prep` |
| Fixed phrases with a preposition | Feste Wendungen | Rare | (B2 3), C2 13 | `fixed_prep` |

## Tenses and verb forms

| Topic | German term | In speech | Sentences by level | Rules |
| --- | --- | --- | --- | --- |
| Present tense | Präsens | Essential | A1 35, A2 14 | `present_regular`, `present_irregular`, `present_vowel` |
| Modal verbs | Modalverben | Essential | A1 16, A2 24 | `present_modal`, `modal`, `modal_past` |
| Imperative | Imperativ | Essential | A1 8, A2 12, (B1 4) | `imperative_form`, `imperative` |
| Perfekt with haben or sein | Perfekt | Essential | A1 16, A2 17, (B1 3), (C2 4) | `perfect`, `perfect_aux`, `aux_meaning` |
| Past participles | Partizip II | Essential | A1 18, A2 35, B1 14, (C2 1) | `participle_regular`, `participle_irregular`, `participle_separable`, `participle_no_ge` |
| War, hatte, es gab | Präteritum häufiger Verben | Essential | A1 10, A2 12 | `war_hatte`, `praet_common` |
| Present tense with seit | Präsens mit seit | Essential | B1 10 | `present_since` |
| Futur I | Futur I | Common | B1 10 | `future_werden` |
| Präteritum of other verbs | Präteritum | Mostly written | B1 38, B2 28, C1 12 | `praet_irregular`, `praet_mixed` |
| Plusquamperfekt | Plusquamperfekt | Rare | B1 14, B2 9 | `pluperfect` |
| Passive | Passiv | Common | B1 28, B2 22, C1 5, (C2 3) | `passive`, `passive_present`, `passive_past` |
| Würde, wäre, hätte, könnte | Konjunktiv II | Essential | B1 24, B2 10 | `konj2_present`, `konjunktiv` |
| Hätte gemacht, wäre gegangen | Konjunktiv II der Vergangenheit | Common | B2 21, C1 6, (C2 2) | `konj2_past` |
| Hat kommen müssen | Ersatzinfinitiv | Rare | B2 25, C1 13, C2 8 | `modal_perfect`, `double_infinitive` |
| Reported speech | Konjunktiv I | Mostly written | B2 10, C1 18, (C2 4) | `konj1_present`, `konj1_past` |
| Er soll gesagt haben | Subjektive Modalverben | Rare | C1 8, (C2 1) | `modal_subjective` |
| Futur II | Futur II | Rare | (C1 4), (C2 3) | `future_perfect` |
| Rare strong verbs | Seltene starke Verben | Mostly written | C2 17 | `praet_rare`, `participle_rare` |

## Connectors

| Topic | German term | In speech | Sentences by level | Rules |
| --- | --- | --- | --- | --- |
| Und, aber, denn, sondern | Nebenordnende Konjunktionen | Essential | A1 18, A2 8 | `coordinating` |
| Deshalb and trotzdem | Konjunktionaladverbien | Essential | A2 15, B1 7 | `deshalb_trotzdem`, `connector_adverb` |
| Wenn or als | Wenn und als | Essential | A2 15 | `wenn_als` |
| Um … zu and damit | Finalsätze | Common | B1 12 | `purpose` |
| Bevor, nachdem, während | Temporalsätze | Common | B1 16, B2 10, (C1 2), (C2 3) | `temporal` |
| Obwohl and dennoch | Konzessivsätze | Common | B1 10, B2 7, C1 6, C2 6 | `concessive` |
| Sodass, so … dass | Konsekutivsätze | Common | B1 9, B2 10, C1 6, (C2 3) | `consequence` |
| Falls, sonst, es sei denn | Konditionalsätze | Common | B1 8, B2 11, C1 5, (C2 4) | `condition` |
| Entweder … oder, zwar … aber | Zweiteilige Konnektoren | Common | B1 18, B2 10, (C1 3), C2 5 | `two_part`, `two_part_order` |
| Da, nämlich, zumal | Kausalsätze | Common | B2 7, C1 5, (C2 3) | `causal` |
| Je … desto | Proportionalsätze | Common | B2 16 | `proportional`, `comparison_clause` |
| Indem, ohne dass, als ob | Modalsätze | Common | B2 18, (C1 3), (C2 4) | `modal_clause`, `als_verb` |
| Conditions without wenn | Uneingeleitete Konditionalsätze | Mostly written | B2 11, C1 5, (C2 3) | `verb_first_condition` |
| Während, hingegen, jedoch | Adversativsätze | Mostly written | B2 10, C1 6 | `adversative` |
| Geschweige denn, nur dass | Einschränkung und Steigerung | Rare | (C1 3), C2 10 | `escalation`, `restriction` |

## Style

| Topic | German term | In speech | Sentences by level | Rules |
| --- | --- | --- | --- | --- |
| Nouns instead of clauses | Nominalstil | Mostly written | B2 7, C1 7, C2 6 | `nominal_style` |
| Fixed pairs of noun and verb | Nomen-Verb-Verbindungen | Mostly written | (B1 1), (B2 2), C1 12, C2 12 | `verb_noun` |

## Topics with a gap

Textbooks and exam lists have these topics, and the bank trains them hardly or only in part. Their level is an estimate from the [sources](#what-the-list-was-compared-with) until the bank has sentences.

| Topic | German term | Group | Level | In speech | What is missing |
| --- | --- | --- | --- | --- | --- |
| Personal pronouns: mich, mir, ihm | Personalpronomen | Cases and endings | A1 | Essential | The dative. The rule covers only the accusative |
| Mein, dein, sein, ihr | Possessivartikel | Cases and endings | A1 | Essential | The forms and their endings. The rule has two sentences |
| Dieser, jeder, welcher, derselbe | Demonstrativ- und Frageartikel | Cases and endings | A1 | Essential | A rule and sentences |
| Man, jemand, etwas, einer, keiner | Indefinitpronomen | Cases and endings | A1 | Essential | A rule and sentences |
| Numbers, ordinals and dates | Zahlwörter und Datum | Cases and endings | A1 | Essential | A rule and sentences |
| The word es: es gibt, es regnet | Das Pronomen es | Cases and endings | A2 | Essential | A rule and sentences |
| Hin and her, da and dort, raus and rein | Lokaladverbien | Prepositions | A2 | Essential | A rule and sentences |
| Doch, mal, ja, eben | Modalpartikeln | Style | A2 | Common | A rule and sentences |
| Lassen, gehen, hören with an infinitive | Infinitiv ohne zu | Tenses and verb forms | A2 | Essential | A rule and sentences. The bank has only the Perfekt, in Hat kommen müssen |
| Nicht brauchen zu, haben zu, sein zu | Modale Infinitive | Tenses and verb forms | B1 | Common | A rule. Single sentences stand under other rules |
| Relative clauses with was, wo, wer | Relativsätze mit was, wo, wer | Word order | B1 | Common | A rule. Three sentences stand under `relative_clause` |
| Die Tür ist geöffnet | Zustandspassiv | Tenses and verb forms | B1 | Common | A rule and sentences |
| Sich lassen, -bar and other ways to avoid the passive | Passiversatzformen | Tenses and verb forms | B2 | Common | A rule. Single sentences stand under other rules |
| Das muss, dürfte, könnte stimmen | Vermutungen mit Modalverben | Tenses and verb forms | B2 | Common | A rule and sentences. The bank has only guesses about the past |
| Wäre ich doch …, hätte ich bloß … | Irreale Wunschsätze | Tenses and verb forms | B2 | Common | A rule and sentences |
| Übersetzen or übersetzen: über-, um-, unter-, durch- | Trennbare und untrennbare Verben | Tenses and verb forms | B2 | Common | A rule and sentences |
| Aus Angst, vor Freude | Kausales aus und vor | Prepositions | B2 | Common | A rule and sentences |
| Scheinen, pflegen, drohen with zu | Modalitätsverben | Tenses and verb forms | C1 | Rare | A rule. Two sentences stand under other rules |
| Participial clauses | Partizipialsätze | Word order | C1 | Mostly written | A rule and sentences |

Smaller points from the same sources belong to topics that exist, and their texts should cover them: *sich* and *einander* for each other (Reflexive verbs), *Annas Auto* (Genitive), *legen* and *liegen*, *stellen* and *stehen* (Two-way prepositions), *erst*, *schon* and *nur* (Doch, mal, ja, eben).

## What the list was compared with

On 2 January 2027 the topics were compared with the tables of contents of six grammar books and two exam inventories:

- Hueber, Übungsgrammatik für die [Grundstufe](https://shop.hueber.de/media/hueber_dateien/Internet_Inhaltsverz/Red7/978-3-19-107448-7_Inhalt.pdf) (A1 to B1), [Mittelstufe](https://shop.hueber.de/media/hueber_dateien/Internet_Inhaltsverz/Red7/978-3-19-011657-7_Inhalt.pdf), [für Fortgeschrittene](https://shop.hueber.de/media/hueber_dateien/Internet_Inhaltsverz/Red7/9783190074488_Inhalt.pdf) and [Oberstufe](https://shop.hueber.de/media/hueber_dateien/Internet_Inhaltsverz/Red7/978-3-19-207448-6_Inhalt.pdf)
- two more grammars in the catalogue of the German National Library: [1](https://d-nb.info/1257720813/04), [2](https://d-nb.info/1220171182/04)
- the structures of [Goethe Start Deutsch 1](https://goethe.de/pro/relaunch/prf/et/Pruefungsziele_Testbeschreibung_A1_SD1.pdf) (A1) and of the [Deutsch-Test für Zuwanderer](https://www.goethe.de/resources/files/pdf209/dtz_pruefungshandbuch.pdf) (A2 to B1)

The comparison used the headings and not the chapters, and no course books. None of the sources names C2 as its level, so the list may still have gaps there.

## Not in the list

- The 12 rules about letters and forms of address: `du_sie`, `greeting_spoken`, `greeting_letter`, `closing`, `polite_request`, `polite_words`, `phrase_choice`, `subject_line`, `letter_order`, `letter_purpose`, `neutral_opinion`, `elevated_word`. They stay in the practice of **Letter register**.
- Word formation. The sources have it, but [ADR 0029](../../adr/0029-graded-short-practice.md) leaves it out as closer to vocabulary.
- Spelling and punctuation.

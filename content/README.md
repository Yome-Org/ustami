# Ustami tasks

Every folder here describes one exam. The server reads it on start, so a new task needs no code changes.

```text
telc-b1/
  exam.json          level, task types, mock scheme, sections, skills, topics, the sound check sample
  tasks/<type>/*.json tasks the server uses to build mocks and practice
  writing/*.json     letter topics
  drills/*.json      short drills for one skill
  exercises/<skill>/<level>.json sentences for short practice, a1 to c2
  exercises/rules.json explanations shared by the sentences
  locales/*.json     labels and explanations in other languages
  audio/             the media.json manifest and transcripts
```

Run the check from the repository root. The first command downloads the Hören recordings, which are stored outside Git:

```bash
node tools/media.mjs fetch
node tools/validate-content.mjs
```

## General rules

- `id` is the file name and never changes.
- `version` goes up with every change to a published task. Attempts already started keep their version on the server, new ones get the latest.
- `status` is `draft` for a draft, `validated` after an independent automated review and `reviewed` after a review by a person. The last two need a `review` receipt for the exact version of the content. `retired` takes a task out of circulation.
- `answer` is the index of the right option, starting at zero.
- `explanation` says why the answer is right, in the language of `explanation_language`, which is English. For Lesen and Hören, quote the place in the text. "Correct answer: …" teaches nothing, and the check rejects it.
- Right answers must not go round in a circle or always stay in the same place.

## A letter

```json
{
  "id": "besuch",
  "version": 1,
  "status": "draft",
  "register": "informal",
  "prompt": "Dein Freund Jonas schreibt dir: …",
  "points": ["Schreib, dass du dich freust.", "…", "…", "…"]
}
```

`register` is `informal` or `formal`. There are at least two points, for telc B1 there are four. AI feedback checks whether the letter covers them. The number of letters is unlimited. The server offers topics the learner has not had yet first, so every new topic is useful.

## A drill

In `drills/*.json`, `skill` refers to a skill in `exam.json`, and `parts` contains the questions. Every skill needs at least one drill. Learners open it themselves or after feedback on a letter.

A new skill is added to `exam.json` together with its drill. The `hint` field tells the model which mistakes belong to the skill.

## Exercises for short practice

A file in `exercises/<skill>/` holds the sentences of one skill on one level. The server turns every sentence into the formats it lists. [How practice uses them](../docs/adr/0029-graded-short-practice.md)

```json
{
  "id": "b1", "version": 1, "status": "draft", "skill": "connectors", "level": "B1",
  "items": [
    {"id": "connectors-b1-2", "rule": "concessive", "text": "Er geht zur Arbeit, {obwohl} | er | Fieber | hat.",
     "wrong": ["deshalb", "denn"], "formats": ["choice", "order"]}
  ]
}
```

| Field | Contents |
| --- | --- |
| `id` | Skill, level and number. The history of learners refers to it, so it never changes: add new sentences at the end and never reuse a number |
| `rule` | A key in `rules.json`, which holds the explanation in English. Translations are in `locales/*.json` under `rules` |
| `text` | The correct sentence. `{…}` marks the gap, a vertical bar separates the parts to put in order. The first part is given, `\|\|` starts an ending that is given too |
| `formats` | `choice` (pick a word for the gap), `input` (type it), `fix` (find the wrong word and correct it), `order` |
| `wrong` | Wrong words for the gap. The first one stands in the sentence of `fix`, where the learner may put in only the right word or the second one. So the sentence must be wrong as it stands, and the second word must not make it right, in the gap or anywhere else. *Er kommt nach Italien* is correct German, so *nach* cannot stand for *aus* |
| `accept` | Other correct words for the gap. If one of them does not follow the rule shown after the answer, `note` explains it: *hat … kommen hören, auch: gehört* |
| `orders` | Other correct orders of the parts after the first one, such as `1324`. On A1 and A2 list only neutral orders, such as another element in first place. Leave out orders that need a special stress, a contrast or an afterthought: *Ich stehe auf um sieben Uhr*. From B1 on, list grammatical orders even if they are less common, also a phrase with a preposition after the verb: *gewartet wegen des Streiks*. `note` then names it: `seltener: … gewartet wegen des Streiks`. Leave out orders that read as a mistake on every level, such as *gegangen ins Kino* |
| `context`, `hint`, `note` | The situation or question before the sentence, the base form of the word to type, and a short grammar note in German such as `warten auf + Akkusativ`. The app shows `hint` only in `input`, so a wrong word must be wrong without it |

A sentence appears only once in the whole bank. Check for every sentence that no wrong word fits and that every other natural word order is listed. Where only the tone makes a word wrong, such as *Ich will* for *Ich möchte*, let `context` say who is addressed or that the learner should be polite. A learner whose correct answer is rejected loses trust in the rest.

## A task for Lesen, Sprachbausteine or Hören

The file is in the folder of its type, for example `tasks/sprachbausteine-1/kochkurs.json`. The type in `exam.json` defines the label, the instruction and the number of items and options, so there is no need to repeat them.

```json
{
  "id": "kochkurs",
  "version": 1,
  "status": "draft",
  "topics": ["bildung", "essen"],
  "passage": "Sehr geehrte Frau Albrecht, ich habe mich {{1}} Ihrem Kochkurs angemeldet …",
  "items": [
    {"options": ["für", "zu", "auf"], "answer": 1, "explanation": "Sich anmelden zu takes the dative: zu Ihrem Kurs."}
  ]
}
```

- `topics` come from the list in `exam.json`. They help the server avoid a mock that is all about one thing. If a task has five short texts on different topics, leave the list empty.
- Gaps are marked `{{1}}`, `{{2}}` in the order of the items. They need no `prompt`.
- If all items share their options, move them to `options` of the task itself. The headings in Lesen 1, the ads in Lesen 3 and the words in Sprachbausteine 2 work this way.
- In Lesen 3, zero to two situations can have `Keine Anzeige` as the correct answer. Across published tasks, one is most common, followed by zero, then two.
- Give Lesen 3 ads the details a reader would expect in that kind of listing, such as opening hours, pickup arrangements or course fees. Vary their length and make sure incidental details leave the right match clear. Use [numbers reserved for fictional use](https://www.bundesnetzagentur.de/DE/Fachthemen/Telekommunikation/Nummerierung/DramaNumbers/artikel.html) for any phone contact.
- In Hören the server adds the item numbers: the narrator says them aloud, so they belong to the type. `audio` names a recording from `audio/media.json`, with a `.txt` transcript of the same name next to it. The `transcript` of every text in its `.cut.json` recipe is shown to the learner after the attempt, without the narrator: write each turn on its own line, starting with the name of the speaker and a colon, or with a dash for the interviewer's question. Make corrections in both files and renew the review receipt. The validator checks that the recipe excerpts match the spoken excerpts in the `.txt` covered by the receipt, in the same order. `credit` shows the authors to the learner.
- In Hören the recording decides what is right. For `Richtig` it must support the statement. For `Falsch` it can contradict the statement directly or fail to support a specific detail of the fact being discussed. The explanation says which detail was heard. Choose false statements on the topic of the excerpt, so that they can be judged by listening.

The server builds mocks and practice itself, starting with what the learner has not seen. That is why every new task of any type is useful on its own. [How the selection works](../docs/adr/0020-task-pool-and-seen-tracking.md)

## Points

`written` in `exam.json` holds the rules of the written exam. `max_points` gives the telc weight of each part scored by key, and every item of a part weighs the same. `subtests` lists the sections whose points are added up. `writing_max_points` is the weight of Schreiben, and `pass_percent` is the pass mark of the whole written exam. `reserve` is the number of points above the pass mark at which the readiness is full. `writing_criteria` lists the criteria for a letter: the `hint` tells the model what the grades A to D mean, and the one with `from_points` is graded by the server from the covered task points. With `greeting_and_closing` the server gives an A only when they open and close the letter. `writing_grades` gives the points of A, B, C and D in each criterion. These three belong together, and an exam without them has no readiness. The weights are kept apart from the part types, so changing one does not invalidate the review receipts. [Why](../docs/adr/0023-telc-points.md)

## Translations

The English texts are in the task files. A file such as `locales/ru.json` adds another language:

| Field | Contents |
| --- | --- |
| `language` | The language code, the same as the file name |
| `labels` | Labels of task types and sections that are not exam terms, by `id` |
| `skills`, `drills` | Names of skills and drills, by `id` |
| `rules` | Explanations of the rules in `exercises/rules.json`, by key |
| `explanations` | For every path without `.json`, for example `tasks/lesen-1/stadtnachrichten`: the task `version` and `texts` with one explanation per item, in order |

After changing a task, check its translation and set the new `version` there. The validator rejects a translation of another version and a published task without a translation. If the server still finds no suitable translation, it shows the English text. German exam texts are never translated.

## Hören recordings

People speak all the texts, and the recordings come from open archives. To add a track, describe the source and the bounds of the excerpts: the script adds the instructions of the usual narrator itself. [How to build a track](telc-b1/audio/README.md#a-new-track) · [Sources, and why not YouTube](../docs/adr/0022-human-recordings.md)

The files are in GitHub releases, Git keeps the manifest. [How the storage works](../docs/adr/0021-media-and-images-on-github.md)

Material that is harder or easier than the exam gets its own type and section in `exam.json` but stays out of `mock`. This way the learner sees the difference in level.

## Reviewing a task

Download the `content-review` artifact from a run of the main branch and open the HTML in a browser. For a change that is not merged yet, build the sheet locally after looking through the changes. The whole file can be passed to a teacher. It contains the questions, tasks, audio and transcripts. Keys and explanations open on demand. The reviewer can tick what was checked and download a receipt with the task version and the findings.

```bash
node tools/content-review.mjs content/telc-b1 ustami-content-review.html
node tools/content-review.mjs content/telc-b1 ustami-content-review.html tasks/lesen-1
```

The second command builds the sheet for one folder only, which helps when there are many tasks.

Attach a receipt with findings to the PR review. Paste a clean receipt into the `review` field of the task JSON and then set the status. CI checks the digest of the content, the type settings, the recordings and the transcripts. An automated receipt has `method: automated` and names the version of the review in `reviewer_profile`. [Content review ADR](../docs/adr/0017-content-review.md)

## A new exam

Create a folder next to this one with an `exam.json`. The folder name and `id` must match, and `level` is the CEFR level from A1 to C2, which the AI feedback on letters takes into account. With a second exam in the catalog the apps let the learner choose. Open an issue before you start: other exams are planned after the telc B1 pilot, and [some task formats](../docs/adr/0028-several-exams.md#consequences) are not supported yet. For telc levels from A1 to C2, [this page](TELC.md) describes the parts of each exam, the missing formats and sources of recordings.

## Licence

Tasks and audio are published under [CC BY-SA 4.0](LICENSE). For every recording `audio/media.json` names the speakers, the licence and the source.

## Plan

[The plan](PLAN.md) says how many tasks the pilot needs and where they come from.

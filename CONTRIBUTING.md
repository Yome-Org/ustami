# Contributing to Ustami

The project needs tasks, review by teachers, fixes and code. You do not need to program to contribute tasks.

The repository is in English, exam content is in German. Interface texts and explanations in other languages live in localization files, see [Translate](#translate).

## Add or fix a task

1. Read the [content format](content/README.md) and find a similar file in `content/telc-b1`.
2. Create a new file or fix an existing one. New tasks, letters and drills appear in the app without code changes.
3. Run the check. It names the file and the place of any mistake.

```bash
node tools/media.mjs fetch
node tools/validate-content.mjs
```

4. Open a PR and say who checked the German text and the answer keys. If nobody has checked them yet, say so: the task keeps the `draft` status.

The text must be your own. Do not copy official mock exams, textbooks or articles, not even with changes. Name the source and licence of any photo, audio or voice that is not yours. We do not accept recordings from YouTube, not even with a Creative Commons label, unless the author sent us the file.

## Find a recording

What the project lacks most is real conversations in German. Links to recordings under CC0, CC BY or CC BY-SA help: street interviews, interviews, announcements about everyday topics. [Which recordings fit](docs/adr/0022-human-recordings.md)

## Translate

| What | Where |
| --- | --- |
| iOS interface | `apps/ios/Ustami/*.xcstrings` |
| Android interface | `apps/android/app/src/main/res/values-<language>/strings.xml` |
| Skill names and explanations of answers | `content/telc-b1/locales/<language>.json`, see the [format](content/README.md#translations) |

English is the source language. The admin panel is in English only.

## Change the code

1. Before a large feature, open an issue and describe the learner's problem. The scope of the first release is in [MVP.md](MVP.md), accepted decisions are in the [ADRs](docs/adr/README.md).
2. Build the project with the [README](README.md).
3. When you fix a bug, add a check that fails without the fix. Levels and limits are in [TESTING.md](TESTING.md).
4. If the API changes, update the [contract](contracts/openapi.yaml) and both clients. If a screen changes, attach screenshots from before and after.
5. List the commands you ran and their actual results in the PR.

Learner features ship on iOS and Android together, with the same scope. If you can build only one of them, say so in the issue first, so that somebody can take the other. For the admin panel we accept fixes and support for the contract. [Why](docs/adr/0015-pilot-platform-focus.md)

## Licences of contributions

By opening a PR you publish your contribution under the licence of the folder you change and confirm that you have the right to do so.

| What | Licence |
| --- | --- |
| Server, admin panel, tools and other files | [AGPL-3.0](LICENSE) |
| Apps in `apps/ios` and `apps/android` | [MPL-2.0](apps/ios/LICENSE) |
| Tasks and audio in `content` | [CC BY-SA 4.0](content/LICENSE), recordings from archives keep the licence in the [manifest](content/telc-b1/audio/media.json) |

## Personal data

The repository is public. Do not add real letters by learners, names, contacts, keys or excerpts from work logs. Make up data for examples. Report vulnerabilities as described in [SECURITY.md](SECURITY.md).

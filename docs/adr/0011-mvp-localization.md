# ADR 0011. An English repository, MVP languages and localization

**Status: accepted. English and Russian are implemented, German and Ukrainian are candidates.**

Ustami is an open-source project, so anyone must be able to read its code, documents and discussions. Learners, on the other hand, need explanations in a language they know well.

## Language of the repository

English is used for documents, comments, commits, issues, PRs, tool messages, prompts and test data. German is the language of the exam content. Other languages appear only in localization files. `tests/repository.test.mjs` rejects Cyrillic text elsewhere. It cannot tell apart languages in the Latin script, reviewers have to do that.

## Languages of the app

- The interface, results, explanations, feedback and errors are available in English (`en`) and Russian (`ru`). English is the source and fallback language, Russian suits the first pilot group. German (`de`) would allow learners to stay in German all the time, Ukrainian (`uk`) would add another audience. A language joins the release once a person can review the interface and the main explanations.
- Exam questions, letters and Hören audio stay in German.
- The app uses the first supported language in the device preferences, or English if there is none. The language can be changed for Ustami alone in the system settings.
- The owner's admin panel is in English. Metric identifiers, error codes and JSON are the same for everyone.

## Implementation

- iOS uses the String Catalogs `Localizable.xcstrings` and `InfoPlist.xcstrings`, Android `values/strings.xml` and `values-ru/strings.xml`. The platforms format numbers, dates and lists. [Xcode String Catalogs](https://developer.apple.com/documentation/xcode/localizing-and-varying-text-with-a-string-catalog), [Android localization](https://developer.android.com/guide/topics/resources/localization), [per-app languages](https://developer.android.com/guide/topics/resources/app-languages)
- Both apps send their current language as `Accept-Language`. The API supports the languages present in the content and falls back to English. Errors remain stable codes that the clients translate.
- English explanations are in the task files, other languages in `content/<exam>/locales/<language>.json`. A translation is tied to the version of its task. The [validator](../../content/README.md#translations) rejects a stale or incomplete one, and the server would show the English text instead.
- The snapshot of an attempt contains the explanations in the language in which the attempt was started. Labels in the catalog and history follow the current language.
- `writing_feedback` receives the language of the explanations, and the saved feedback records it. After a change of the app language saved feedback is shown as it was written. Requesting it again in another language is not supported. `writing_ocr` keeps the language of the letter.
- Emails follow the language of the app. Their texts are in `apps/api/src/main/resources/mail/locales/<language>.json`.
- CI checks that both mobile platforms have every translation with the same placeholders. Reference screenshots are recorded in English within the [test budget](../../TESTING.md#test-budget-and-scenario-review).

## Adding a language

1. Add it to both String Catalogs and to `CFBundleLocalizations` in `apps/ios/project.yml`.
2. Add `values-<language>/strings.xml` with its own `language_code`.
3. Add `content/telc-b1/locales/<language>.json`.
4. Add `apps/api/src/main/resources/mail/locales/<language>.json`.
5. Extend the translation test in `tests/repository.test.mjs` and name the reviewer in the PR.

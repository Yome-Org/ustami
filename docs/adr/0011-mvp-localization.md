# ADR 0011. An English repository, MVP languages and localization

**Status: accepted, updated in December 2026. English, German, Russian and Ukrainian are implemented. A person still has to review German and Ukrainian before the pilot.**

Ustami is an open-source project, so anyone must be able to read its code, documents and discussions. Learners, on the other hand, need explanations in a language they know well.

## Language of the repository

English is used for documents, comments, commits, issues, PRs, tool messages, prompts and test data. German is the language of the exam content. Other languages appear only in localization files. `tests/repository.test.mjs` rejects Cyrillic text elsewhere. It cannot tell apart languages in the Latin script, reviewers have to do that.

## Languages of the app

- The interface, results, explanations, feedback and errors are available in English (`en`), German (`de`), Russian (`ru`) and Ukrainian (`uk`). English is the source and fallback language, and Russian suits the first pilot group. German lets learners stay in the language of the exam all the time, Ukrainian adds another audience.
- A language is added as a whole: both apps, skill names and explanations together. Otherwise the server would answer in English inside a translated interface.
- An AI model may write a translation, but a person who knows the language well reviews the interface and the main explanations before the pilot. This replaces the earlier rule that a language is added only once a reviewer is available. The German and Ukrainian texts were written by a model in December 2026 and have not been reviewed yet.
- German explanations use short sentences and simple words, because their readers are preparing for B1.
- Exam questions, letters and Hören audio stay in German.
- The app uses the first supported language in the device preferences, or English if there is none. The language can be changed for Ustami alone in the system settings. On iOS **Settings** in the app leads there, and `UIPrefersShowingLanguageSettings` keeps the choice visible for learners with a single device language.
- The owner's admin panel is in English. Metric identifiers, error codes and JSON are the same for everyone.

## Implementation

- iOS uses the String Catalogs `Localizable.xcstrings` and `InfoPlist.xcstrings`, Android `values/strings.xml` and `values-<language>/strings.xml`. The platforms format numbers, dates and lists. [Xcode String Catalogs](https://developer.apple.com/documentation/xcode/localizing-and-varying-text-with-a-string-catalog), [Android localization](https://developer.android.com/guide/topics/resources/localization), [per-app languages](https://developer.android.com/guide/topics/resources/app-languages)
- Both apps send their current language as `Accept-Language`. The API supports the languages present in the content and falls back to English. Errors remain stable codes that the clients translate.
- English explanations are in the task files, other languages in `content/<exam>/locales/<language>.json`. A translation is tied to the version of its task. The [validator](../../content/README.md#translations) rejects a stale or incomplete one, and the server would show the English text instead.
- The snapshot of an attempt contains the explanations in the language in which the attempt was started. Labels in the catalog and history follow the current language.
- `writing_feedback` receives the language of the explanations, and the saved feedback records it. After a change of the app language saved feedback is shown as it was written. Requesting it again in another language is not supported. `writing_ocr` keeps the language of the letter.
- Emails follow the language of the app. Their texts are in `apps/api/src/main/resources/mail/locales/<language>.json`.
- The [public website](0027-public-website.md) has the same languages. Its texts are in `apps/website/src/locales/<language>.json`.
- The App Store listing has the same languages. Its texts are in `apps/ios/listing/<language>/`, and a person copies them to App Store Connect as [AppStore.md](../../apps/ios/AppStore.md#listing) describes.
- CI checks that both mobile platforms have every translation with the same placeholders. Reference screenshots are recorded in English within the [test budget](../../TESTING.md#test-budget-and-scenario-review).

## Adding a language

1. Add it to both String Catalogs and to `CFBundleLocalizations` in `apps/ios/project.yml`.
2. Add `values-<language>/strings.xml` with its own `language_code`.
3. Add `content/telc-b1/locales/<language>.json`.
4. Add `apps/api/src/main/resources/mail/locales/<language>.json`.
5. Add `apps/website/src/locales/<language>.json` and the language to `apps/website/src/site.ts`.
6. Add `apps/ios/listing/<language>/` with the texts for the App Store.
7. Run `node --test tests/repository.test.mjs`. It takes the languages from `content/telc-b1/locales/` and fails if an app, the emails, the website or the App Store listing do not have the same ones.
8. Name the reviewer in the PR, or say that the review is still open.

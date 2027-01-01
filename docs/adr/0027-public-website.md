# ADR 0027. The public website

**Status: accepted and implemented, waiting for deployment.** Extends [ADR 0001](0001-platforms-and-service-boundaries.md) and [ADR 0011](0011-mvp-localization.md). It replaces the exclusion of a public website from the MVP.

The apps are about to appear in the stores. Learners look for telc B1 tasks in a search engine first, and both stores ask for a page of the app, a support page and a privacy policy.

## Decision

- **The main domain, `ustami.org`.** Links and search reputation gather at one address. The API and the admin panel keep their own subdomains. `www` redirects to the main domain.
- **This repository, `apps/website`.** The site takes the parts, points and times of the exam, the sample tasks and exercises and the privacy policy from the same files as the apps. A change of a task or of the policy reaches the site with the next image.
- **A small site instead of one long page.** The home page presents the app. The exam and each of its four sections have their own page, because people search for them separately. A section page starts with a real task, so it is useful without the app. Since January 2027 short practice ([ADR 0029](0029-graded-short-practice.md)) and phrase cards ([ADR 0026](0026-my-phrases.md)) have their own pages for the same reason: people look for grammar exercises and for cards with Anki import without the name of an exam. The first has real exercises on every level, the second one card to answer.
- **The stack of the admin panel:** React, React Router Data Mode, Vite, CSS and SSR on Express. The first HTML is complete, with `hreflang`, a canonical address, structured data and a sitemap.
- **The four languages of the app** at permanent addresses. The site does not redirect by the language of the browser, otherwise a search engine would see only one of them. The privacy policy stays in English.
- **No cookies, analytics or external fonts,** so there is no consent banner. Only the recording of the Hören task comes from the API server. The answers in a sample task never leave the browser.
- **Screenshots come from the real apps** with fixed answers of a local server, see the [README](../../apps/website/README.md). The learner in them is invented.

## Consequences

- Links to the stores are in `src/site.ts`. Until they are set, the site says that the apps are coming soon.
- A new language of the app needs `apps/website/src/locales/<language>.json`. The repository test requires it. The texts written by a model need the review described in ADR 0011.
- A visible change of the apps makes the screenshots old. They are taken again before a release.
- The figures of visits are unknown without analytics. Search Console and the stores show where installs come from. Anything more needs a separate decision and a change of the privacy policy.
- Every page names the publisher in the footer and links the imprint of the company, like the apps. The representative and the register entry are only there. The imprint has to say that it also covers Ustami and `ustami.org` before the site opens.

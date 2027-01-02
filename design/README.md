# Ustami design system

The mobile interface uses native controls, system fonts and a shared palette. The main action is a saturated green. Other actions are outlined or look like links. Informational and error states differ in both colour and text.

| Token | Value or rule |
| --- | --- |
| Main action | `#0B6049` in the light theme, a light green accent in the dark one |
| Surface | Light warm green or dark neutral green |
| Spacing | 8 for related elements, 16 for blocks |
| Card radius | 14 pt / dp |
| Main actions | Native buttons, a readable label and the standard accessible tap area |

iOS keeps the reusable elements in `DesignSystem.swift`, Android in `DesignSystem.kt`. In the admin panel the palette and sizes are CSS tokens, and the metric card is a shared component. The website has its own tokens with the same greens in `apps/website/src/style.css`.

| Component | Use |
| --- | --- |
| Action and notice (`StudyAction`, `StudyNotice`) | The next step on a screen, information and errors |
| `BenefitRow` | One reason in a short list: a symbol, a title and a sentence |
| `CodeField` | A six-digit code. One native text field drawn as six boxes, so autofill from the email, paste and screen readers work |
| `OutcomeLabel` | What an attempt changed for a skill: found, practised, repeated, fixed. The symbol and the words differ, not only the colour |
| `ScoreTrend` | The latest mock results as bars, the newest highlighted, with the change in words |
| Emails (`EmailPreview` in the admin panel) | A template as the learner gets it, in an isolated frame |

Components are checked separately from network scenarios. On each mobile platform one compact gallery shows the main and secondary action, a disabled button and notices, another one the profile and progress components. The iOS reference is recorded on iPhone 17, Android uses Roborazzi, and Playwright checks the metric cards in the admin panel. Full-screen references add checks of the composition. The limits in [TESTING.md](../TESTING.md) apply.

## Navigation and screens on iOS

The app has five tabs: **Home**, **Practice**, **Phrases**, **Progress** and **Settings**. On iPad they turn into a sidebar (`sidebarAdaptable`). An open attempt takes the whole screen without tabs, like the exam itself: the title bar holds a close button (✕) and the timer, so the timer stays visible while scrolling. While the timer runs, closing asks first and says that the time goes on.

The attempt slides over the tabs once its task has loaded and slides away when the learner leaves. The tabs stay underneath as they were, with their scroll position, and already list the attempt in its new state, so no card moves after the return. While the task loads, the tab keeps its look, and a spinner in the title bar appears only if this takes longer than a moment. The next section, the result and the next exercise replace each other inside the same screen with a short fade. The questions of Lesen leave together with the screen.

- **Home** answers "what do I do now": the attempt to continue, the Modelltest, the skill to practise next and a grid of section tiles with a symbol for each section.
- **Practice** answers "what do I want to train": first mixed practice and the learner's own mistakes, then the skills, each with its progress in letters and its level, then the sections, each followed by its parts. A whole section or a single part can be practised. Without exercises on the server the first group is hidden. The Modelltest is not there, because it is an exam and not practice: it runs against the clock and plays each recording once.
- **Phrases** holds the learner's own cards in decks. [How cards are added and studied](#phrases)
- **Progress** holds unfinished attempts, the readiness for the written exam, [a bar for every section, part and skill](#bars-in-progress), the trend of mock results and the history by month with what every attempt changed. Tapping a skill opens a sheet with its level, its own chronology and quotes. An attempt is deleted by swiping it or from its result.
- **Settings** holds the profile, the theme (system, light or dark), a link to the language of the app in the iOS settings, privacy controls and **About**: the version, the note that the project is independent of telc and the sources and licences.

Screens use the grouped system background, and topics sit on cards (`card()` in `DesignSystem.swift`) one level above it.

### Bars in Progress

The bars follow [ADR 0030](../docs/adr/0030-study-plan-and-readiness.md#all-bars), and the server calculates them (`BarRow` on both platforms).

- The card at the top shows the readiness for the written exam in percent, with the pass mark as a line across the bar, the points behind it and, at 95 %, what the last step needs. Until every part and the letter have a result it says "4 of 9 parts measured". For an exam without readiness it shows the estimated points without the letter.
- **Schreiben** has the three criteria of the letter in place of parts. Their results and the note under the bar say that the app estimates them. The same grades stand with their reasons in the feedback on a letter.
- A solid bar is measured. A lighter one with stripes is a first estimate from few results, and the card explains it. A dashed outline with **Not measured yet** has no number, so nobody takes it for zero.
- A tap on a section or part opens the results the bar is made of and starts practice of exactly that. A tap on a skill opens its sheet.
- Without attempts the tab stays empty and leads to Practice. A skill without exercises has no bar and stays in the lists **To work on** and **Fixed**.

The app asks the server to discard a new attempt left untouched. If discard succeeds, the attempt disappears from History and Continue. [What counts as untouched](../docs/adr/0002-attempts-and-scoring.md)

The error of an action appears in a banner at the bottom of the screen where the action was started, above the tab bar (`errorBanner()`), so it stays in sight however far the list is scrolled. Other tabs do not show it, unless the catalog has not loaded and every tab is empty.

When the history does not load, **Progress** says so and offers to try again instead of looking empty. A list loaded earlier stays below the message. A guest can still sign in from **Settings**. The exam sections load independently of the history: each stays usable without the other, and **Home** and **Practice** offer to try again when the sections are missing.

Home uses fewer columns when the text is too large for a section name to fit its tile, down to one on a phone. At accessibility text sizes practice rows and the card of the attempt to continue give their width to the text. The main body, supporting text and status notices use colours with sufficient contrast in light and dark appearances.

## Navigation and screens on Android

Android has the same five tabs in a Material navigation bar (`Tabs.kt`), and an open attempt covers them. All tab names have one size, the largest at which the longest one fits. The system Back button leads from **About** to **Settings**, from a card to its deck and to the list of decks, from any other tab to **Home** and from there out of the app. A tab keeps its scroll position while an attempt is open, and closing the attempt returns to the tab where it was started, even if the learner opened another one before it loaded.

The tabs answer the same questions as on iOS. The Modelltest on **Home** lists its sections with their minutes, and the card of the attempt to continue names the section where a mock stopped and the time it has left. **Settings** has the theme, a link to the language of the app in the Android settings (from Android 13) and signing out other devices. An attempt is deleted by swiping it in **Progress**, from the menu of its row or from its result, always after a confirmation. Pulling down **Home** or **Progress** loads them again. Rows lie on cards (`StudyGroup` and `StudyRow` in `DesignSystem.kt`), and the error of an action stays above the navigation bar of the tab where it was started.

When the history does not load, **Progress** says so and offers to try again instead of looking empty. A list loaded earlier stays below the message. A guest can still sign in from **Settings**. The status or score of a row moves under its title when both do not fit side by side, and at the largest text sizes the icon gives its width to the text.

From 600 dp the tabs stand in a navigation rail. The attempt slides over the tabs and away from them, and the next section or the result fades in inside it. **Leave** and the timer stay in the top bar, errors and the submission at the bottom edge. Web pages open in a browser tab over the app.

The app uses the whole Material colour scheme in its own palette for the light and the dark theme, with fixed colours instead of dynamic ones, because green, amber and red carry the meaning of an answer. The launch screen and the system bars follow the theme chosen in the app; before Android 12 the launch screen follows the system.

## Phrases

Both apps have the same screens (`PhraseTab`, `PhraseStudy` and `ImportedCards` on iOS, `PhraseScreens`, `StudyScreen` and `ImportedCards` on Android). [What the feature does](../docs/adr/0026-my-phrases.md)

- The tab lists the decks as a tree with what waits today. A deck shows the button **Study**, a search and its cards. An empty tab offers to add phrases or to import from Anki.
- New phrases are entered one per field, and a pasted list fills the fields. The first time, the app asks before it sends anything. The finished cards are listed with the phrases that were not understood, which can be corrected at once.
- A study session covers the tabs like an attempt. The question is on top, the answer opens on a tap on an option or on **Show the answer**, and the four ratings with their next dates stay at the bottom edge. The suggested one is filled. At large text sizes they stand in two rows.
- An imported card is a page with its own style and lies between the bars of the app. It has no scripts and no access to the network.
- Adding, studying and editing take the whole screen. Closing an editor with changes asks first. Deleting always asks.

On Android a card in the list has a menu (⋮) besides the swipe that deletes it. The export has two buttons, **Save the file** and **Share the file**, because Android has no share sheet that saves to a folder.

## Profile

The same rules apply on both platforms:

- The first launch offers two ways, **Continue with email** and **Continue without a profile**. Neither is hidden, and the note says that progress is saved either way.
- Signing in is a native sheet with two steps, the address and the code. The sixth digit submits the code, errors stay next to the field, and the keyboard does not close.
- A guest finds the same sheet in Settings and Progress. Nothing else reminds them of it.
- The privacy note in Settings describes a guest or a profile only when the app knows which one it is. On iOS the key survives a reinstallation, so until the history loads the note is true for both.
- Signing out and deleting the profile are confirmed, and the dialog says what stays and what is deleted.

## Answer controls

The control follows the shape of the options, not the section:

| Options | Control | Example |
| --- | --- | --- |
| Up to three, each short | Segmented control | Richtig / Falsch, a word for a gap |
| Shared matches | Full-width list, in the question panel on phones and in a sheet on wide screens; options taken by another question are marked "Already chosen" | Lesen 1, Lesen 3 |
| Shared words used once | Word bank with used words dimmed in place | Sprachbausteine 2 |
| Long sentences | Bordered list of options | Lesen 2 |

The answer counter stays next to the submission button while a section is open. The button is tinted (outlined on Android) while questions are open and becomes the main action, in the same size, once every question has an answer. Submitting with unanswered questions asks for confirmation; on iOS the question says how many are left and opens from the button.

The source and licence of a passage or recording open with the ⓘ button next to the part's title. CC BY needs the attribution next to the material, but learners rarely need it, so it is not part of the instruction. In the reading view it follows the text.

Buttons say what the learner gets, not what the system does: **Check answers** in practice, **Finish this part** in a mock, **Finish letter** in Schreiben.

## Short practice

One question is on the screen at a time (`TrainingView` on iOS, `TrainingScreen` on Android), with a progress bar above it and one button at the bottom that never moves: **Check**, **Continue** and at the end **See the result**.

- After **Check** a card says whether the answer is right and shows the whole sentence, a grammar note and the rule. The answer can no longer be changed.
- Right and wrong differ by the symbol and the words, not only by the colour. Screen readers announce the outcome.
- Words are tapped, not dragged. A tap on a placed part takes it back. The part flies to its new place.
- Only a word that can be tapped has a shadow, and it sinks under the finger. After the answer the shadows are gone.
- In "find the wrong word" the wrong word is crossed out after the answer, and the right one stands next to it.
- The card with the explanation comes up from below, the progress bar fills, and the score of the result counts up. The result also says how many earlier mistakes are corrected.
- Motion shows where something went and never delays the next tap. It is off with Reduce Motion on iOS and with animations removed in the Android settings.
- Vibration is light on a choice and different for a right and a wrong answer. It repeats what the screen says and is never the only sign. **Settings → Vibration** turns it off for the whole app. All vibration goes through `haptics` on iOS and `LocalHapticFeedback` on Android, so the setting covers new screens too.
- Closing keeps the answers, and the round goes on with the next open question.
- There are no points, streaks or characters. The result offers one next round and says which skills moved to another level.
- The first practice asks once where to start, with a line about each level and **I don't know**. Then the app chooses. The level of a skill stands at the end of its row and cannot be changed there. Only Settings can start all skills from another level.

## Print of Lesen

The texts look as they do in the exam, on both platforms (`ReadingPrint`): Lesen 1 has newspaper clippings with a letter and headlines in changing typefaces as options, Lesen 2 an article under its headline, Lesen 3 classified ads in two columns and four designs. The print has its own paper and ink colours in the light and the dark theme. The texts stay selectable, are marked as German for hyphenation and screen readers, and a text in an unexpected format is shown as a plain letter.

## Reading on phones

In Lesen and Sprachbausteine the text is the screen, and its questions lie in a panel over the lower half (`ReadingView` on iOS, `ReadingScreen` on Android). On iOS the panel is a native sheet, on Android a part of the page, so it never covers the system Back gesture. The learner answers with the text in sight:

- one part is on the screen at a time; the title of the panel opens the list of parts with the number of answers in each, and the parts can be answered in any order;
- the text scrolls while the panel is open; the panel has three heights, and the tallest one leaves the title bar with the timer free;
- a list of long choices opens inside the panel, not in a second sheet over the text;
- the answer counter stays in the title of the panel, and the submission button follows the questions of the last part;
- in landscape the text and the questions are side by side, because a sheet would cover the text.

In both Sprachbausteine parts, selected words appear underlined in the letter. In Teil 1, tapping a gap or an inserted word brings its three choices into view. In Teil 2, the first empty gap starts active. The learner can tap a different gap or choose a word immediately and continue through the remaining gaps in order. At the end, the next choice fills the earliest skipped gap. Tapping an inserted word puts it back into the bank and makes that gap the next one to fill.

## Result

The result (`ResultView` on iOS, `ResultScreen` on Android) says how it went, what went wrong and what to do next, in this order:

- the score comes first: the points of the written exam after a mock, the number of correct answers after a section or a drill, with mistakes and unanswered questions counted apart. The app shows only what the server scored and adds no grade of its own;
- every part lists its mistakes and unanswered questions openly, each with the correct answer and the reason. An unanswered question has its own symbol, colour and words. Correct answers are folded;
- a part of Lesen or Sprachbausteine opens its text in a sheet from the top of its card, in the same print as in the section and with the source below it, so a mistake can be checked.
- a part of Hören opens its recording in a sheet from the same place (`RecordingReview`). The learner plays it, skips 15 seconds in either direction and moves to any place. The transcript is hidden until asked for, because listening again without reading is the exercise. The sheet starts at half height, so the answers stay in sight, and grows with the transcript. Items with a text of their own are headed as the narrator announces them;
- there is one main action (`NextStep`): a new exercise after a section or a drill opened on its own, a new letter after a drill that followed a letter, feedback or the practice it suggests after a letter, and a letter after a mock without one;
- the main action follows the answers. After a mock the letter and its next step come before the answers, because the list of answers is long;
- deleting the attempt is a quiet link at the end and is always confirmed.

## Recording

In practice the recording plays, pauses, skips 15 seconds in either direction and moves to any place. In a mock it plays once and has no controls for moving. When its card is scrolled away, a compact player stays above the submission. The screen stays on while a recording plays.

## Wide screens

On iPad from the regular width class, and on Android from 840 dp or in landscape for texts, the content keeps the width of the screen instead of a narrow column (up to 1100 pt):

- a part with a text shows it on the left and the questions on the right, like an answer sheet; a part with a recording shows the player on top and the questions in two columns below it;
- Schreiben shows the task and the photo buttons on the left and a tall letter field on the right;
- feedback shows the task points and the mistakes side by side;
- Home lays out its cards in a grid. The section tiles have one size and stand two in a row, or four on a wide screen, never three. Android starts with a list on a phone and follows the same steps.

New components are added once they repeat in real screens. For study screens these are the question card, the answer confirmation and the register comparison. Every reusable component gets an example in the catalog and a check of its important states.

On phones the letter editor shows the word count, the assignment and Done in a full-width bar above the keyboard. The assignment closes back to the draft with the keyboard ready. In a reviewed letter the practice suggested by the feedback is the main action.

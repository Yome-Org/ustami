# Ustami design system

The mobile interface uses native controls, system fonts and a shared palette. The main action is a saturated green. Other actions are outlined or look like links. Informational and error states differ in both colour and text.

| Token | Value or rule |
| --- | --- |
| Main action | `#0B6049` in the light theme, a light green accent in the dark one |
| Surface | Light warm green or dark neutral green |
| Spacing | 8 for related elements, 16 for blocks |
| Card radius | 14 pt / dp |
| Main actions | Native buttons, a readable label and the standard accessible tap area |

The first reusable elements are the action and the notice. iOS keeps them in `DesignSystem.swift`, Android in `DesignSystem.kt`. In the admin panel the palette and sizes are CSS tokens, and the metric card is a shared component.

Components are checked separately from network scenarios. On each mobile platform a compact gallery shows the main and secondary action, a disabled button and notices. The iOS reference is recorded on iPhone 17, Android uses Roborazzi, and Playwright checks the metric cards in the admin panel. Full-screen references add checks of the composition. The limits in [TESTING.md](../TESTING.md) apply.

## Navigation and screens on iOS

The app has four tabs: **Home**, **Practice**, **Progress** and **Settings**. On iPad they turn into a sidebar (`sidebarAdaptable`). An open attempt takes the whole screen without tabs, like the exam itself: the title bar holds **Leave** and the timer, so the timer stays visible while scrolling.

- **Home** answers "what do I do now": the attempt to continue, the Modelltest, the skill to practise next and a grid of section tiles with a symbol for each section.
- **Practice** lists every section and skill. **Progress** holds unfinished attempts, skills and history; an attempt is deleted by swiping it or from its result.
- **Settings** holds privacy controls and **About**: the version, the note that the project is independent of telc and the sources and licences.

Screens use the grouped system background, and topics sit on cards (`card()` in `DesignSystem.swift`) one level above it.

The error of an action appears in a banner at the bottom of the screen where the action was started, above the tab bar (`errorBanner()`), so it stays in sight however far the list is scrolled. Other tabs do not show it, unless the catalog has not loaded and every tab is empty.

At accessibility text sizes Home uses one column and practice rows give their width to the text. The main body, supporting text and status notices use colours with sufficient contrast in light and dark appearances.

## Answer controls

The control follows the shape of the options, not the section:

| Options | Control | Example |
| --- | --- | --- |
| Up to three, each short | Segmented control | Richtig / Falsch, a word for a gap |
| Shared by every question of a part, four or more | Selection sheet with a full-width list; options taken by another question are marked "Already chosen" | Lesen 1, Lesen 3, Sprachbausteine 2 |
| Long sentences | Bordered list of options | Lesen 2 |

The answer counter stays next to the submission button while a section is open. Submitting with unanswered questions asks for confirmation. On compact screens the reading text opens from its part or from the answer selection sheet.

The source and licence of a passage or recording open with the ⓘ button next to the part's title. CC BY needs the attribution next to the material, but learners rarely need it, so it is not part of the instruction. Android keeps showing it at the end of the instruction.

## iPad

From the regular width class the content keeps the width of the screen instead of a narrow column (up to 1100 pt):

- a part with a text shows it on the left and the questions on the right, like an answer sheet; a part with a recording shows the player on top and the questions in two columns below it;
- Schreiben shows the task and the photo buttons on the left and a tall letter field on the right;
- feedback shows the task points and the mistakes side by side;
- Home lays out its cards and section tiles in a grid.

New components are added once they repeat in real screens. For study screens these are the question card, the answer confirmation and the register comparison. Every reusable component gets an example in the catalog and a check of its important states.

On iPhone the letter editor can open the assignment from the keyboard toolbar and return to the draft with the keyboard ready. In a reviewed letter the practice suggested by the feedback is the main action.

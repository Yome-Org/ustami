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

New components are added once they repeat in real screens. For study screens these are the question card, the answer confirmation and the register comparison. Every reusable component gets an example in the catalog and a check of its important states.

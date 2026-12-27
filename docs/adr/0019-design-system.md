# ADR 0019. Native components and visual references

**Status: the direction is accepted, the introduction has begun.**

We use a shared palette and shared rules for the hierarchy of actions, and build the components with the tools of each platform. The desktop admin panel keeps its own layout and CSS tokens. The mobile app keeps the semantics of native buttons, dynamic type and system themes.

The public [design catalog](../../design/README.md) records the tokens and components in use. The first elements are the main and secondary action, the notice and the metric card. Visual component tests use fixed data on iOS, Android and in the admin panel. Full-screen scenarios check the composition. The [test budget](../../TESTING.md#test-budget-and-scenario-review) limits the number of comparisons.

## Navigation and adaptive layouts

From the pilot build the iOS app uses tab navigation (Home, Practice, Progress, Settings) instead of one long home screen, and an attempt opens full screen without tabs. It is a native full-screen cover over the tabs and not a replacement for them: the tabs keep their state and scroll position, the system animates opening and closing, and everything that follows inside the attempt stays in the same cover. Answer controls follow the shape of the options: a segmented control for a few short options, a menu for options shared by a whole part, a list for long sentences. On iPad the screens use two columns instead of a narrow centred column. Source and licence notes move from the instruction to an ⓘ popover; the API serves them as a separate `credit` field of the part and still appends them to the instruction for clients released before the field.

The `Tab` API and `sidebarAdaptable` need iOS 18, so the minimum version rises from iOS 17 to iOS 18. Android has the same four tabs in a bottom navigation bar, as an exception to [ADR 0015](0015-pilot-platform-focus.md). Since the exam screens followed, it shows the credit behind the same ⓘ button, uses the same answer controls and places text and questions side by side on wide screens, all with Material components. The colours of the app stay fixed on Android and do not follow the wallpaper (dynamic colour), because green, amber and red carry the meaning of an answer. The [design catalog](../../design/README.md) describes the screens and controls.

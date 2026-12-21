# ADR 0019. Native components and visual references

**Status: the direction is accepted, the introduction has begun.**

We use a shared palette and shared rules for the hierarchy of actions, and build the components with the tools of each platform. The desktop admin panel keeps its own layout and CSS tokens. The mobile app keeps the semantics of native buttons, dynamic type and system themes.

The public [design catalog](../../design/README.md) records the tokens and components in use. The first elements are the main and secondary action, the notice and the metric card. Visual component tests use fixed data on iOS, Android and in the admin panel. Full-screen scenarios check the composition. The [test budget](../../TESTING.md#test-budget-and-scenario-review) limits the number of comparisons.

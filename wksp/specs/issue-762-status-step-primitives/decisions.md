# Decisions — #762 Status Step Primitives

## D1: Layered architecture over flat extraction

**Choice:** Four-layer composable architecture (types → atoms → item → list) where each layer is independently useful
**Alternatives:**
- Flat extraction — move goal-progress components directly into pages-primitives. Faster but couples the primitive to one consumer's shape.
- Render functions only — no web components, just template helpers. Maximum flexibility but every consumer rewires keyboard nav and connectors.
**Rationale:** Each layer is a complete abstraction. Someone building a custom layout can use just the status dot; someone building a full list gets connectors, keyboard nav, and direction for free. Domain components (goal-progress, event timeline) compose at whatever layer fits.
**Trade-offs:** More surface area to maintain than a flat extraction. Justified by the number of consumers (goal-progress, event timeline, future narrative/document timelines).
**Sources:** packages/pages-primitives/src/ (existing behavioral primitives pattern), packages/pages-viz/src/components/event-timeline/renderers/ (render function pattern), packages/pages-goal-progress/src/ (web component pattern)
**Exploration:** quick
**Status:** captured

## D2: Vertical and horizontal as composable list instances, not modes

**Choice:** `StatusStepList` with a `direction` property. Each instance owns its direction, connectors, and keyboard nav axis. Nesting is natural composition — a vertical list item's content can contain a horizontal list (or vice versa).
**Alternatives:**
- Separate `VerticalStepList` / `HorizontalStepList` components — clearer names but duplicates logic and prevents direction switching at runtime.
- Single component with layout as a mode toggle — implies the two are interchangeable views of the same data, which isn't always true when nested.
**Rationale:** One component, direction-aware. Nesting works because each instance handles its own keyboard axis (up/down vs left/right) with no conflict. Connectors adapt to direction automatically.
**Trade-offs:** Slightly more complex component internals than separate components, but far less duplication.
**Sources:** packages/pages-primitives/src/a11y/roving-tabindex.ts (RovingTabindexMixin already supports direction), packages/pages-viz/src/components/event-timeline/renderers/vertical.ts, horizontal.ts (existing direction-specific renderers)
**Exploration:** quick
**Status:** captured

## D3: Domain concepts (goals, steps) are consumer-layer concerns, not primitives

**Choice:** The primitive layer knows about status-indicated items in directional lists. "Goals", "steps", "events", "stages" are domain vocabulary applied by consumer components.
**Alternatives:**
- Encode domain concepts in the primitive (e.g., GoalStepList) — couples the primitive to one use case.
**Rationale:** The same visual pattern (dot + label + connector) serves goals, timeline events, pipeline stages, and future use cases. The primitive should not privilege any domain.
**Trade-offs:** Consumer components need a thin mapping layer (e.g., `GoalNode` → `StatusStepNode`).
**Sources:** packages/pages-goal-progress/src/types.ts (GoalNode), packages/pages-viz/src/components/event-timeline-types.ts (EventTimelineNode)
**Exploration:** quick
**Status:** captured

## D4: Web component at list level, render functions at atom/item level

**Choice:** `StatusStepList` is a web component (owns keyboard nav, direction, connector rendering). Status dot and item rendering are render functions/CSS — composable inside any component's template.
**Alternatives:**
- Web components at every level — heavier, shadow DOM boundaries between list and items complicate keyboard nav queries.
- Render functions at every level — maximum flexibility but every consumer re-implements keyboard nav and connector logic.
**Rationale:** The list is where behavioral complexity lives (keyboard nav, direction-aware layout, connector insertion). That earns a component boundary. Dots and items are visual — render functions keep them lightweight and composable.
**Trade-offs:** Items rendered via callback don't get shadow DOM encapsulation — their styles live in the list's shadow root or the consumer's.
**Sources:** packages/pages-primitives/src/a11y/roving-tabindex.ts (mixin works on host's shadow root children)
**Exploration:** quick
**Status:** captured

## D5: Render callback over slots for item rendering

**Choice:** `StatusStepList` takes a `.renderItem` callback that returns a `TemplateResult` for each item. The list wraps each result in a focusable container and inserts connectors between items. Optional `.renderConnector` callback overrides default connector rendering.
**Alternatives:**
- Slots with consumer-managed DOM children — consumer must wire up keyboard targets and connector insertion manually, defeating the purpose of the list primitive.
- Fixed item template with configurable properties — not flexible enough for the range of consumer needs (goal-progress shows description, event timeline shows timestamp/actor/expandable detail).
**Rationale:** The list needs to own the DOM structure (focusable wrappers, connector insertion, keyboard targets) while letting consumers control what's inside each item. Render callbacks give both: list owns structure, consumer owns content.
**Trade-offs:** Render callbacks are less declarative than slots. Consumers pass functions rather than markup. This is the standard Lit pattern for delegated rendering.
**Sources:** packages/pages-viz/src/components/PagesEventTimeline.ts:282-299 (existing render delegation pattern in EventTimeline)
**Exploration:** quick
**Status:** captured

## D6: Primitive is TS-only, no YAML surface

**Choice:** `StatusStepList` is a pure Lit web component in `pages-primitives` with no `PagesElement` base, no data binding, no YAML component type. YAML composition happens at the domain layer — `PagesGoalProgress` and `PagesEventTimeline` already have YAML surfaces and compose the primitive internally.
**Alternatives:**
- Add a `StatusStepListProps` YAML type and extend `PagesElement` — adds data binding to the primitive, blurring the boundary between primitive and domain component.
- Thin YAML wrapper in `pages-viz` — extra layer without clear value since domain components already serve that role.
**Rationale:** YAML is for composing application-level components, not lower-level component building blocks. The primitive is an implementation detail of domain components, not something page authors compose directly.
**Trade-offs:** A page author can't drop `status-step-list` into YAML without a domain wrapper. This is intentional — the primitive lacks data binding and default column mapping.
**Sources:** packages/pages-component/src/model/displayer-types.ts:320-324 (EventTimelineProps pattern), packages/pages-goal-progress/src/pages-goal-progress.ts (domain component pattern)
**Exploration:** quick
**Status:** captured

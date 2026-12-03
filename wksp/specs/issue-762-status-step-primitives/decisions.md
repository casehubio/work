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

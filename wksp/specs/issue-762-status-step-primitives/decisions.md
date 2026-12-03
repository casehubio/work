# Decisions — #762 Status Step Primitives

## D1: Three-layer architecture over flat extraction

**Choice:** Three-layer composable architecture (types → item render function → list component) where each layer serves a demonstrated need
**Alternatives:**
- Four layers (types → atoms → item → list) — adds a standalone "status dot" atom. No existing consumer uses a dot independently of an item; the atom layer is an abstraction without a demonstrated consumer.
- Flat extraction — move goal-progress components directly into pages-primitives. Faster but couples the primitive to one consumer's shape.
- Render functions only — no web components, just template helpers. Maximum flexibility but every consumer rewires keyboard nav and connectors.
**Rationale:** The dot is an internal rendering detail of the item, not an independent abstraction — in every existing consumer (GoalBreadcrumbItem, vertical.ts, horizontal.ts) the dot is structurally embedded and never used alone. Three layers provide full composability: types for interop, item render function for visual customisation, list component for behavioral complexity (keyboard nav, connectors, direction). The design is validated against 2 known in-repo consumers (goal-progress, event-timeline). Cross-repo consumers (mosaic timelines) may adopt but do not drive architectural choices.
**Trade-offs:** More surface area than flat extraction. If a standalone dot is ever needed, it can be extracted from the item render function — but YAGNI until then.
**Sources:** packages/pages-goal-progress/src/goal-breadcrumb-item.ts (dot embedded in item), packages/pages-viz/src/components/event-timeline/renderers/vertical.ts (dot embedded in node), packages/pages-viz/src/components/event-timeline/renderers/horizontal.ts (dot embedded in stage)
**Exploration:** quick
**Status:** revised — collapsed from four layers to three; removed atom layer (R1-02, R1-03, R1-09)

## D2: Vertical and horizontal as composable list instances, not modes

**Choice:** `StatusStepList` with a `direction` property. Each instance owns its direction, connectors, and keyboard nav axis.
**Alternatives:**
- Separate `VerticalStepList` / `HorizontalStepList` components — clearer names but duplicates logic and prevents direction switching at runtime.
- Single component with layout as a mode toggle — implies the two are interchangeable views of the same data, which isn't always true.
**Rationale:** One component, direction-aware. Each instance handles its own keyboard axis (up/down vs left/right). Connectors adapt to direction automatically. Justified by existing consumers: PagesGoalProgress uses vertical, PagesEventTimeline uses vertical and horizontal. Nesting (a vertical item containing a horizontal list) is an emergent property of the design — not a design driver.
**Trade-offs:** Slightly more complex component internals than separate components, but far less duplication. Compact timeline layout (summary visualisation, not a navigable list) is out of scope — PagesEventTimeline retains its own compact renderer. Migration from inline keyboard handlers to RovingTabindexMixin adds Home/End key support, which is a WAI-ARIA APG compliance fix for the current non-compliant event-timeline keyboard handling.
**Sources:** packages/pages-primitives/src/a11y/roving-tabindex.ts (RovingTabindexMixin already supports direction), packages/pages-viz/src/components/event-timeline/renderers/vertical.ts, horizontal.ts (existing direction-specific renderers), packages/pages-goal-progress/src/pages-goal-progress.ts (already uses RovingTabindexMixin)
**Exploration:** quick
**Status:** revised — removed nesting as rationale; acknowledged compact timeline exclusion and migration behavioral change (R1-06, R1-08)

## D3: Domain concepts (goals, steps) are consumer-layer concerns, not primitives

**Choice:** The primitive layer uses semantic visual variants (`success | warning | danger | neutral | info | accent`) for styling, not domain status values. "Goals", "steps", "events", "stages" are domain vocabulary applied by consumer components. Consumer components map domain status to visual variant (e.g., `satisfied → success`, `active → accent`, `pending → neutral`, `blocked → danger`).
**Alternatives:**
- Encode domain concepts in the primitive (e.g., GoalStepList) — couples the primitive to one use case.
- Define a fixed union status type in the primitive (`completed | active | pending | failed | skipped | blocked`) — embeds domain knowledge in what should be a visual primitive, violating domain-freedom. Every new consumer status would require a primitive update.
**Rationale:** The same visual pattern (dot + label + connector) serves goals, timeline events, pipeline stages, and future use cases. The primitive should not privilege any domain. Semantic variants align with the existing `PagesStatusDot` component's vocabulary and the design token system — both map variants to the same `--pages-{variant}-9` tokens.
**Trade-offs:** Consumer components need a variant mapping function (e.g., `goalStatusToVariant(status: GoalStatus): Variant`). With the render callback's closure over domain data, `StatusStepNode` only needs `id`, `label`, and `variant` — a genuinely thin type.
**Sources:** packages/pages-goal-progress/src/types.ts (GoalStatus: satisfied|active|pending|blocked), packages/pages-viz/src/components/event-timeline-types.ts (EventNodeStatus: completed|active|pending|failed|skipped), packages/pages-ui-components/src/status-dot/pages-status-dot.ts (variant: success|warning|danger|neutral|info|accent)
**Exploration:** quick
**Status:** revised — added variant-based visual vocabulary; clarified mapping is variant assignment, not status translation (R1-05)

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
**Sources:** packages/pages-viz/src/components/event-timeline/renderers/vertical.ts (renderVerticalTimeline takes options bag with renderNode/renderDetail callbacks), packages/pages-viz/src/components/event-timeline/renderers/horizontal.ts (renderHorizontalTimeline takes options bag with renderNode callback)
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

## D7: Variant-based visual vocabulary aligned with PagesStatusDot

**Choice:** The primitive's visual styling uses semantic variants (`success | warning | danger | neutral | info | accent`) — the same vocabulary as `PagesStatusDot` in `pages-ui-components`. Both map to the same design token variables (`--pages-{variant}-9`). `PagesStatusDot` remains available as a standalone web component for contexts outside status step lists. The in-list dot is CSS inside the list's shadow root, not a separate component, because shadow DOM boundaries between list and items would complicate keyboard nav queries.
**Alternatives:**
- Define a new domain-specific status type (`completed | active | pending | failed | skipped | blocked`) — creates a parallel vocabulary disconnected from the token system. Every new domain status requires a primitive update.
- Reuse `PagesStatusDot` as a web component inside the list — introduces a shadow DOM boundary between the list and each dot, complicating roving tabindex queries. Currently no consumer uses `PagesStatusDot` (it's exported but unused), so this would not simplify adoption.
**Rationale:** One visual vocabulary across the platform. Consumers translate domain status to variant once at the mapping layer. The dot's visual rendering inside StatusStepList uses the same design tokens as `PagesStatusDot`, ensuring visual consistency without component coupling.
**Trade-offs:** None significant — this is strictly a unification. PagesStatusDot and the in-list dot serve different compositional contexts (standalone vs embedded) but share visual identity.
**Sources:** packages/pages-ui-components/src/status-dot/pages-status-dot.ts (variant vocabulary and token usage)
**Exploration:** surfaced by review (R1-02, R1-05)
**Status:** captured

## D8: Compact timeline excluded from StatusStepList scope

**Choice:** `PagesEventTimeline`'s compact layout (`renderCompactTimeline`) is out of scope for `StatusStepList`. The event-timeline composes `StatusStepList` for vertical and horizontal layouts, and retains its own compact renderer. This is partial adoption, not a deficiency.
**Alternatives:**
- Force compact into StatusStepList — the compact layout is a summary visualisation (`role="img"`, single-click-to-expand), not a navigable list (`role="list"`, per-item keyboard nav). Different interaction model, different ARIA semantics.
- Abandon StatusStepList for event-timeline entirely — throws away the shared keyboard nav, connector, and direction logic that vertical and horizontal layouts genuinely share.
**Rationale:** A summary visualisation is architecturally distinct from a navigable list. Compact renders a temporal strip with weighted spacing, truncation (+N ellipsis), and alternating label positioning — none of which generalise to other consumers. Keeping it domain-specific is correct layering.
**Trade-offs:** PagesEventTimeline has two composition patterns: StatusStepList for vertical/horizontal, direct rendering for compact. This is explicit and intentional.
**Sources:** packages/pages-viz/src/components/event-timeline/renderers/compact.ts (summary visualisation with role="img"), packages/pages-viz/src/components/PagesEventTimeline.ts:263-303 (layout dispatch)
**Exploration:** surfaced by review (R1-06)
**Status:** captured

## D9: StatusStepList belongs in pages-primitives, not a new package

**Choice:** `StatusStepList` goes in `@casehubio/pages-primitives` under a `status-step/` sub-path, following the sub-path export convention (`@casehubio/pages-primitives/status-step`).
**Alternatives:**
- New package `@casehubio/pages-status-step` — follows the `pages-goal-progress`, `pages-filter-bar` pattern of purpose-built packages. But those are domain components with YAML surfaces and data binding. StatusStepList is an infrastructure primitive — a building block for domain components.
**Rationale:** `pages-primitives` already hosts visual infrastructure components beyond a11y mixins: `PagesModal`, `PagesContextMenu`, `PagesDockWorkbench`, playbook primitives. These are all Lit components that domain components compose internally but page authors don't use directly. StatusStepList fits this pattern. The sub-path export convention (`@casehubio/pages-primitives/status-step`) ensures discoverability and side-effect isolation per the web-component-strategy protocol.
**Trade-offs:** ARC42STORIES.MD describes pages-primitives as "a11y mixins" only — this is outdated. The package's actual identity is "Lit infrastructure components" (a11y, modal, context-menu, dock, playbook, and now status-step). ARC42STORIES.MD should be updated to reflect current scope.
**Sources:** packages/pages-primitives/src/ (contains a11y/, modal/, context-menu/, dock/, playbook/), docs/protocols/casehub/web-component-strategy.md (sub-path export convention)
**Exploration:** surfaced by review (R1-07)
**Status:** captured

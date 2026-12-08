# Design Decisions — Action Cards in Avatar Conversation Context (#303)

## D1: Action card type resolution strategy

**Choice:** Content-type based — action cards carry a typed `cardType` discriminator, and the registry maps `cardType` to a renderer function. Known platform card types are expressed as a type union (`KnownCardType`) with a string escape hatch for app-specific types. Unregistered cardType values fall back to a generic card renderer showing raw data (following the `routingRendererRegistry` precedent where `registry.get(type) ?? renderGenericLayout`).
**Alternatives:**
- Tool-name based — map MCP tool names to components. Fragile: tool names change across API refactors, and many tools produce the same domain object (N:1 mapping requires N entries)
- registerPanel pattern (pages-runtime) — maps `typeName → tagName` (string → string), separating type resolution from component instantiation. Avoids TemplateResult dependency entirely but loses the ability to pass typed data directly to renderers; requires DOM attribute/property marshalling.
- routingRendererRegistry pattern (agent-viewer) — maps `type → (data) => TemplateResult`. Consumer-co-located. Direct precedent for the chosen approach.
- ProviderBrandRegistry (connection-manager) — class-based with built-in defaults and `register()` method. Instance-scoped rather than module-scoped.
**Rationale:** Domain types (work-item, approval-gate, commitment) are stable platform concepts. Tool names are app-specific and volatile. Multiple tools producing the same domain type resolve to the same card automatically. TemplateResult-based renderers are the right abstraction level — they compose naturally with Lit's rendering model and allow typed data flow without DOM marshalling.
**Trade-offs:** Requires the host application to construct ActionCardTurn with appropriate cardType; slightly more structured contract than raw tool output. Fallback renderer ensures graceful degradation for unregistered card types.
**Sources:** `packages/agent-viewer/src/views/orchestration/routing-strategy-view.ts` (routingRendererRegistry precedent — fallback to renderGenericLayout), `pages-runtime/src/panel-registry.ts` (registerPanel string→string pattern), `components/connection-manager/src/controllers/provider-brand-registry.ts` (ProviderBrandRegistry class pattern)
**Exploration:** quick
**Status:** revised — R1: added registerPanel/routingRendererRegistry/ProviderBrandRegistry as evaluated alternatives; added typed cardType union; added fallback strategy

## D2: Turn type modelling

**Choice:** New `ActionCardTurn` type as a member of the `ConversationTurn` discriminated union. The turn carries `cardType: CardType`, typed `cardData: T`, and optional `sourceToolCall: { toolName: string; toolArgs?: Record<string, unknown> }` for provenance when the card originated from a tool result.
**Alternatives:**
- Enhance existing ToolCallTurn with optional cardType/cardData fields — rejected: ConfirmationTurn is already a separate union member for a non-tool-call interaction type, establishing the precedent. Extending ToolCallTurn would couple presentation to the interaction model, pollute ToolCallTurn with optional fields, and preclude spontaneous agent-initiated cards (trust alerts, proactive work item surfacing) without wrapping in a fake tool call.
- Separate ActionCardTurn without sourceToolCall — rejected: tool provenance is valuable context ("Agent called tasks/create → here's the work item"). The optional field preserves this without requiring it.
**Rationale:** An action card is a presentation of a domain object, which may or may not originate from a tool call. This is conceptually distinct from the tool interaction itself. ConfirmationTurn proves the union approach works. Host apps that don't support action cards never construct ActionCardTurn — zero migration burden. Renderers get a clean type guard: `turn.type === 'action-card'`. Card data uses typed interfaces from mosaic-core (e.g., ApprovalGateData, WorkItemData) rather than `Record<string, unknown>`, consistent with the TypedDataSet philosophy (Chapter 4, #44–#50).
**Trade-offs:** One more union member in ConversationTurn; host apps must construct a new turn type (but this is explicit and type-safe)
**Sources:** `packages/avatar/src/types.ts` (ConversationTurn union — ConfirmationTurn precedent for separate union member), `packages/avatar/src/casehub-transcript.ts` (render dispatch with type-based branching)
**Exploration:** quick
**Status:** revised — R1: changed from ToolCallTurn extension to separate ActionCardTurn union member; typed cardData replaces Record<string, unknown>; added sourceToolCall for provenance; added spontaneous card support

## D3: Registry location

**Choice:** Registry API in the avatar package (alongside `casehub-transcript.ts`), card type definitions (TypeScript interfaces for card data) in mosaic-core as domain types
**Alternatives:**
- Registry in mosaic-core — rejected: mosaic-core has zero TemplateResult dependency (confirmed: only imports `css` from Lit, returning CSSResult). Adding a renderer registry would introduce a new category of dependency — from pure types/styling to rendering output. All three cited precedent registries (registerStatus, routingRendererRegistry, ProviderBrandRegistry) live OUTSIDE mosaic-core, contradicting the original claim of "following the registerStatus pattern exactly." mosaic-core's status.ts imports registerStatus FROM pages-ui-components and re-exports it — mosaic-core is a consumer of that registry, not its owner.
- Registry in pages-ui-components (like status-registry) — not applicable: action card rendering is mosaic-specific, not a generic pages concern.
**Rationale:** Follows the routingRendererRegistry precedent exactly: registry lives alongside the consumer component (routing-strategy-view.ts has routingRendererRegistry and is also the LitElement that calls `registry.get(type) ?? fallback`). Similarly, the action card registry lives in the avatar package alongside casehub-transcript.ts. Host apps already import avatar to use the transcript — adding a registration call at bootstrap is the established pattern.
**Trade-offs:** Avatar package gains the registration API surface; apps that want to register card types must import from avatar (but they already depend on avatar to use the transcript)
**Sources:** `packages/agent-viewer/src/views/orchestration/routing-strategy-view.ts` (routingRendererRegistry — consumer-co-located, same module registers built-ins AND exports registration function), `packages/mosaic-core/src/types/status.ts` (re-exports registerStatus from pages-ui-components, NOT the registry owner), `components/connection-manager/src/controllers/provider-brand-registry.ts` (ProviderBrandRegistry — component-co-located)
**Exploration:** quick
**Status:** revised — R1: moved from mosaic-core to avatar package; corrected factual error about TemplateResult dependency; corrected misinterpretation of registerStatus ownership; type definitions remain in mosaic-core

## D4: Inline sizing and chrome

**Choice:** Wrapper `<action-card-container>` custom element rendering in light DOM (no shadow root) providing consistent transcript chrome (border, max-width, optional header), with inner component adapting via CSS containment. Uses `createRenderRoot() { return this; }` to render within the transcript's shadow root, eliminating the nested shadow boundary problem.
**Alternatives:**
- Shadow DOM container — rejected: ARC42STORIES §6 documents three classes of shadow DOM rendering problems (CSS scoping #67, native `<select>` positioning in nested shadow roots, dead CSS with missing JS wiring #82). An additional shadow boundary between the transcript and embedded components would reproduce these documented failure modes. Components using `position: absolute` popups (approval-gate's confirmation dialog) would face the nested-shadow-root positioning problem.
- Renderer responsibility — each registered renderer handles its own sizing/styling. Full control per card type but repeats layout boilerplate across every registration.
- Slot-based composition (per issue #303 description) — rejected: slots are for static composition points (a panel host receiving a fixed set of child components, per extension point protocol). Action cards are dynamically resolved from a registry at render time — render functions are the right mechanism, consistent with routingRendererRegistry.
**Rationale:** Consistent container gives action cards a recognizable visual identity in the transcript. Renderer focuses on content; container handles placement. Single place for shared features (collapse/expand, loading states, error boundaries). Light DOM rendering means embedded components (which keep their own shadow DOM) work identically to standalone — one shadow boundary, same as direct usage.
**Trade-offs:** Less flexibility for card types that want radically different layouts; light DOM means container styles must be scoped via CSS classes rather than shadow encapsulation (acceptable since the container lives inside the transcript's shadow root anyway)
**Sources:** `packages/avatar/src/casehub-transcript.ts` (existing turn styling: tool-call at max-width 85%, confirmation with border), ARC42STORIES §6 (shadow DOM rendering contracts — three documented failure classes)
**Exploration:** quick
**Status:** revised — R1: changed from shadow DOM to light DOM rendering; explicitly addressed shadow DOM risks from ARC42STORIES §6; added slot-based alternative with rejection rationale

## D5: Interactivity model

**Choice:** Fully interactive with lifecycle management — embedded components work as they do standalone, with viewport-aware mounting and focus containment.
**Alternatives:**
- Read-only snapshot — show domain object state as visual summary, click through to full component for actions. Simpler and safer but reduces the transcript to a passive log.
- Fully interactive without lifecycle management — original choice; rejected due to O(n) memory and timer accumulation proportional to conversation length (existing `_checkExpiry()` timer already shows this problem at small scale).
**Rationale:** The transcript becomes an action surface. Approval buttons, delegation actions, and form submissions work inline. Events bubble through composed DOM as usual. Stale action handling is a renderer concern (disable buttons on terminal states).
**Lifecycle management strategy:**
1. **Viewport-aware mounting** — only components within or near the viewport are fully mounted with reactive lifecycle. Cards scrolled sufficiently off-screen have their lifecycle suspended (disconnectedCallback). IntersectionObserver on each `<action-card-container>` manages mount/unmount.
2. **State snapshot on unmount** — when a component is unmounted due to scrolling, its last rendered state is captured (serialized card data + visual state) for seamless re-mount.
3. **Concurrent interactive cap** — configurable maximum (default: 10) of live interactive instances. Beyond this cap, oldest entries degrade to read-only state snapshots with a "click to reactivate" affordance.
**Focus containment strategy:** Action card containers use `tabindex="-1"` — focusable on explicit click but removed from the natural tab order. Chat input retains tab-order primacy. New action cards rendering and scrolling into view do NOT capture keyboard focus. Users must explicitly click into a card to interact with its controls.
**Trade-offs:** Viewport-aware mounting adds complexity; state snapshot serialization must handle component-specific state; cap-based degradation changes UX for older entries
**Sources:** `components/approval-gate/src/approval-gate.ts` (interactive gate with events, timers, submission state), `packages/avatar/src/casehub-transcript.ts` (existing confirmation turn is already interactive; `_checkExpiry()` runs 1s interval across ALL turns — the pattern that doesn't scale)
**Exploration:** quick
**Status:** revised — R1: added lifecycle management strategy (viewport-aware mounting, state snapshots, concurrent cap); added focus containment strategy (tabindex="-1", chat input primacy)

## D6: CardType tagging responsibility

**Choice:** Host application constructs `ActionCardTurn` objects, deciding which tool results (or spontaneous agent actions) warrant rich card rendering
**Alternatives:**
- MCP tool self-tagging — tools include cardType in their result JSON. Couples tools to UI presentation concerns; tool authors must know about the card registry. Violates separation of concerns.
- Transcript-side inference — the transcript infers card type from tool result content or tool name. D1 already rejected tool-name-based mapping as fragile. Content-based inference requires heuristics that will be wrong.
- Configuration-driven mapping table — host app provides a static mapping (tool name → card type) at bootstrap. Less flexible than code-based construction but simpler. Viable as a convenience API on top of the host-constructs approach.
**Rationale:** Follows the ConfirmationTurn precedent — the host app decides when to create a confirmation turn, not the MCP tool. The host app has domain knowledge of its MCP tool landscape and can map specific tool results to card types. For spontaneous cards (D2), the host app decides when agent events warrant card rendering.
**Trade-offs:** Each host app must implement the tool-result-to-ActionCardTurn mapping; potential for inconsistency across apps. A convenience mapping API (tool name → card type) can reduce boilerplate for the common case.
**Sources:** `packages/avatar/src/casehub-transcript.ts` (host constructs ConversationTurn objects and passes them as the `turns` property)
**Exploration:** implicit decision surfaced by review
**Status:** captured

## D7: Registration conflict semantics

**Choice:** Error-on-duplicate — `registerActionCard` throws if a renderer for the given `cardType` is already registered. Intentional override uses a separate `replaceActionCard(cardType, fn)` API that documents the intent.
**Alternatives:**
- Last-wins silently (like routingRendererRegistry and registerStatus) — simple but dangerous for cross-app registries where app B unknowingly replaces app A's card renderer. The existing precedents work because they are single-module or single-package registries; action cards span multiple apps.
- First-wins with warning — registration after the first is a no-op with a console warning. Safe against accidental override but prevents intentional customization without a separate API.
**Rationale:** An action card registry spans multiple apps and packages. Silent override creates hard-to-debug rendering bugs where app B's bootstrap order changes and suddenly app A's cards look different. Error-on-duplicate makes conflicts visible immediately. The separate `replaceActionCard` API makes intentional override explicit and auditable.
**Trade-offs:** Apps that legitimately want to customize built-in card renderers must use a different API call (replaceActionCard vs registerActionCard). This is intentional friction — customization should be visible.
**Sources:** `packages/agent-viewer/src/views/orchestration/routing-strategy-view.ts` (routingRendererRegistry uses Map.set — last-wins), `packages/mosaic-core/src/types/status.ts` (registerStatus uses last-wins — appropriate for single-module usage)
**Exploration:** implicit decision surfaced by review
**Status:** captured

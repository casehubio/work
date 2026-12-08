# Design Decisions — Action Cards in Avatar Conversation Context (#303)

## D1: Action card type resolution strategy

**Choice:** Content-type based — tool results carry a `cardType` discriminator, and the registry maps `cardType` to a renderer function
**Alternatives:**
- Tool-name based — map MCP tool names to components. Fragile: tool names change across API refactors, and many tools produce the same domain object (N:1 mapping requires N entries)
**Rationale:** Domain types (work-item, approval-gate, commitment) are stable platform concepts. Tool names are app-specific and volatile. Multiple tools producing the same domain type resolve to the same card automatically.
**Trade-offs:** Requires the backend to tag tool results with cardType; slightly more structured contract than raw tool output
**Sources:** `packages/agent-viewer/src/views/orchestration/routing-strategy-view.ts` (routingRendererRegistry precedent), `packages/mosaic-core/src/rendering/status-registry.ts` (registerStatus pattern)
**Exploration:** quick
**Status:** captured

## D2: Turn type modelling

**Choice:** Enhance existing `ToolCallTurn` with optional `cardType: string` and `cardData: Record<string, unknown>` fields
**Alternatives:**
- New `ActionCardTurn` type in the `ConversationTurn` union — clean separation but duplicates the "agent did something" concept and forces the host to construct a separate turn type
**Rationale:** An action card IS a tool result rendered rich. Keeping it on ToolCallTurn preserves tool name/args as accessible context ("Agent called tasks/create → here's the work item") and means the host enriches the existing turn rather than constructing a new one.
**Trade-offs:** ToolCallTurn type becomes slightly more complex; renderers must handle the case where cardData may be incomplete
**Sources:** `packages/avatar/src/types.ts` (ConversationTurn union), `packages/avatar/src/casehub-transcript.ts` (render dispatch)
**Exploration:** quick
**Status:** captured

## D3: Registry location

**Choice:** Registry API in mosaic-core, consumption in avatar package
**Alternatives:**
- Registry in mosaic-core only — mosaic-core is types and utilities; a renderer registry depends on Lit TemplateResult, which is a rendering concern (but mosaic-core already has rendering utilities)
- Registry in avatar package — apps importing avatar to register card types feels backwards (avatar is a consumer, not a registration point)
**Rationale:** Follows the existing `registerStatus`/`lookupStatus` pattern exactly. mosaic-core owns the registry, components look up renderers, apps register at bootstrap.
**Trade-offs:** mosaic-core gains a dependency on Lit's TemplateResult type (already present via other rendering utilities)
**Sources:** `packages/mosaic-core/src/rendering/status-registry.ts` (registerStatus/lookupStatus pattern), `components/connection-manager/src/controllers/provider-brand-registry.ts` (ProviderBrandRegistry class pattern)
**Exploration:** quick
**Status:** captured

## D4: Inline sizing and chrome

**Choice:** Wrapper `<action-card-container>` element providing consistent transcript chrome (border, max-width, optional header), with inner component adapting via CSS containment
**Alternatives:**
- Renderer responsibility — each registered renderer handles its own sizing/styling. Full control per card type but repeats layout boilerplate across every registration.
**Rationale:** Consistent container gives action cards a recognizable visual identity in the transcript. Renderer focuses on content; container handles placement. Single place for shared features (collapse/expand, loading states, error boundaries).
**Trade-offs:** Less flexibility for card types that want radically different layouts; wrapper adds one extra DOM layer
**Sources:** `packages/avatar/src/casehub-transcript.ts` (existing turn styling: tool-call at max-width 85%, confirmation with border)
**Exploration:** quick
**Status:** captured

## D5: Interactivity model

**Choice:** Fully interactive — embedded components work as they do standalone (buttons fire events, forms submit, state updates)
**Alternatives:**
- Read-only snapshot — show domain object state as visual summary, click through to full component for actions. Simpler and safer but reduces the transcript to a passive log.
**Rationale:** The transcript becomes an action surface. Approval buttons, delegation actions, and form submissions work inline. Events bubble through composed DOM as usual. Stale action handling is a renderer concern (disable buttons on terminal states).
**Trade-offs:** Focus management with chat input; event bubbling needs care; stale transcript entries must degrade gracefully (disable actions on completed/expired items)
**Sources:** `components/approval-gate/src/approval-gate.ts` (interactive gate with events), `packages/avatar/src/casehub-transcript.ts` (existing confirmation turn is already interactive with approve/decline buttons)
**Exploration:** quick
**Status:** captured

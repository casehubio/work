# Decisions — #1260 Implementation Intentions: Goal-Directed Habit Overrides

## D1: Formation — dual-path: goal-graph derived + explicit declaration

**Choice:** Two formation paths for implementation intentions:
1. **Goal-graph derived:** When a GOAL node has a `blocks` edge to a BEHAVIORAL node, the system infers an implementation intention (the goal blocks the habitual response; the goal's description provides the replacement behavior).
2. **Explicit declaration:** Host or agent sets `intention-trigger`, `intention-suppress`, `intention-replace` properties directly on GOAL nodes (e.g., extracted from conversation by MindMapExtractor).

**Alternatives:**
- Goal-graph only — no explicit declaration mechanism. Relies entirely on structural inference, which may miss intentions that don't have graph edges yet.
- Explicitly declared only — requires all intentions to be manually registered. Misses organic goal→habit relationships already present in the graph.
- Planner-driven formation — desiredstate/engine planner generates intentions when plans conflict with habits. Deferred: adds cross-repo dependency and planner integration complexity beyond Scale S.

**Rationale:** Both paths serve different use cases. The graph-derived path captures intentions that emerge from goal management (a goal to "be more assertive" that `blocks` a "withdraw" attractor). The explicit path handles direct statements ("when someone criticises me, I want to respond constructively instead of shutting down"). Planner integration is a natural follow-up once the core mechanism exists.

**Trade-offs:** Two formation paths means two code paths that could produce conflicting or duplicate intentions for the same habit. Resolution: explicit declarations take precedence over graph-derived (more specific wins).

**Sources:**
- Adriaanse et al. (2011) — implementation intentions as explicit if-then plans
- GoalVocabulary — existing `blocks` edge type with aliases `prevents`, `gates`
- #597 D8 — deferred implementation intentions as "goal-directed replacements, not habit system modifications"

**Exploration:** quick
**Status:** captured

## D2: Storage — properties on existing GOAL nodes

**Choice:** Three properties on existing GOAL subgraph nodes:
- `intention-trigger` — CAPS input node ID(s) identifying the triggering situation (e.g., `social_evaluation`, or pipe-delimited for multi-trigger: `social_evaluation|rejection`)
- `intention-suppress` — `caps-node-id` of the BEHAVIORAL attractor to override (e.g., `withdraw`)
- `intention-replace` — free-text replacement behavior description (e.g., `address the concern directly`)

For graph-derived intentions (GOAL node with `blocks` edge to BEHAVIORAL node): `intention-suppress` is derived from the BEHAVIORAL node's `caps-node-id`, `intention-trigger` from the BEHAVIORAL node's `dominant-input`, and `intention-replace` from the GOAL node's description. Explicit properties override graph-derived values.

**Alternatives:**
- New `suppresses` edge type from GOAL to BEHAVIORAL — graph-native but cross-subgraph edges (GOAL→BEHAVIORAL) are unusual in this codebase; adds GoalVocabulary entries for a relationship that's better modelled as a property annotation.
- Dedicated INTENTION nodes with Intentionlike trait — adds a new node concept when GOAL nodes already carry behavioral constraints. Would need lifecycle management (activation, expiry) that GOAL nodes already have.
- CBR records for intentions — reuses CBR similarity infrastructure. But implementation intentions are goal-directed and outcome-sensitive (unlike habits), so they belong in the goal lifecycle, not CBR.

**Rationale:** GOAL nodes already carry status, horizon, urgency, and feasibility. An implementation intention is a constraint on how a goal is pursued — it belongs as properties on the goal that declares it. The three properties are sufficient: trigger identifies when, suppress identifies what to override, replace identifies what to do instead.

**Trade-offs:** Stringly typed properties — no compile-time validation of trigger/suppress values against the CAPS topology. Mitigated by runtime validation in the rendering path (unknown caps-node-ids simply don't match).

**Sources:**
- Goallike trait interface — existing property infrastructure
- BEHAVIORAL node properties (caps-node-id, dominant-input) — the vocabulary the intention properties reference
- MindMapNode.property() — existing property access pattern

**Exploration:** quick
**Status:** captured

## D3: Rendering — override framing in BehavioralPromptSection, graded by reliability

**Choice:** BehavioralPromptSection gains a third check in the habit rendering path. After computing habit reliability for a matched BEHAVIORAL node, before rendering:

1. Query active GOAL nodes with `intention-suppress` matching the BEHAVIORAL node's `caps-node-id` and `intention-trigger` matching the current dominant input.
2. If a matching intention is found, render override framing instead of habit framing:
   - High reliability (≥ automaticBand, default 0.7): "You feel a strong automatic pull to [habit], but you've committed to [replacement] — it takes effort."
   - Moderate reliability (≥ pullBand, default 0.3): "You feel the pull to [habit], but your commitment to [replacement] kicks in."
3. If no matching intention, render normal habit framing (unchanged from #597).

Override framing replaces habit framing for the matched node — the habit is not rendered separately. The intention node's `intention-replace` text provides the replacement behavior.

**Alternatives:**
- Additive counter-framing — keep habit framing AND add intention framing. Creates two competing prompts; the LLM may ignore one or produce incoherent responses.
- Suppress habit rendering entirely — if intention matches, habit is invisible. Loses the felt tension between habit pull and goal-directed override, which is psychologically important (Adriaanse: the intention works *because* the cue triggers both the habit and the intention).
- Separate ImplementationIntentionPromptSection — dedicated section for intentions. Duplicates the BEHAVIORAL query and creates ordering/deduplication problems.

**Rationale:** Override framing captures the psychological reality: the habit fires (the cue is recognised), the automatic response begins, but the pre-committed intention intervenes. Graded tension reflects that overriding a strong automatic habit (reliability 0.9) requires more effort than overriding a moderate pull (reliability 0.4). The LLM decides whether the override succeeds — the prompt describes the tension, not the outcome.

**Trade-offs:** Additional MindMap query at render time (GOAL subgraph scan per habit match). Mitigated: the query filters on `intention-suppress` (narrow property filter) and only runs when the habit path is active (gated by HabitConfig.enabled + fresh classification).

**Sources:**
- BehavioralPromptSection — existing two-path rendering (#597 D4)
- HabitConfig.automaticBand, pullBand — existing band thresholds
- Adriaanse et al. (2011) — implementation intentions create cue-response competition at the moment of habit triggering

**Exploration:** quick
**Status:** captured

## D4: Architecture — no new modules, no new SPIs

**Choice:** Changes span existing modules only:
- `cognition` (BehavioralPromptSection): add intention query and override rendering in the habit path
- No new SPI (IntentionSource or similar) — BehavioralPromptSection queries MindMapStore directly for GOAL nodes with intention properties. This follows the existing pattern where BehavioralPromptSection queries BEHAVIORAL nodes from MindMapStore at render time.
- No new modules.

The MindMapStore dependency is already injected into BehavioralPromptSection. The GOAL query is the same API (`mindMapStore.search(MindMapQuery)`) used for the existing BEHAVIORAL query.

**Alternatives:**
- IntentionSource SPI in cognition-api — clean abstraction but premature: one consumer (BehavioralPromptSection), one source (GOAL nodes). Extractable as a trivial refactor when a second source (planner) materialises.
- New `cognition-intentions` module — the intention mechanism is 50-100 lines in BehavioralPromptSection. Not module-worthy.

**Rationale:** YAGNI. The existing MindMapStore query pattern handles the data access. An SPI with a single implementation is pure indirection cost. If the planner integration (#1260 follow-up) or another formation source materialises, extracting an SPI is a 30-minute refactor — the query is already isolated in a method.

**Trade-offs:** Direct MindMapStore coupling in BehavioralPromptSection for GOAL queries. If multiple consumers need intention data, extraction to an SPI will be needed. Acceptable for Scale S.

**Sources:**
- BehavioralPromptSection constructor — already takes MindMapStore
- MindMapQuery.of().withType().withPropertyFilter() — existing query API

**Exploration:** quick
**Status:** captured

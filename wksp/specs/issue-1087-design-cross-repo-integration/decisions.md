## D1: Core model — Agent Shortcut

**Choice:** IntentNormaliser is a universal shortcut capability for any agent. The agent is always the accountable executor. The shortcut is cached mechanical reasoning — when it hits, the agent executes without an LLM call. When it misses, the agent falls back to LLM reasoning. Either way, the action is the agent's.

**Alternatives:**
- Per-repo integration (separate wiring in life, agency, governance) — creates three different integration patterns for the same concept
- Enrichment-only model (IntentNormaliser augments LLM, never bypasses) — misses the primary value of cost/latency reduction for known patterns

**Rationale:** All inter-entity communication follows the same model: one entity talks to another. Whether a human says "check my balance" to their life Avatar or an agent sends a governance directive, it's a speech act. IntentNormaliser is the mechanical optimization of detecting and executing these speech acts. Qhorus corpus matching was the domain-specific prototype; IntentNormaliser is the generalised, learning version.

**Trade-offs:** Agents must be designed with the shortcut in mind — the mechanical path must produce the same result as the LLM path for the same intent. If the shortcut produces different behavior than the LLM would, the agent's accountability becomes ambiguous.

**Sources:**
- Phase 1–2 design spec: `platform/docs/specs/issue-1052-normalisation-engine/2026-12-08-intent-normaliser-design.md`
- Phase 3 composition promotion: `platform/docs/specs/issue-1052-normalisation-engine/2026-12-09-composition-promotion-design.md`
- Qhorus GovernanceActDetector, GovernanceActMatchingService, GovernanceExtractionLayer
- Life LifeAvatarResource, LifeCognitiveAgentService
- Agency ChannelAgentDispatcher, RoutingStrategy, DecisionScope

**Exploration:** deep-analysis
**Status:** captured

## D2: Governance act detection as the unified model

**Choice:** The qhorus governance act detection model (speech acts between entities) is the universal framework. Life's Avatar conversation is inter-entity speech acts — a human directing an agent. IntentNormaliser becomes the mechanical tier of this model. Life's messages should flow through qhorus governance act detection rather than going straight to LLM.

**Alternatives:**
- Keep life's Avatar separate from governance model — simpler initially but creates two parallel text processing pipelines with no learning loop sharing
- Abstract a new "intent dispatch" SPI in platform — wrong layer; platform is infrastructure, speech act detection is domain logic that belongs in qhorus

**Rationale:** "These were always agent tasks" — governance obligations, life commands, and agent-to-agent directives are all speech acts between entities. The system just needs a cached optimized execution path. Qhorus already models inter-entity communication as governance acts. Unifying life's Avatar into this model means one detection pipeline, one learning loop, one intent registry.

**Trade-offs:** Life gains a dependency on qhorus's governance model for message processing. This is architecturally correct (messages between entities ARE governance) but adds coupling. The build order already supports it: platform → qhorus → agency → life.

**Sources:**
- Qhorus GovernanceActDetector: detect(content, type, sender, channelId)
- Qhorus GovernanceExtractionLayer enum: CORPUS_MATCH, MCP_STRUCTURED, NLP_AUDIT (placeholder)
- Life LifeAvatarResource → LifeCognitiveAgentService → AgentSession (current, bypasses governance)

**Exploration:** deep-analysis
**Depends on:** D1 (Agent Shortcut model)
**Status:** captured

## D3: Capability name

**Choice:** TBD — awaiting user input

**Options under consideration:**
- **ReflexPath** — reflexes are learned responses that bypass deliberation; the agent develops reflexes for known intents
- **IntentReflex** — combines intent domain with reflex metaphor
- **MechanicalMemory** — the agent remembers how to handle known patterns
- Other — user preference

**Status:** pending

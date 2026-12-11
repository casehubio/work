## D1: Core model — Agent Reflex

**Choice:** IntentNormaliser is a universal reflex capability for any agent. The agent is always the accountable executor. The reflex is cached mechanical reasoning — when it hits, the agent executes without an LLM call. When it misses, the agent falls back to LLM reasoning. Either way, the action is the agent's. This is an NLP bypass for direct execution — to the user, it's invisible whether the LLM or the mechanical tier handled their request.

**Alternatives:**
- Per-repo integration (separate wiring in life, agency, governance) — creates three different integration patterns for the same concept
- Enrichment-only model (IntentNormaliser augments LLM, never bypasses) — misses the primary value of cost/latency reduction for known patterns

**Rationale:** All inter-entity communication follows the same model: one entity talks to another. Whether a human says "check my balance" to their life Avatar or an agent sends a governance directive, it's a speech act. IntentNormaliser is the mechanical optimization of detecting and executing these speech acts. Qhorus corpus matching was the domain-specific prototype; IntentNormaliser is the generalised, learning version. No existing agent framework (LangChain4j, CrewAI, AutoGen) has this — agents that learn to bypass LLM for known patterns.

**Trade-offs:** The mechanical path must produce the same result as the LLM path for the same intent. If the reflex produces different behavior, the agent's accountability becomes ambiguous. IntentNormaliser's confidence bands (AUTO_EXECUTE/CONFIRM/ESCALATE) and the learning loop's confirmation feedback mitigate this — only confirmed-correct resolutions become reflexes.

**Sources:**
- Phase 1–2 design spec: `platform/docs/specs/issue-1052-normalisation-engine/2026-12-08-intent-normaliser-design.md`
- Phase 3 composition promotion: `platform/docs/specs/issue-1052-normalisation-engine/2026-12-09-composition-promotion-design.md`
- Qhorus GovernanceActDetector, GovernanceActMatchingService, GovernanceExtractionLayer
- Life LifeAvatarResource, LifeCognitiveAgentService
- Agency ChannelAgentDispatcher, RoutingStrategy, DecisionScope

**Exploration:** deep-analysis
**Status:** captured

## D2: Unified speech act model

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
**Depends on:** D1 (Agent Reflex)
**Status:** captured

## D3: Layered integration — three execution tiers

**Choice:** The reflex capability has three layered execution tiers, all built on IntentNormaliser recognition:

1. **Governance reflex** — recognized speech act triggers governance pipeline (obligations, commitments, complex workflows). Integration point: qhorus GovernanceActDetector with IntentNormaliser-backed extraction layer.
2. **Direct dispatch reflex** — recognized simple command maps directly to MCP tool call. No LLM, no governance pipeline. Intent name → tool, extractedFields → tool parameters.
3. **ChatModel reflex** — transparent ChatModel wrapper that intercepts user text, tries IntentNormaliser, and for direct dispatch cases synthesizes the tool-call response without hitting the LLM API. Invisible to the agent.

**Alternatives:**
- Single integration point (all reflexes through governance) — forces simple MCP calls through the governance pipeline unnecessarily
- ChatModel only (all reflexes through ChatModel wrapper) — can't handle complex governance acts that aren't single tool calls

**Rationale:** Different speech acts have different execution complexity. "Check my balance" is a single MCP call. "I'll handle the quarterly report by Friday" triggers a governance workflow. The recognition engine is the same (IntentNormaliser), but the execution path diverges based on what was recognized. Layering allows each tier to handle its complexity level.

**Trade-offs:** Three tiers add architectural complexity. However, each tier is independently valuable and deployable. An application can use just the governance reflex, just the direct dispatch, or all three.

**Sources:**
- platform-api ConfidenceBand: AUTO_EXECUTE / CONFIRM / ESCALATE
- platform ChatModel / RoutingChatModel infrastructure
- Qhorus GovernanceActDetector execution model
- MCP tool infrastructure in platform mcp/

**Exploration:** deep-analysis
**Depends on:** D1 (Agent Reflex), D2 (Unified speech act model)
**Status:** captured

## D4: Capability name

**Choice:** TBD — awaiting user input

**Options under consideration:**
- **Reflex** — learned automatic response within bounded stimuli; defers complex situations to higher-order reasoning
- **DirectPath** — NLP direct to execution, no LLM in the middle
- **Impulse** — immediate response without deliberation
- Other — user preference

**Status:** pending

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

## D3: Single mechanism — mechanical substitution for the LLM reasoning step

**Choice:** The reflex is a single mechanism: mechanical substitution for the agent's LLM reasoning step. The agent's full pipeline runs unchanged — governance, routing, execution, everything. The ONLY thing that changes is: where the agent would call the LLM to interpret text, IntentNormaliser answers mechanically instead. The result is equivalent — as if the LLM had answered. The agent then proceeds as normal with that result, whether that means making an MCP call, triggering a governance workflow, or anything else.

**Alternatives:**
- Multiple tiers with different execution paths (governance tier, direct dispatch tier, ChatModel tier) — creates false distinctions; the agent's pipeline is the same regardless of how the text was interpreted
- Governance-only integration — unnecessarily limits the capability to one domain

**Rationale:** The reflex doesn't bypass the agent or its pipeline. It accelerates one step within it: "what does this text mean?" The agent is still the agent — it still runs its full governance, routing, and execution logic. The mechanical resolution is a substitution at the reasoning layer, transparent to everything above and below it. Whether the agent then makes a simple MCP call or kicks off a complex governance workflow is just normal agent execution — not a property of the reflex mechanism.

**Trade-offs:** This framing means the integration point is at the LLM call boundary — the ChatModel layer is the natural fit, since that's where the LLM call happens. This constrains the design to work within ChatModel's interface (request/response), which may need adaptation for more complex agent reasoning patterns.

**Sources:**
- platform ChatModel / RoutingChatModel infrastructure
- platform-api ConfidenceBand: AUTO_EXECUTE / CONFIRM / ESCALATE
- Qhorus GovernanceActDetector (agent pipeline that stays unchanged)
- Agency ChannelAgentDispatcher (agent pipeline that stays unchanged)

**Exploration:** deep-analysis
**Depends on:** D1 (Agent Reflex), D2 (Unified speech act model)
**Status:** captured

## D4: Context awareness — trace injection is runtime configuration

**Choice:** When a reflex handles a request mechanically, whether the result is injected into conversation history is a runtime configuration, not a design-time decision. Configurable at two levels: session-level default (traces on or off) and per-request override.

**Alternatives:**
- Always inject (safe but wastes tokens for fire-and-forget operations)
- Never inject (cheapest but breaks conversational continuity)
- Intent metadata declares conversational/stateless — too rigid; the same intent may need traces in one session and not another

**Rationale:** Different use cases have different needs. A conversational Avatar session wants traces for follow-up context. An automated batch pipeline wants fire-and-forget. The same reflex ("check balance") might need a trace in conversation but not in an automated health-check pipeline. This is a session/request concern, not an intent concern.

**Trade-offs:** Adds configuration surface. Misconfigured sessions (traces off when needed) could break conversational continuity. Default should be traces on for safety — opt out explicitly.

**Sources:**
- Claude Code `!` prefix model — execution happens, LLM sees the output
- AgentSessionConfig in platform agent-api (existing session configuration surface)

**Exploration:** quick
**Depends on:** D3 (Single mechanism)
**Status:** captured

## D5: Capability name

**Choice:** Reflex — learned automatic response within bounded stimuli; defers complex situations to higher-order reasoning.

**Alternatives:**
- DirectPath — too mechanical, misses the learning aspect
- Impulse — implies lack of control; reflexes are precise, impulses are not

**Rationale:** A reflex is a learned response that bypasses deliberation for known stimuli. The agent develops reflexes through confirmed interactions — it starts with none (all LLM) and progressively handles more input reflexively. Novel or complex input still requires deliberation (LLM). The metaphor maps precisely to the capability.

**Exploration:** quick
**Depends on:** D1 (Agent Reflex)
**Status:** captured

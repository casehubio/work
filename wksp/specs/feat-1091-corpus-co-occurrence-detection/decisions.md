# Decisions — #1091 Corpus-wide Co-occurrence Detection

## D1: Observation scope

**Choice:** All resolve() outcomes (Resolved, Unresolved, OutOfScope, Ambiguous)
**Alternatives:**
- Resolved-only — noise-free but misses patterns like "users who fail on X often try Y"
- Resolved + Ambiguous — marginal value increase for added complexity
**Rationale:** All outcomes give the richest signal. Unresolved/OutOfScope events reveal user intent patterns that successful resolution alone cannot surface. The analyser can filter by outcome type at query time.
**Trade-offs:** Larger event volume. Mitigated by the event store supporting outcome-type filters.
**Sources:** IntentMetrics.java (existing counter categories), IntentResolution.java (sealed hierarchy)
**Exploration:** quick
**Status:** captured

## D2: Event recording mechanism

**Choice:** New ResolutionEventStore SPI with timestamped events, labels, and filters
**Alternatives:**
- CDI event + observer — adds CDI overhead per resolve() call without clear benefit for a single consumer
- Extend IntentMetrics inline — overloads its responsibility (counters vs event log)
**Rationale:** Clean SPI separation. The event store is independently useful beyond composition (debugging, audit, metrics enrichment). Supports filtering by namespace, tenant, time range, outcome type.
**Trade-offs:** New SPI + @DefaultBean required in platform-api and platform-core.
**Sources:** IntentMetrics.java (current counter-only approach), platform-api zero-dep constraint
**Exploration:** quick
**Status:** captured

## D3: Statistical method

**Choice:** PMI (Pointwise Mutual Information)
**Alternatives:**
- Log-likelihood ratio — better for sparse data but more complex to implement
- Both behind a strategy interface — adds code for uncertain benefit
**Rationale:** PMI is the standard method for collocation detection in NLP. Simple formula: log2(P(x,y) / P(x)P(y)). Well-understood behaviour, easy to reason about thresholds.
**Trade-offs:** PMI overweights rare events (two intents each seen once, co-occurring once → infinite PMI). Mitigated by minimum frequency threshold.
**Sources:** Phase 3 design spec §11 (references PMI and log-likelihood ratio as future work)
**Exploration:** quick
**Status:** captured

## D4: Co-occurrence window definition

**Choice:** Principal session (inactivity timeout, reconstructed offline from event log)
**Alternatives:**
- Time window (N seconds) — simpler but arbitrary boundary splits slow sessions and merges fast unrelated tasks
- Fixed-size sliding window (last N calls) — no time dependency but N means different things for different users
**Rationale:** Principal sessions give higher quality signal. Session reconstruction happens offline at analysis time — no per-principal state in the hot path. The event store records (principal, namespace, timestamp); the analyser groups and splits on inactivity gaps. Configurable timeout (e.g. 300s default).
**Trade-offs:** More complex analysis step than a simple time window. Worth it because session boundaries are semantically meaningful.
**Sources:** IntentSessionReporter.java (session-scoped reporting as prior art), CompositionObserver.java
**Exploration:** quick
**Status:** captured

## D5: Integration with existing graph store

**Choice:** Same CompositionGraphStore — corpus candidates merge with session-scoped, provenance tracked via observationSource field
**Alternatives:**
- Separate graph, merge on eval — cleaner separation but adds a reconciliation step
- Corpus as scoring signal only — only reinforces what sessions already found, misses the point
**Rationale:** The deterministic ID hashing in CompositionGraphStore means a corpus-discovered candidate that matches a session-reported one merges automatically via recordObservation(). Adding an observationSource field tracks whether a candidate was discovered by session reporting, corpus analysis, or both.
**Trade-offs:** Shared store means corpus analysis must respect the same ID computation and tenant isolation.
**Sources:** InMemoryCompositionGraphStore.computeId(), CompoundCandidate.java
**Exploration:** quick
**Status:** captured

## D6: Analysis scheduling

**Choice:** Periodic scheduled (configurable interval, e.g. daily)
**Alternatives:**
- Threshold-triggered — responsive but needs counter + trigger mechanism
- On-demand only — simplest but patterns aren't discovered until someone asks
**Rationale:** Fits the existing DecayScheduler pattern. Predictable, low overhead. Analyses all events since last run.
**Trade-offs:** Delay between observation and discovery (up to one interval). Acceptable for composition promotion which is not latency-sensitive.
**Sources:** DecayScheduler.java (existing periodic pattern)
**Exploration:** quick
**Status:** captured

## D7: CompositionMode for corpus candidates

**Choice:** Default UNORDERED for all corpus-inferred candidates
**Alternatives:**
- Infer from ordering consistency — needs enough data points, adds secondary analysis step
- Track both, let evaluator decide — record order metadata, pass to LLM for judgment
**Rationale:** Corpus analysis knows intents co-occur but can't prove order matters. UNORDERED is the safe default. LLM evaluation can upgrade to SEQUENTIAL later if the compound has natural ordering.
**Trade-offs:** May miss genuinely sequential patterns that session reporting would catch with explicit mode. Acceptable because session reporting and corpus analysis are complementary — session reporting handles the cases where callers know the semantics.
**Sources:** CompositionMode.java (SEQUENTIAL, UNORDERED), Phase 3 design spec §11
**Exploration:** quick
**Status:** captured

## D8: Architecture — decorator + batch analyser

**Choice:** Approach A — ResolutionEventRecorder decorator around IntentNormaliser + separate CorpusCoOccurrenceAnalyser batch job
**Alternatives:**
- CDI event bus + reactive analyser — higher per-call overhead, indirection without benefit for single consumer
- Extend CompositionObserver with dual-source model — overloads responsibility, violates single-purpose
**Rationale:** Clean separation of concerns. Decorator follows existing AutoPromotingIntentNormaliser and DecomposingIntentNormaliser chain patterns. Event recording is thin (microsecond overhead). Analysis is offline batch. Graph store merge happens naturally through recordObservation() API.
**Trade-offs:** More types than extending CompositionObserver. Worth it for clean responsibilities.
**Sources:** AutoPromotingIntentNormaliser.java, DecomposingIntentNormaliser.java (decorator chain pattern), CompositionObserver.java
**Exploration:** quick
**Status:** captured

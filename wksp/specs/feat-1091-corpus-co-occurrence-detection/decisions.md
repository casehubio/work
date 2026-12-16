# Decisions — #1091 Corpus-wide Co-occurrence Detection

## D1: Observation scope

**Choice:** All resolve() outcomes recorded in event store; analyser processes Resolved-only for PMI
**Alternatives:**
- Resolved-only recording — noise-free but loses observability for debugging/audit
- Resolved + Ambiguous — marginal value increase for added complexity
**Rationale:** All outcomes give the richest signal for observability and audit. The event store captures everything including OutOfScope and Ambiguous. However, the PMI analyser filters to Resolved outcomes only when computing co-occurrence — OutOfScope events have no AtomicIntent to reference (can't form composition candidates), and Ambiguous events would incorrectly credit all candidate intents. The store-vs-analyser distinction separates recording from analysis.
**Trade-offs:** Larger event volume in the store. Mitigated by outcome-type filters on queries.
**Sources:** IntentMetrics.java (existing counter categories), IntentResolution.java (sealed hierarchy — OutOfScope has no intent identity)
**Exploration:** quick
**Status:** revised (R1-01: clarified store vs analyser scope)

## D2: Event recording mechanism

**Choice:** ResolutionEventStore interface in `intent-normaliser` module (not platform-api), with InMemoryResolutionEventStore @DefaultBean
**Alternatives:**
- CDI event + observer — adds CDI overhead per resolve() call without clear benefit for a single consumer
- Extend IntentMetrics inline — overloads its responsibility (counters vs event log)
- SPI in platform-api — violates multi-consumer criterion; only the corpus analyser consumes this. Promote to platform-api if a second consumer appears
**Rationale:** Single consumer (CorpusCoOccurrenceAnalyser) means the interface belongs in the same module. Keeps platform-api clean. Supports filtering by namespace, tenant, time range, outcome type.
**Trade-offs:** If a second consumer appears (e.g. audit module), the interface must be promoted. Acceptable because promotion is mechanical.
**Sources:** IntentSessionReporter.java (correctly in platform-api because 3+ consumers in 2 repos), platform-api zero-dep constraint
**Exploration:** quick
**Status:** revised (R1-02: moved from platform-api to intent-normaliser)

## D3: Statistical method

**Choice:** NPMI (Normalized Pointwise Mutual Information) with minimum co-occurrence frequency threshold of 3
**Alternatives:**
- Raw PMI — overweights rare events (infinite PMI for single co-occurrence). NPMI eliminates this mathematically by normalising to [-1, 1]
- Log-likelihood ratio — comparable implementation effort to NPMI, better for significance testing but less intuitive score range
- Both behind a strategy interface — adds code for uncertain benefit
**Rationale:** NPMI = PMI(x,y) / −log₂P(x,y), bounded [-1, 1]. Eliminates the rare-pair overweighting problem without relying on empirical frequency thresholds. The minimum co-occurrence frequency of 3 (configurable via `casehub.intent.composition.corpus.min-cooccurrence`, default 3) filters noise from genuinely singleton events before NPMI computation begins. NPMI is one additional division over raw PMI — no meaningful complexity increase.
**Trade-offs:** NPMI can still be noisy for very small corpora (< 100 sessions). Minimum frequency threshold of 3 may suppress genuine patterns in low-traffic namespaces. Both are configurable.
**Sources:** Phase 3 design spec §11, Bouma 2009 "Normalized (Pointwise) Mutual Information in Collocation Extraction"
**Exploration:** quick
**Status:** revised (R1-03: PMI → NPMI, specified minimum frequency threshold)

## D4: Co-occurrence window definition

**Choice:** Principal session as the sampling unit for population-level NPMI computation
**Alternatives:**
- Time window (N seconds) — simpler but arbitrary boundary splits slow sessions and merges fast unrelated tasks
- Fixed-size sliding window (last N calls) — no time dependency but N means different things for different users
- Namespace-level time window (all events in namespace over T days) — too coarse; everything co-occurs with everything
**Rationale:** Sessions are the **sampling unit** ("documents" in NLP terms), not the analysis scope. The NPMI computation is across the full **population** of sessions in a namespace/tenant: P(A) = fraction of all reconstructed sessions containing intent A, P(A,B) = fraction containing both A and B. This IS population-level analysis — it surfaces patterns that no single session reports frequently, as long as they appear across many sessions from many principals. The session boundary defines what "co-occurring" means: A and B appeared in the same user interaction, not just in the same calendar week. Without a sub-corpus unit of analysis, NPMI degenerates to namespace-level frequency ratios.

Session reconstruction happens offline at analysis time — no per-principal state in the hot path. The event store records (principal, namespace, timestamp); the analyser groups by principal, splits on inactivity gaps (configurable timeout, default 300s).
**Trade-offs:** Sessions miss population-level correlations where A and B are used by the same user types but never in the same interaction. This is acceptable because such correlations are recommendation signals, not composition signals — composition requires co-interaction.
**Sources:** IntentSessionReporter.java (session-scoped reporting as prior art), standard NLP practice of using documents as PMI sampling units
**Exploration:** quick
**Status:** revised (R1-04: clarified session-as-unit vs session-as-scope)

## D5: Integration with existing graph store

**Choice:** Same CompositionGraphStore with mode-aware candidate lookup before recording
**Alternatives:**
- Separate graph, merge on eval — cleaner separation but adds a reconciliation step
- Corpus as scoring signal only — only reinforces what sessions already found
**Rationale:** Before creating a new UNORDERED candidate, the analyser checks whether a session-reported candidate already exists for the same intent set (in any mode) via `findByComponent()`. If a SEQUENTIAL candidate exists for the same intent pair, the analyser reinforces that candidate by calling `recordObservation()` with the existing candidate's mode — no duplicate UNORDERED candidate is created. Only when no existing candidate matches does the analyser create a new UNORDERED candidate. This avoids the mode-mismatch ID collision identified in review (computeId includes mode in the hash).

Provenance tracking: add a `Set<ObservationSource>` field to `CompoundCandidate` (enum: SESSION_REPORTED, CORPUS_ANALYSED). Updated on `recordObservation()` to include the source. This is a record field addition — all construction sites must be updated.
**Trade-offs:** The mode-aware lookup adds a query per candidate during analysis. Acceptable because analysis is an offline batch job.
**Sources:** InMemoryCompositionGraphStore.computeId() (mode in hash), CompoundCandidate.java
**Exploration:** quick
**Depends on:** D7
**Status:** revised (R1-05: added mode-aware lookup to prevent duplicate candidates)

## D6: Analysis scheduling

**Choice:** Periodic scheduled (configurable interval, e.g. daily) with watermark checkpoint
**Alternatives:**
- Threshold-triggered — responsive but needs counter + trigger mechanism
- On-demand only — simplest but patterns aren't discovered until someone asks
**Rationale:** Fits the existing DecayScheduler pattern. Predictable, low overhead. The analyser maintains a watermark (last-processed event timestamp) persisted in the event store itself. On restart, the watermark is recovered and analysis resumes from that point — no event replay from the beginning. The analyser runs BEFORE DecayScheduler to ensure newly discovered candidates aren't immediately archived by decay.
**Trade-offs:** Delay between observation and discovery (up to one interval). Acceptable for composition promotion which is not latency-sensitive.
**Sources:** DecayScheduler.java (existing periodic pattern)
**Exploration:** quick
**Status:** revised (R1-06: added watermark checkpoint, specified scheduling order vs DecayScheduler)

## D7: CompositionMode for corpus candidates

**Choice:** Default UNORDERED for genuinely new corpus candidates; reinforce existing mode for known pairs
**Alternatives:**
- Infer from ordering consistency — needs enough data points, adds secondary analysis step
- Track both, let evaluator decide — record order metadata, pass to LLM for judgment
**Rationale:** Corpus analysis knows intents co-occur but can't prove order matters. UNORDERED is the safe default for candidates discovered ONLY by corpus analysis. When the analyser finds a pair that already has a session-reported candidate (any mode), it reinforces that candidate's existing mode via D5's mode-aware lookup — preserving the session reporter's ordering knowledge.
**Trade-offs:** May miss genuinely sequential patterns that session reporting would catch with explicit mode. Acceptable because session reporting and corpus analysis are complementary.
**Sources:** CompositionMode.java (SEQUENTIAL, UNORDERED), Phase 3 design spec §11
**Depends on:** D5
**Exploration:** quick
**Status:** revised (R1-07: linked to D5's mode-aware lookup)

## D8: Architecture — decorator + batch analyser

**Choice:** Approach A — ResolutionEventRecorder decorator around IntentNormaliser + separate CorpusCoOccurrenceAnalyser batch job. Decorator priority: APPLICATION + 300 (after DecomposingIntentNormaliser at APPLICATION + 200)
**Alternatives:**
- CDI event bus + reactive analyser — higher per-call overhead, indirection without benefit for single consumer
- Extend CompositionObserver with dual-source model — overloads responsibility, violates single-purpose
**Rationale:** Clean separation of concerns. Decorator follows existing chain pattern. Priority APPLICATION + 300 means the recorder sees the FINAL pipeline output — including Composed results from DecomposingIntentNormaliser. This is correct because corpus analysis should see what the user actually received, not the pre-decomposition intermediate. For Composed results, the recorder stores the individual clause resolutions as separate events (same session context) so PMI computation operates on atomic intent pairs.
**Trade-offs:** More types than extending CompositionObserver. Worth it for clean responsibilities.
**Sources:** AutoPromotingIntentNormaliser.java (APPLICATION + 100), DecomposingIntentNormaliser.java (APPLICATION + 200)
**Exploration:** quick
**Status:** revised (R1-08: specified priority, Composed result handling)

## D9: Event store persistence strategy

**Choice:** In-memory buffer with periodic batch flush to backing store
**Alternatives:**
- Pure in-memory — loses all events on restart; analyser only sees events since last JVM start
- Synchronous JPA per-call — adds write latency to every resolve() call on the hot path
- Message queue (Kafka/AMQP) — full decoupling but introduces infrastructure dependency for a single-consumer feature
**Rationale:** The decorator buffers events in a bounded in-memory queue (configurable capacity, default 1000). A background timer flushes the buffer to the backing store periodically (configurable interval, default 5s). This keeps the resolve() hot path fast (queue.add()) while providing durability. The InMemoryResolutionEventStore @DefaultBean implementation stores events in a ConcurrentHashMap; JPA-backed implementations can be provided by persistence modules.
**Trade-offs:** Up to 5s of events can be lost on hard crash. Acceptable because composition promotion is best-effort — losing a few events doesn't corrupt the analysis, just slightly reduces its accuracy.
**Sources:** R1-09-I2 (implicit decision surfaced by review)
**Exploration:** quick
**Status:** captured

## D10: NPMI score integration with CandidateScores

**Choice:** New `corpusNpmi` dimension in CandidateScores with configurable weight (default 0.15)
**Alternatives:**
- Replace decayedFrequency for corpus candidates — loses the session-frequency signal
- PMI as a gate (threshold filter before recording) — too aggressive; borderline pairs should still be tracked
- Seed decayedFrequency from NPMI — conflates two different signals (session frequency vs corpus co-occurrence)
**Rationale:** NPMI is a distinct signal from session frequency — it measures population-level co-occurrence strength, not individual observation count. Adding it as a 6th dimension keeps both signals. Existing weights rebalance: decayedFrequency 0.25, complexity 0.10, parameterCompatibility 0.10, coherence 0.20, distinctiveness 0.15, corpusNpmi 0.15. For candidates with no corpus data (session-only), corpusNpmi is null and excluded from the weighted average (same as null coherence/distinctiveness handling).
**Trade-offs:** Adds a nullable field to CandidateScores (record change). All construction sites must be updated.
**Sources:** CandidateScores.java (existing 5-dimension model), MechanicalScorer.java (weight handling for null dimensions)
**Depends on:** D3
**Exploration:** quick
**Status:** captured

## D11: Multi-tenancy scope for NPMI computation

**Choice:** Per-tenant per-namespace, matching existing system design
**Alternatives:**
- Cross-tenant within namespace — pools data for better statistics but violates tenant isolation
- Configurable — adds complexity for a privacy-sensitive parameter
**Rationale:** The platform's unconditional tenancy filtering principle applies. All existing composition types (CompoundCandidate, CompositionGraphStore queries) are tenant-scoped. Corpus analysis follows the same boundary. Small tenants with insufficient data simply won't generate statistically significant NPMI scores — the minimum co-occurrence threshold (D3) naturally gates this.
**Trade-offs:** Small tenants get no corpus analysis benefit. Acceptable because the same constraint applies to all composition features.
**Sources:** InMemoryCompositionGraphStore (tenancyId in all queries), computeId (tenancyId in hash)
**Exploration:** quick
**Status:** captured

## D12: Cross-namespace co-occurrence

**Choice:** Analyser operates within namespace boundaries only
**Alternatives:**
- Cross-namespace analysis — could reveal user experience patterns but can't produce valid composition candidates
**Rationale:** Phase 3 composition validation (§5.4 step 3) requires all components in the same namespace. Cross-namespace intent pairs cannot be promoted. The event store records namespace per event; the analyser partitions by namespace before computing NPMI.
**Trade-offs:** Misses cross-namespace user experience patterns. These are a different feature (recommendation/routing), not composition.
**Sources:** Phase 3 design spec §5.4 (namespace validation), CompositionValidator.java
**Exploration:** quick
**Status:** captured

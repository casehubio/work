## D1: Per-case serialiser architecture

**Choice:** Widen CaseEvaluationSerializer to accept all per-case mutations (completions, status changes, milestones, gates, timeouts, signals) — not just binding evaluations. The serialiser owns state transition validation, attempt ID currency checks, and failure-to-fault policy.
**Alternatives:**
- New CaseMutationSerializer above CaseEvaluationSerializer — adds a layer with no benefit since both need serial-per-case semantics
- Actor model per case — disproportionate refactoring for the problem; virtual threads already give us cheap concurrency
**Rationale:** The existing serialiser has the right concurrency model (ConcurrentHashMap of per-case CaseGates, ReentrantLock lifecycle, drain loop). It just covers too narrow a scope. Widening it is minimum-change.
**Trade-offs:** The serialiser class grows in responsibility. Mitigated by the core/observer failure split — the serialiser handles the structural concern (ordering, state guard, attempt validation), not the domain logic of each mutation.
**Sources:** CaseEvaluationSerializer.java:28-167, PLAN.md §cause B, #1386 issue body
**Exploration:** quick
**Status:** captured

## D2: Serialiser submission API

**Choice:** Sealed `CaseMutation` interface with typed records (Evaluation, Completion, StatusChange, Timeout, SignalApply, GateResolution). Single `MutationResult submit(CaseMutation)` entry point returning a sealed `MutationResult` with per-type variants (EvaluationResult with signal IDs, CompletionResult with acceptance/staleness, StatusChangeResult with new state or rejection, TimeoutResult with applied/terminal). The serialiser does exhaustive `switch` on mutation type to apply the correct validation (attempt ID currency, terminal-state rejection) before running the handler.
**Alternatives:**
- Overloaded submit methods (submitCompletion, submitTimeout, etc.) — method proliferation, no compile-time exhaustiveness
- Generic submit with metadata Map — loses type safety, missing attempt ID is a runtime error
- Void return with async notification — loses synchronous feedback critical for completion handler signal settlement tracking
- CaseMutation carries result holder (command pattern) — couples data records to mutable state
**Rationale:** Sealed interfaces give exhaustive dispatch at compile time. Adding a new mutation type forces you to handle it in the serialiser's switch. The sealed MutationResult mirrors the input hierarchy, preserving synchronous feedback for callers that need to observe outcomes (e.g., completion handler's signal settlement tracking).
**Trade-offs:** Existing callers must change from `submit(caseId, Runnable, signalId)` to `submit(new CaseMutation.Evaluation(...))`. Migration is mechanical.
**Sources:** D1 (architecture choice), CaseEvaluationSerializer.java:44 (current API)
**Depends on:** D1 (serialiser architecture)
**Exploration:** quick
**Status:** revised — added sealed MutationResult return type (R1-05)

## D3: CaseInstanceLoader design

**Choice:** Concrete `CaseInstanceLoader` in runtime-core with `load(UUID, String)` (cache-first, DB fallback, full rehydration), `require(UUID, String)` (load + throw if absent), `evict(UUID)`. One shared `CaseInstanceMapper` for entity↔model translation across all JPA repositories. All handlers use `loader.require()` instead of `cache.get()` or `repository.findById()`.
**Alternatives:**
- Lazy field-level rehydration with bitfield tracking — complexity risk, missing declarations are silent bugs
- Immutable CaseInstance snapshots — requires rewriting every handler to work with immutable objects
**Rationale:** Full rehydration on every load is simple, correct, and fast (one row + one JSON blob). Snapshot-per-mutation means the snapshot is always current after restart — no replay needed.
**Trade-offs:** Loads all fields even when a caller only needs the status. Acceptable because the full object is needed for most mutations anyway, and the cache amortises the cost.
**Source of truth:** CaseInstanceCacheImpl is the authoritative in-memory reference for a running case. The loader returns cached instances when present, loads from DB and populates the cache when not. The serialiser's CaseGate holds scheduling state (pending evaluators, signal IDs, attempt map) but NOT the CaseInstance — the CaseInstance comes from the cache via the loader. No dual-reference inconsistency is possible because CaseGate never holds a CaseInstance reference.
**Sources:** PLAN.md §3.1, §cause C, CaseInstanceEntity, 4+ partial loading paths identified in audit
**Depends on:** D1 (serialiser architecture — loader feeds the serialiser's cached instance)
**Exploration:** quick
**Status:** revised — added explicit source-of-truth specification (R1-09)

## D4: Attempt identity and stale-completion handling

**Choice:** Generate UUID `attemptId` at dispatch time in `WorkerScheduleEventHandler`, store it in the `EventLog` entry for `WORKER_EXECUTION_STARTED` and in the scheduler job data. `WorkflowExecutionCompleted` carries the `attemptId`. The serialiser's `CaseGate` tracks current attempts per binding (`Map<String, UUID> currentAttempts`). On completion, the serialiser checks attempt currency; stale attempts are logged to EventLog as `WORKER_COMPLETION_STALE` with the stale attemptId, current attemptId, and output for observability, then discarded. The stale output is preserved in `_diagnostics` context for debugging. JPA recovery reconstructs current attempts from the EventLog.
**Alternatives:**
- Attempt counter on CaseInstance — doesn't handle per-binding concurrent workers, requires persisting the counter
- Scheduler-generated IDs — opaque to engine, serialiser can't validate without cross-layer query
**Rationale:** EventLog already records dispatches. The attempt ID is a natural addition. The serialiser already holds per-case state in CaseGate. No new persistence mechanism needed for single-node.
**Trade-offs:** Adds a UUID field to EventLog, job data, and WorkflowExecutionCompleted. Minimal — these are small additions to existing structures.
**Sources:** PLAN.md §2.3, WorkerScheduleEventHandler, WorkflowExecutionCompleted record, EXEC-R5-08
**Depends on:** D1 (serialiser gates all mutations), D2 (CaseMutation.Completion carries attemptId)
**Exploration:** quick
**Status:** revised — stale completions logged to EventLog instead of silently dropped (R1-11)

## D5: Startup recovery sequence

**Choice:** New `CaseRecoveryParticipant` implementing `StartupRecoveryParticipant` SPI at `@Priority(50)`, after existing recovery participants (WorkerRecoveryCoordinator at 22, PendingWorkRegistryStartup at 30) and before CaseHubClassRegistrar at 150. Integrates with `DefaultEngineLifecycleSimulator.simulateRestart()` for test coverage. The recovery scan queries all non-terminal CaseInstanceEntity rows, fully rehydrates via CaseInstanceLoader, reconstructs current attempts from EventLog, and kicks an evaluation for each case through the serialiser. Bounded queries with configurable batch size and per-batch timeout. On batch timeout: log warning, continue startup, schedule async retry for unrecovered cases.
**Alternatives:**
- Raw CDI `@Observes StartupEvent` with `@Priority` — bypasses the existing StartupRecoveryParticipant SPI, not testable via DefaultEngineLifecycleSimulator
- Explicit EngineStartupOrchestrator class — duplicates what StartupRecoveryParticipant SPI already provides
- Reactive Uni pipeline — unnecessary complexity for synchronous sequential startup
**Rationale:** The StartupRecoveryParticipant SPI already exists with DefaultEngineLifecycleSimulator for test simulation. WorkerRecoveryCoordinator (priority 22) and PendingWorkRegistryStartup (priority 30) already implement it. The case recovery scan is a natural addition at priority 50. Existing definition registration already happens at @Priority(10) on DefaultCaseDefinitionRegistry — no need to duplicate it.
**Batch timeout policy:** Log warning with batch details, continue startup, schedule async retry via SchedulerService. Cases not recovered in the initial scan are degraded (no active observations, signals, or convergence tracking) but will be fully restored on retry. Faulting healthy cases on timeout is too destructive; failing startup is too aggressive.
**Trade-offs:** Priority 50 is a gap between existing participants (30) and class registration (150). The async retry path adds a secondary code path but ensures no cases are permanently lost due to slow recovery.
**Sources:** PLAN.md §3.4, LIFE-F13, EXEC-R5-02/R5-03, CORE-F6, StartupRecoveryParticipant.java, DefaultEngineLifecycleSimulator.java, WorkerRecoveryCoordinator.java, PendingWorkRegistryStartup.java
**Depends on:** D3 (CaseInstanceLoader for rehydration), D4 (attempt reconstruction from EventLog)
**Exploration:** quick
**Status:** revised — integrated with StartupRecoveryParticipant SPI, existing priority landscape, and batch timeout semantics (R1-15, R1-16, R1-17)

## D6: Worker cancellation SPI

**Choice:** Add `cancel(UUID caseId, String bindingName, UUID attemptId)` to `WorkerExecutionManager` SPI in `common-core`. The method is best-effort: returns `boolean` (true if cancellation was initiated, false if worker not found or already completed). Implementations: `QuartzWorkerExecutionManager` interrupts the Quartz job via `scheduler.interrupt(jobKey)`; `DbSchedulerWorkerExecutionManager` removes the scheduled execution; `CompositeWorkerExecutionManager` delegates to the backing manager. For external execution managers dispatching to remote workers, the default implementation returns `false` — remote cancellation is out of scope for single-node.
**Alternatives:**
- Cancel via attempt invalidation only (no active cancellation) — wastes resources, worker continues executing after the case has moved on
- Cancel with CompletableFuture-based acknowledgement — over-engineers the signal for a best-effort operation
- Cancel on WorkerExecutionManager without attemptId — can't distinguish which execution to cancel when multiple bindings dispatch concurrently
**Rationale:** Issue #1386 explicitly requires "add cancel to WorkerExecutionManager and call it on terminal transitions." The serialiser calls `cancel()` on terminal state transitions (via D1) and on new dispatch that supersedes a stale attempt. The attemptId parameter prevents cancelling the wrong execution. Best-effort semantics (no guarantee of cancellation) match the inherent unreliability of stopping running work — the stale-completion handling (D4) remains the safety net.
**Trade-offs:** SPI change in `common-core` requires all implementations to add the method. Default `false` return means external managers silently skip cancellation until their implementations catch up.
**Sources:** #1386 issue body, WorkerExecutionManager.java, QuartzWorkerExecutionManager.java, CompositeWorkerExecutionManager.java
**Depends on:** D1 (serialiser triggers cancellation), D4 (attempt identity for targeted cancellation)
**Exploration:** quick (surfaced by reviewer R1-13)
**Status:** captured

## D7: Single-node scope boundary

**Choice:** All designs (D1-D6) assume single-node, single-JVM execution. This is an explicit scope boundary, not an accidental omission. In-memory structures (ConcurrentHashMap in serialiser, CaseInstanceCacheImpl, CaseGate attempt maps) are authoritative for a running node. The EventLog is the persistent record — attempt IDs in `WORKER_EXECUTION_STARTED` entries, case state in JPA entities — and serves as the multi-node migration path.
**Alternatives:**
- Design for multi-node from day one — adds distributed coordination complexity (distributed locks, cache coherence, attempt registry in DB) that is unnecessary for the current deployment model and blocks progress on the hanging-case bug
- Persistent-first attempt tracking (DB-backed attempt map) — correct for multi-node but adds DB round-trips to the hot path for a single-node system
**Rationale:** Issue #1379 says "single-node, no-restart correctness." Multi-node is a future concern. The key design decisions that affect multi-node migration cost: D4's attempt IDs in EventLog (already persistent — multi-node needs only a query, not a new mechanism); D1's serialiser (would become a distributed lock — the abstraction boundary is clean); D3's cache (would need a distributed cache or DB-first reads). These migration paths are viable without redesigning the current decisions.
**Trade-offs:** None for current scope. Documented so future multi-node work has a clear inventory of single-node assumptions.
**Sources:** #1379 issue body, D1-D6 design choices
**Depends on:** None
**Exploration:** quick (surfaced by reviewer R1-19)
**Status:** captured

## D8: Error propagation model

**Choice:** The serialiser's mutation dispatch replaces the current catch-and-log in `runEvaluator()` with an error taxonomy. When a mutation handler throws: (1) `CaseTerminatedException` → log at INFO, discard (case already terminal, concurrent transition race); (2) Transient infrastructure failures (DB connectivity, timeout on EventLog write) → log at WARN, enqueue retry with exponential backoff via SchedulerService; (3) All other exceptions (NPE, IllegalStateException, handler bugs) → fault the case by dispatching `CaseStatusChanged(FAULTED)` through the serialiser, release any held trackers (signal settlement, quiescence), and log at ERROR with full mutation context. The error taxonomy is enforced in the serialiser's drain loop, not in individual handlers — handlers throw freely and the serialiser classifies.
**Alternatives:**
- Handler-level try-catch with per-handler error policies — duplicates error handling across handlers, risks inconsistency
- Always fault on any exception — too aggressive, transient DB failures should not permanently fault a healthy case
- Always retry on any exception — unsafe, handler bugs (NPE) will retry forever
- Catch-and-log (current) — the bug being fixed, cases hang indefinitely after handler failure
**Rationale:** The error taxonomy maps exception types to recovery actions. The serialiser is the central enforcement point (D1) — it sees all mutations and applies the classification uniformly. `CaseTerminatedException` is already used in `CaseStatusChangedHandler.handle()` for terminal-state race detection. Transient vs. permanent failure classification aligns with the existing `FailureClassifier` SPI (transient/knowledge/permanent) used in the completion pipeline.
**Trade-offs:** Transient failure identification requires heuristics (e.g., catching specific DB exception types). False positives (classifying a permanent failure as transient) waste retry cycles. False negatives (classifying a transient failure as permanent) fault healthy cases. The initial implementation should be conservative: only well-known transient exceptions (JPA timeout, connection refused) get retries; everything else faults.
**Sources:** CaseEvaluationSerializer.java:148-152 (current catch-and-log), #1386 issue body ("replace catch-and-log with: release trackers, then fault the case"), CaseTerminatedException.java, FailureClassifier.java
**Depends on:** D1 (serialiser as central enforcement), D2 (typed mutations enable type-specific error context in fault events)
**Exploration:** quick (surfaced by reviewer R1-20)
**Status:** captured

## D9: CaseInstance mutability model

**Choice:** CaseInstance remains mutable. The invariant "only the serialiser mutates CaseInstance" is enforced structurally, not via language-level immutability or locks on CaseInstance fields. Under D1, all mutation paths route through the serialiser. Handlers execute within the serialiser's serial-per-case drain loop, which guarantees no concurrent access to the same case's CaseInstance. The existing `trySetTerminalState()` ReentrantLock on CaseInstance.state is retained as a defence-in-depth check for the terminal transition race, but the primary guarantee is the serialiser's serial execution.
**Alternatives:**
- Immutable CaseInstance (mutations return new instance, serialiser tracks "current" version) — requires rewriting every handler to work with immutable objects, D3 explicitly rejected this for cost/complexity
- CaseInstance field-level locks — adds deadlock risk between CaseInstance's lock and the serialiser's lifecycleLock, no benefit when the serialiser already guarantees serial access
- Convention only (document the invariant, no enforcement) — insufficient; the structural guarantee of the serialiser IS the enforcement mechanism, it just needs to be explicitly stated
**Rationale:** The serialiser's serial execution context IS the enforcement mechanism. All handlers run inside the drain loop. No handler stores CaseInstance for async mutation — handlers execute synchronously and return. `WorkflowExecutionCompletedHandler` currently mutates CaseInstance directly (outside the serialiser), but under D1 this handler runs inside the serialiser, closing the gap. The structural guarantee (serialiser gates all access) is stronger than a convention but lighter than immutability.
**Trade-offs:** A handler that leaks a CaseInstance reference outside the serial context could cause concurrent mutation. This is a coding discipline requirement, not a language-enforced guarantee. Mitigated by: all handlers are internal to the engine (not an external SPI), and the existing handler pattern is synchronous execute-and-return.
**Sources:** CaseInstance.java (mutable with trySetTerminalState ReentrantLock), CaseEvaluationSerializer.java (serial drain loop), WorkflowExecutionCompletedHandler.java (currently mutates CaseInstance directly — will route through serialiser under D1)
**Depends on:** D1 (serialiser as sole mutation gateway)
**Exploration:** quick (surfaced by reviewer R1-21)
**Status:** captured

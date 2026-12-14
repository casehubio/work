# Decisions — #1394 Startup Recovery

## D1: Definition ordering strategy

**Choice:** Engine-local `EarlyDefinitionBootstrap` at `@Priority(15)` that triggers YAML definition registration before schedulers and recovery
**Alternatives:**
- Platform-side `@Priority` on `ClasspathBootstrap` — requires a platform release, couples engine recovery concerns to the platform module
- `CaseDefinitionRegistry.awaitReady()` barrier — adds blocking synchronization complexity; recovery already runs on the startup thread
**Rationale:** Engine-local observer is self-contained, no platform changes, runs before schedulers (20) and recovery (22)
**Trade-offs:** Duplicates the bootstrap trigger path — if platform changes its bootstrap mechanism, engine must update
**Sources:** `ClasspathBootstrap.java` (platform), `WorkerRecoveryCoordinator.java:55`, `CaseYamlRegistrar.java`
**Exploration:** quick
**Status:** captured

## D2: STARTED-without-outcome recovery policy

**Choice:** Use existing `SideEffectClassification` on `Binding` — IDEMPOTENT reschedules, NON_IDEMPOTENT faults, UNKNOWN uses configurable default
**Alternatives:**
- Re-run all STARTED — unsafe for non-idempotent workers (payments, emails)
- Fault all STARTED — loses work for idempotent workers that could safely re-run
**Rationale:** The classification already exists on every Binding and is already used by `DefaultErrorClassifier`. Recovery should respect the same taxonomy.
**Trade-offs:** Requires definition lookup during recovery (D1 must complete first); UNKNOWN default is a policy decision operators must configure
**Sources:** `SideEffectClassification.java`, `DefaultErrorClassifier.java`, `Binding.getSideEffectClassification()`
**Exploration:** quick
**Depends on:** D1 (definitions must be loaded before classification lookup)
**Status:** captured

## D3: Bounded query strategy

**Choice:** Per-case event queries scoped to non-terminal cases only
**Alternatives:**
- Global query with case-state post-filter — still loads unbounded data, just discards more
- Time-window query (events after last boot timestamp) — requires persisting boot timestamps, misses events from before a crash
**Rationale:** `CrossTenantCaseInstanceRepository.findNonTerminal()` already exists and is bounded. Per-case queries scope to exactly the cases that need recovery.
**Trade-offs:** N+1 query pattern — one per non-terminal case. Acceptable because non-terminal case count is bounded and typically small at restart.
**Sources:** `DefaultWorkerExecutionRecoveryService.java:62`, `CrossTenantCaseInstanceRepository.findNonTerminal()`
**Exploration:** quick
**Status:** captured

## D4: Timeout fix

**Choice:** `shutdownNow()` + `awaitTermination()` with hard timeout, then proceed regardless
**Alternatives:**
- Keep try-with-resources and accept blocking — the current bug
- Future.cancel(true) + explicit executor.shutdown — same effect, more verbose
**Rationale:** `shutdownNow()` interrupts running tasks and returns immediately. `awaitTermination()` with a short grace period ensures cleanup without blocking startup indefinitely.
**Trade-offs:** Interrupted recovery tasks may leave partial state — but the case is still non-terminal and will be re-evaluated
**Sources:** `WorkerRecoveryCoordinator.java:60-71`
**Exploration:** quick
**Status:** captured

## D5: Case re-evaluation at real startup

**Choice:** Register `CaseRecoveryParticipant` as a `@Priority(160) StartupEvent` observer so it runs at real boot (after definitions at 150)
**Alternatives:**
- Separate `CaseReEvaluationStartup` class — duplicates the logic already in CaseRecoveryParticipant
- Fire via `DefaultEngineLifecycleSimulator` at startup — the simulator is test infrastructure, not production startup
**Rationale:** CaseRecoveryParticipant already does exactly what's needed. Adding a StartupEvent observer method reuses the existing code path.
**Trade-offs:** CaseRecoveryParticipant now has dual invocation paths (StartupEvent + simulateRestart). Must ensure idempotency.
**Sources:** `CaseRecoveryParticipant.java`, `DefaultEngineLifecycleSimulator.java`
**Exploration:** quick
**Status:** captured

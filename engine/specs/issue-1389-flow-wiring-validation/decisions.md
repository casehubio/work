## D1: Unique WorkflowDefinitionId for doc-less workers

**Choice:** Generate a unique document per worker using the worker name as the name field (`namespace=casehub, name=<workerName>, version=1.0.0`). For triage-modified variants, append a hash of the modification to the version field.
**Alternatives:**
- Bypass the cache — call `WorkflowDefinition.of(app, workflow)` directly, skipping `computeIfAbsent`. Loses caching for repeated executions.
- Per-FlowWorkerFunction instance cache — hold the definition on the function object. SDK cache becomes irrelevant but diverges from SDK usage pattern.
**Rationale:** Deterministic, debuggable names. Worker name is already unique within a case definition. Triage hash in version ensures modified variants get their own cache entry without colliding with the base.
**Trade-offs:** Relies on worker name uniqueness within a case definition (already enforced by the YAML converter).
**Sources:** `FlowWorkerFunctionProvider.java:56-63`, `WorkflowApplication.java:581-584` (SDK), `PlaybookTriageModificationApplicator.java:72`
**Exploration:** quick
**Status:** captured

## D2: Eager registration of casehub:* dispatchers

**Choice:** New `@ApplicationScoped` class with `@Observes StartupEvent` that injects all three dispatcher beans (`CasehubDispatch`, `CasehubJudgment`, `CasehubAgentDispatch`), forcing CDI to create them and triggering registration. Replace `CasehubFlowContext` static holder with CDI injection into the startup bean.
**Alternatives:**
- Add `@Startup` to producers — simpler but less explicit about ordering and intent.
- Move to `@Observes StartupEvent` in FlowBeans — collocated but overloads FlowBeans with both production and lifecycle responsibilities.
**Rationale:** Clean separation: producers create beans, startup bean wires them. Eliminates the static holder anti-pattern. Startup observer guarantees registration happens before any flow execution.
**Trade-offs:** One more class. The static `CasehubFlowContext` pattern must be replaced — `CasehubCallableTaskBuilder` (ServiceLoader, not CDI) currently uses it.
**Sources:** `flow/quarkus/FlowBeans.java:70-125`, `CasehubFlowContext.java`, `CasehubCallableTaskBuilder.java:50-58`
**Exploration:** quick
**Status:** captured

## D3: Call name, agentId, and JQ validation at YAML conversion time

**Choice:** Validate call names against `CallableDispatchRegistry`, `agentId` against `AgentRegistry`, and pre-compile JQ expressions during `YamlCaseDefinitionConverter.convertWorkers()`. Fail definition load — no case with invalid flow references can be registered.
**Alternatives:**
- Extend `AgentTaskBindingResolver` — startup-time validation after registration. Risk: validation happens after the definition is already in the registry.
- Layered validation — syntax/JQ at conversion, referential integrity at startup. Two passes, more complete but more complex.
**Rationale:** Fail-fast at the point of definition load. A typo in `call:` or `agentId` is caught immediately, not on first execution. JQ compilation errors are caught before any case runs.
**Trade-offs:** Requires `CallableDispatchRegistry` and `AgentRegistry` to be available during YAML conversion. This may require adjusting bootstrap ordering (registries must be initialized before definitions are loaded).
**Sources:** `CasehubCallableTaskBuilder.java:33-34` (Javadoc noting lack of validation), `CasehubAgentDispatch.java:96-98`, `AgentTaskBindingResolver.java:59-99`
**Exploration:** quick
**Depends on:** D2 (registries must be populated before validation can run)
**Status:** captured

## D4: Remove duplicate bean producers, use CDI injection

**Choice:** Remove the `FlowBeans` producers for `FlowWorkerFunctionProvider` and `FlowWorkerFunctionHandler`. Let CDI discover them via their existing `@ApplicationScoped` class annotations. The `@Inject` 4-arg constructor on `FlowWorkerFunctionHandler` gets used, which injects `TriageModificationProvider`. Add `@ApplicationScoped` to `PlaybookWorkerFunctionProvider`.
**Alternatives:**
- Keep producers, remove class annotations — works but means all wiring lives in FlowBeans, harder to follow.
- Keep producers as `@DefaultBean` — class-level bean takes precedence. Works but leaves dead producer code.
**Rationale:** Eliminates the duplicate bean risk. The 4-arg constructor is the CDI-intended path and brings `TriageModificationProvider` in. Adding `@ApplicationScoped` to `PlaybookWorkerFunctionProvider` makes it discoverable for YAML `steps:` workers.
**Trade-offs:** FlowBeans becomes smaller (fewer producers). Any test that relied on the 3-arg constructor behavior (no triage) would need updating.
**Sources:** `FlowWorkerFunctionHandler.java:52,60-70,72-77`, `FlowBeans.java:55-68`, `PlaybookWorkerFunctionProvider.java`
**Exploration:** quick
**Status:** captured

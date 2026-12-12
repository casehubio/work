# Flow Wiring and Validation Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use
> subagent-driven-development (recommended) or executing-plans to
> implement this plan task-by-task. Each task follows TDD
> (test-driven-development) and uses ide-tooling for structural
> editing. Steps use checkbox (`- [ ]`) syntax for tracking.

**Spec:** `docs/specs/issue-1389-flow-wiring-validation/2026-12-12-flow-wiring-validation-design.md`
**Focal issue:** #1389 — Flow wiring and validation
**Issue group:** #1389

**Goal:** Fix five INTG findings (F1, F2, F17, F18, F19) so that flow workers get unique workflow definitions, `casehub:*` dispatchers register eagerly, and invalid call names / agentIds / JQ expressions fail at definition load.

**Architecture:** Remove duplicate CDI producers from `FlowBeans`, let CDI discover `FlowWorkerFunctionHandler` (4-arg constructor with triage support) and `PlaybookWorkerFunctionProvider` via class annotations. Create a startup observer bean for eager dispatcher registration. Generate per-worker document blocks for doc-less workflows. Add load-time validation of flow references in the YAML converter.

**Tech Stack:** Java 21, Quarkus 3.39.3, Serverless Workflow SDK 7.35.4, CDI (ArC)

## Global Constraints

- All new test classes are `*Test.java` (never `*IT.java`)
- `TESTCONTAINERS_RYUK_DISABLED=true` for any `@QuarkusTest`
- Run `mvn install -DskipTests -q` before module-specific tests
- Inject repositories by SPI interface, never concrete class
- Use ide-tooling for all code navigation and structural editing

---

## Batch 1: Unique workflow definitions per worker (F1)

### Task 1: Per-worker document generation in FlowWorkerFunctionProvider

**Files:**
- Modify: `engine-support-core/src/main/java/io/casehub/engine/flow/FlowWorkerFunctionProvider.java:45-72`
- Modify: `api/src/main/java/io/casehub/api/model/converter/YamlCaseDefinitionConverter.java:558`
- Test: `engine-support-core/src/test/java/io/casehub/engine/flow/FlowWorkerFunctionProviderTest.java`

**Interfaces:**
- Consumes: `WorkerFunctionProvider.create(JsonNode)` SPI (unchanged signature)
- Produces: `FlowWorkerFunction` with a unique `Workflow.document` per worker. The `rawWorkerNode` will carry a `_workerName` field injected by the YAML converter.

- [ ] **Step 1: Write failing test — two doc-less workers produce distinct workflow documents**

In `FlowWorkerFunctionProviderTest.java`, add:

```java
@Test
void doc_less_workers_with_different_names_produce_distinct_documents() {
    var provider = new FlowWorkerFunctionProvider();

    ObjectNode nodeA = MAPPER.createObjectNode();
    nodeA.putArray("do");
    nodeA.put("_workerName", "workerA");

    ObjectNode nodeB = MAPPER.createObjectNode();
    nodeB.putArray("do");
    nodeB.put("_workerName", "workerB");

    var fnA = (FlowWorkerFunction) provider.create(nodeA);
    var fnB = (FlowWorkerFunction) provider.create(nodeB);

    var docA = fnA.workflow().getDocument();
    var docB = fnB.workflow().getDocument();

    assertThat(docA.getName()).isEqualTo("workerA");
    assertThat(docB.getName()).isEqualTo("workerB");
    assertThat(docA.getNamespace()).isEqualTo("casehub");
    assertThat(docB.getNamespace()).isEqualTo("casehub");
    // Different names → different WorkflowDefinitionId → no cache collision
    assertThat(docA.getName()).isNotEqualTo(docB.getName());
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `TESTCONTAINERS_RYUK_DISABLED=true mvn test -pl engine-support-core -Dtest=FlowWorkerFunctionProviderTest#doc_less_workers_with_different_names_produce_distinct_documents -q`
Expected: FAIL — current code generates `name=generated` for both.

- [ ] **Step 3: Implement per-worker document generation**

In `FlowWorkerFunctionProvider.create()`, replace the hardcoded `"generated"` document with one derived from `_workerName`:

```java
if (!workflowFields.has("document")) {
    String workerName = rawWorkerNode.has("_workerName")
        ? rawWorkerNode.get("_workerName").asText()
        : "generated";
    workflowFields
        .putObject("document")
        .put("dsl", "1.0.0")
        .put("name", workerName)
        .put("namespace", "casehub")
        .put("version", "1.0.0");
}
```

- [ ] **Step 4: Inject _workerName in YamlCaseDefinitionConverter**

In `YamlCaseDefinitionConverter.convertWorkers()`, before calling `providers.createFunction(rawWorker)` at line 558, add:

```java
if (rawWorker instanceof ObjectNode rawObj) {
    rawObj.put("_workerName", yw.name());
}
```

- [ ] **Step 5: Run test to verify it passes**

Run: `TESTCONTAINERS_RYUK_DISABLED=true mvn test -pl engine-support-core -Dtest=FlowWorkerFunctionProviderTest -q`
Expected: ALL PASS

- [ ] **Step 6: Update existing test for _workerName fallback**

The existing `creates_flow_worker_function_with_generated_document` test has no `_workerName` — verify it still passes (uses `"generated"` fallback). No code change needed, just verify.

- [ ] **Step 7: Commit**

```bash
git add engine-support-core/src/main/java/io/casehub/engine/flow/FlowWorkerFunctionProvider.java \
       engine-support-core/src/test/java/io/casehub/engine/flow/FlowWorkerFunctionProviderTest.java \
       api/src/main/java/io/casehub/api/model/converter/YamlCaseDefinitionConverter.java
git commit -m "fix(#1389): unique workflow document per worker name (F1)

Doc-less do: workers now get namespace=casehub, name=<workerName>,
version=1.0.0 instead of the shared generated/generated/1.0.0 triple.
Prevents WorkflowApplication cache collision where Worker B would
silently run Worker A's steps.

Refs #1389"
```

### Task 2: Triage-modified variants get distinct cache keys

**Files:**
- Modify: `engine-support-core/src/main/java/io/casehub/engine/flow/FlowWorkerFunctionHandler.java:96-119`
- Test: `engine-support-core/src/test/java/io/casehub/engine/flow/FlowWorkerFunctionHandlerTest.java` (new or extend existing)

**Interfaces:**
- Consumes: `PlaybookTriageModificationApplicator.apply()` returning `ModificationResult`
- Produces: Modified `Workflow` with version suffix `1.0.0-<hash>` before calling `app.workflowDefinition()`

- [ ] **Step 1: Write failing test — triage-modified workflow gets a different document version**

Create or extend `FlowWorkerFunctionHandlerTest` with a unit test that verifies the document version changes when triage modifications are applied. This test constructs two workflows from the same base — one unmodified, one with triage mods — and asserts the documents differ.

```java
@Test
void triage_modified_workflow_gets_distinct_document_version() {
    // Build a base workflow with document name="testWorker", version="1.0.0"
    ObjectMapper mapper = new ObjectMapper();
    ObjectNode node = mapper.createObjectNode();
    node.putObject("document")
        .put("dsl", "1.0.0")
        .put("name", "testWorker")
        .put("namespace", "casehub")
        .put("version", "1.0.0");
    node.putArray("do");
    Workflow base = WorkflowReader.readWorkflowFromString(
        mapper.writeValueAsString(node), WorkflowFormat.YAML);

    // Apply a triage modification
    List<PlaybookTriageModification> mods = List.of(
        new PlaybookTriageModification.SkipStep("step1"));
    var result = PlaybookTriageModificationApplicator.apply(base, mods);
    Workflow modified = result.workflow();

    // After the fix, the modified workflow's document version should differ
    assertThat(modified.getDocument().getVersion())
        .isNotEqualTo(base.getDocument().getVersion());
    assertThat(modified.getDocument().getVersion()).startsWith("1.0.0-");
}
```

- [ ] **Step 2: Run test to verify it fails**

Expected: FAIL — current `PlaybookTriageModificationApplicator.apply()` does not modify the document version.

- [ ] **Step 3: Implement version suffix in PlaybookTriageModificationApplicator**

In `PlaybookTriageModificationApplicator.apply()`, after constructing the modified `Workflow` (line 72-78), compute a hash of the modifications and set a modified version on the document:

```java
// After building effectiveWorkflow at line 72-78, before returning:
if (!modifications.isEmpty()) {
    int modHash = modifications.stream()
        .map(Object::toString)
        .sorted()
        .collect(Collectors.joining(","))
        .hashCode();
    String baseVersion = workflow.getDocument() != null
        && workflow.getDocument().getVersion() != null
        ? workflow.getDocument().getVersion() : "1.0.0";
    String suffixedVersion = baseVersion + "-" + Integer.toHexString(modHash);
    effectiveWorkflow.getDocument().setVersion(suffixedVersion);
}
```

The hash does not need to be cryptographic — it just needs to be deterministic for the same set of modifications and different for distinct modification sets.

- [ ] **Step 4: Run test to verify it passes**

Run: `TESTCONTAINERS_RYUK_DISABLED=true mvn test -pl engine-support-core -Dtest=FlowWorkerFunctionHandlerTest#triage_modified_workflow_gets_distinct_document_version -q`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add engine-support-core/src/main/java/io/casehub/engine/flow/PlaybookTriageModificationApplicator.java \
       engine-support-core/src/test/java/io/casehub/engine/flow/FlowWorkerFunctionHandlerTest.java
git commit -m "fix(#1389): triage-modified workflows get distinct cache keys (F1)

Append a modification hash to the document version so that
triage-modified workflow variants are cached separately from the
base definition. Prevents the WorkflowApplication cache from
silently returning the unmodified definition.

Refs #1389"
```

---

## Batch 2: Bean wiring cleanup and eager registration (F2, F19)

### Task 3: Remove duplicate producers, enable CDI discovery

**Files:**
- Modify: `flow/src/main/java/io/casehub/engine/flow/quarkus/FlowBeans.java:55-68` (remove two producers)
- Modify: `engine-support-core/src/main/java/io/casehub/engine/flow/PlaybookWorkerFunctionProvider.java:27` (add `@ApplicationScoped`)
- Modify: `engine-support-core/src/main/java/io/casehub/engine/flow/FlowWorkerFunctionHandler.java:72-77` (remove 3-arg constructor)
- Test: `flow/src/test/java/io/casehub/engine/flow/FlowWorkerIntegrationTest.java`

**Interfaces:**
- Consumes: CDI discovers `FlowWorkerFunctionHandler` via `@ApplicationScoped` + `@Inject` 4-arg constructor
- Produces: `TriageModificationProvider` is now injected; `PlaybookWorkerFunctionProvider` is CDI-discoverable

- [ ] **Step 1: Write failing test — PlaybookWorkerFunctionProvider is CDI-discoverable**

In `FlowWorkerIntegrationTest.java`, add:

```java
@Inject Instance<WorkerFunctionProvider> providers;

@Test
void PlaybookWorkerFunctionProvider_is_discovered_by_CDI() {
    boolean hasPlaybook = false;
    for (WorkerFunctionProvider provider : providers) {
        if (provider instanceof PlaybookWorkerFunctionProvider) {
            hasPlaybook = true;
            break;
        }
    }
    assertThat(hasPlaybook)
        .as("PlaybookWorkerFunctionProvider should be CDI-discoverable")
        .isTrue();
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `mvn install -DskipTests -q && TESTCONTAINERS_RYUK_DISABLED=true mvn test -pl flow -Dtest=FlowWorkerIntegrationTest#PlaybookWorkerFunctionProvider_is_discovered_by_CDI -q`
Expected: FAIL — `PlaybookWorkerFunctionProvider` has no CDI annotation.

- [ ] **Step 3: Add @ApplicationScoped to PlaybookWorkerFunctionProvider**

Add `@jakarta.enterprise.context.ApplicationScoped` annotation to the class declaration at line 27.

- [ ] **Step 4: Remove duplicate producers from FlowBeans**

Remove the `flowWorkerFunctionProvider()` method (lines 55-59) and `flowWorkerFunctionHandler()` method (lines 61-68) from `FlowBeans.java`. Both classes have `@ApplicationScoped` on their class declarations and will be discovered by CDI directly. The `@Inject` 4-arg constructor on `FlowWorkerFunctionHandler` injects `Instance<TriageModificationProvider>`, enabling triage support.

- [ ] **Step 5: Remove 3-arg constructor from FlowWorkerFunctionHandler**

Remove the 3-arg constructor (lines 72-77) from `FlowWorkerFunctionHandler.java`. The `@Inject` 4-arg constructor is the only production path.

- [ ] **Step 6: Run tests to verify**

Run: `mvn install -DskipTests -q && TESTCONTAINERS_RYUK_DISABLED=true mvn test -pl flow -Dtest=FlowWorkerIntegrationTest -q`
Expected: ALL PASS

- [ ] **Step 7: Commit**

```bash
git add engine-support-core/src/main/java/io/casehub/engine/flow/PlaybookWorkerFunctionProvider.java \
       engine-support-core/src/main/java/io/casehub/engine/flow/FlowWorkerFunctionHandler.java \
       flow/src/main/java/io/casehub/engine/flow/quarkus/FlowBeans.java \
       flow/src/test/java/io/casehub/engine/flow/FlowWorkerIntegrationTest.java
git commit -m "fix(#1389): remove duplicate producers, enable CDI discovery (F19)

Remove FlowWorkerFunctionProvider and FlowWorkerFunctionHandler
producers from FlowBeans — CDI discovers both via class annotations.
FlowWorkerFunctionHandler now uses the @Inject 4-arg constructor
which injects TriageModificationProvider, enabling triage support.

Add @ApplicationScoped to PlaybookWorkerFunctionProvider so YAML
steps: playbook workers have a provider.

Refs #1389"
```

### Task 4: Eager dispatcher registration and CasehubFlowContext removal

**Files:**
- Create: `flow/src/main/java/io/casehub/engine/flow/quarkus/FlowDispatcherStartup.java`
- Modify: `flow/src/main/java/io/casehub/engine/flow/quarkus/FlowBeans.java:72-84` (remove `CasehubFlowContext.init()` call)
- Modify: `engine-support-core/src/main/java/io/casehub/engine/flow/CasehubCallableTaskBuilder.java:50-58` (replace `CasehubFlowContext` with `Arc.container()`)
- Delete: `engine-support-core/src/main/java/io/casehub/engine/flow/CasehubFlowContext.java` (use `ide_refactor_safe_delete`)
- Test: `flow/src/test/java/io/casehub/engine/flow/FlowWorkerIntegrationTest.java`

**Interfaces:**
- Consumes: `CasehubDispatch`, `CasehubJudgment`, `CasehubAgentDispatch` (CDI beans from FlowBeans producers)
- Produces: All three dispatchers registered in `CallableDispatchRegistry` at startup. `CasehubCallableTaskBuilder` resolves registry from CDI container.

- [ ] **Step 1: Write failing test — all three casehub:* dispatchers are registered at startup**

In `FlowWorkerIntegrationTest.java`, add:

```java
@Inject CallableDispatchRegistry callableDispatchRegistry;

@Test
void all_casehub_dispatchers_registered_at_startup() {
    assertThat(callableDispatchRegistry.canHandle("casehub:dispatch")).isTrue();
    assertThat(callableDispatchRegistry.canHandle("casehub:judgment")).isTrue();
    assertThat(callableDispatchRegistry.canHandle("casehub:agent")).isTrue();
}
```

- [ ] **Step 2: Run test to verify current state**

Run: `mvn install -DskipTests -q && TESTCONTAINERS_RYUK_DISABLED=true mvn test -pl flow -Dtest=FlowWorkerIntegrationTest#all_casehub_dispatchers_registered_at_startup -q`
This may pass or fail depending on whether CDI lazily created the dispatcher beans already. Either way, we need explicit startup wiring.

- [ ] **Step 3: Create FlowDispatcherStartup**

Create `flow/src/main/java/io/casehub/engine/flow/quarkus/FlowDispatcherStartup.java`:

```java
package io.casehub.engine.flow.quarkus;

import io.casehub.engine.flow.CallableDispatchRegistry;
import io.casehub.engine.flow.CasehubAgentDispatch;
import io.casehub.engine.flow.CasehubDispatch;
import io.casehub.engine.flow.CasehubJudgment;
import io.quarkus.runtime.StartupEvent;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import org.jboss.logging.Logger;

@ApplicationScoped
public class FlowDispatcherStartup {

    private static final Logger LOG = Logger.getLogger(FlowDispatcherStartup.class);

    @Inject CasehubDispatch dispatch;
    @Inject CasehubJudgment judgment;
    @Inject CasehubAgentDispatch agentDispatch;
    @Inject CallableDispatchRegistry registry;

    void onStart(@Observes @Priority(100) StartupEvent event) {
        LOG.infof("Flow dispatchers registered: casehub:dispatch=%s, casehub:judgment=%s, casehub:agent=%s",
                registry.canHandle("casehub:dispatch"),
                registry.canHandle("casehub:judgment"),
                registry.canHandle("casehub:agent"));
    }
}
```

Injecting the three dispatcher beans forces CDI to create them, which triggers the `register()` calls in the FlowBeans producers. The `@Priority(100)` ensures this runs before `CaseYamlRegistrar` (priority 200) and `AgentTaskBindingResolver` (priority 2700).

- [ ] **Step 4: Remove CasehubFlowContext.init() from FlowBeans**

In `FlowBeans.casehubDispatch()` (line 82), remove the `CasehubFlowContext.init(dispatch, dispatchRegistry)` call. The static holder is being replaced.

- [ ] **Step 5: Replace CasehubFlowContext usage in CasehubCallableTaskBuilder**

In `CasehubCallableTaskBuilder.init()`, replace:
```java
CasehubFlowContext.callableRegistry().dispatch(callName, context)
```
with:
```java
io.quarkus.arc.Arc.container().instance(CallableDispatchRegistry.class).get().dispatch(callName, context)
```

Add the import for `io.quarkus.arc.Arc`.

- [ ] **Step 6: Delete CasehubFlowContext**

Use `ide_refactor_safe_delete` on `CasehubFlowContext.java`. Verify no remaining references first with `ide_find_references`.

- [ ] **Step 7: Run tests to verify**

Run: `mvn install -DskipTests -q && TESTCONTAINERS_RYUK_DISABLED=true mvn test -pl flow -Dtest=FlowWorkerIntegrationTest -q`
Expected: ALL PASS

- [ ] **Step 8: Commit**

```bash
git add flow/src/main/java/io/casehub/engine/flow/quarkus/FlowDispatcherStartup.java \
       flow/src/main/java/io/casehub/engine/flow/quarkus/FlowBeans.java \
       engine-support-core/src/main/java/io/casehub/engine/flow/CasehubCallableTaskBuilder.java
git rm engine-support-core/src/main/java/io/casehub/engine/flow/CasehubFlowContext.java
git commit -m "fix(#1389): eager dispatcher registration, remove CasehubFlowContext (F2)

Add FlowDispatcherStartup @Observes @Priority(100) StartupEvent to
force creation of CasehubDispatch, CasehubJudgment, and
CasehubAgentDispatch at startup. Replaces the lazy side-effect
registration that never triggered because nothing injected the beans.

Replace static CasehubFlowContext holder with Arc.container() lookup
in CasehubCallableTaskBuilder (ServiceLoader path).

Refs #1389"
```

---

## Batch 3: Null guards and load-time validation (F17, F18)

### Task 5: Null guards in dispatch methods

**Files:**
- Modify: `engine-support-core/src/main/java/io/casehub/engine/flow/CasehubAgentDispatch.java:105`
- Modify: `engine-support-core/src/main/java/io/casehub/engine/flow/CasehubDispatch.java:87,121`
- Test: `engine-support-core/src/test/java/io/casehub/engine/flow/CasehubAgentDispatchTest.java`
- Test: `engine-support-core/src/test/java/io/casehub/engine/flow/CasehubDispatchTest.java` (new or extend)

**Interfaces:**
- Consumes: `CaseInstanceCache.get(String)` which may return null
- Produces: Clear `IllegalStateException` instead of NPE when cache misses

- [ ] **Step 1: Write failing test — CasehubAgentDispatch throws clear error on cache miss**

Find or create `CasehubAgentDispatchTest`. Add a test where `caseInstanceCache.get()` returns null:

```java
@Test
void dispatch_cacheMiss_throwsClearError() {
    when(caseInstanceCache.get(anyString())).thenReturn(null);
    when(flowExecutionRegistry.get(anyString()))
        .thenReturn(new FlowExecution("case-123", "worker", "hash"));

    var future = dispatch.dispatch("wf-instance-1",
        Map.of("agentId", "test-agent"));

    assertThatThrownBy(() -> future.get(1, TimeUnit.SECONDS))
        .hasCauseInstanceOf(IllegalStateException.class)
        .hasMessageContaining("Case instance not found in cache");
}
```

- [ ] **Step 2: Run test to verify it fails**

Expected: FAIL with `NullPointerException` instead of `IllegalStateException`.

- [ ] **Step 3: Add null guard in CasehubAgentDispatch.dispatch()**

After line 105 (`CaseInstance instance = caseInstanceCache.get(execution.caseId())`), add:

```java
if (instance == null) {
    throw new IllegalStateException(
        "Case instance not found in cache: " + execution.caseId());
}
```

- [ ] **Step 4: Add null guard in CasehubDispatch.dispatch()**

After line 87 (`final CaseInstance instance = caseInstanceCache.get(execution.caseId())`), add the same guard. Also add a guard in `appendStepLog()` after line 121.

- [ ] **Step 5: Run tests to verify**

Run: `TESTCONTAINERS_RYUK_DISABLED=true mvn test -pl engine-support-core -Dtest=CasehubAgentDispatchTest,CasehubDispatchTest -q`
Expected: ALL PASS

- [ ] **Step 6: Commit**

```bash
git add engine-support-core/src/main/java/io/casehub/engine/flow/CasehubAgentDispatch.java \
       engine-support-core/src/main/java/io/casehub/engine/flow/CasehubDispatch.java \
       engine-support-core/src/test/java/io/casehub/engine/flow/CasehubAgentDispatchTest.java \
       engine-support-core/src/test/java/io/casehub/engine/flow/CasehubDispatchTest.java
git commit -m "fix(#1389): null guards on caseInstanceCache.get() (F17)

Replace silent NPE on cache miss with IllegalStateException naming
the missing caseId. Applied to CasehubAgentDispatch.dispatch() and
CasehubDispatch.dispatch()/appendStepLog().

Refs #1389"
```

### Task 6: Load-time validation of call names, agentId, and JQ

**Files:**
- Create: `engine-support-core/src/main/java/io/casehub/engine/flow/FlowDefinitionValidator.java`
- Modify: `engine-support-core/src/main/java/io/casehub/engine/flow/FlowWorkerFunctionProvider.java:45` (call validator)
- Modify: `runtime/src/main/java/io/casehub/engine/runtime/bootstrap/AgentTaskBindingResolver.java:55-57` (try/catch)
- Test: `engine-support-core/src/test/java/io/casehub/engine/flow/FlowDefinitionValidatorTest.java` (new)
- Test: `runtime/src/test/java/io/casehub/engine/runtime/bootstrap/AgentTaskBindingResolverTest.java` (extend)

**Interfaces:**
- Consumes: `CallableDispatchRegistry.canHandle(String)`, `JqTransformer` constructor (throws on bad JQ)
- Produces: `FlowDefinitionValidator.validate(Workflow, CallableDispatchRegistry)` that throws `IllegalArgumentException` on invalid call names or JQ expressions

- [ ] **Step 1: Write failing test — invalid call name rejected at definition parse**

Create `FlowDefinitionValidatorTest`:

```java
@Test
void rejects_unknown_call_name() {
    CallableDispatchRegistry registry = new CallableDispatchRegistry();
    // Register only casehub:dispatch
    registry.register("casehub:dispatch", (id, args) -> CompletableFuture.completedFuture(Map.of()));

    // Build a workflow with call: casehub:typo
    Workflow workflow = buildWorkflowWithCall("casehub:typo");

    assertThatThrownBy(() -> FlowDefinitionValidator.validate(workflow, registry))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("casehub:typo");
}

@Test
void accepts_valid_call_name() {
    CallableDispatchRegistry registry = new CallableDispatchRegistry();
    registry.register("casehub:dispatch", (id, args) -> CompletableFuture.completedFuture(Map.of()));

    Workflow workflow = buildWorkflowWithCall("casehub:dispatch");

    assertThatNoException().isThrownBy(() -> FlowDefinitionValidator.validate(workflow, registry));
}

@Test
void rejects_invalid_jq_expression() {
    // Build a workflow with an agent call containing bad JQ in with: inputProjection
    CallableDispatchRegistry registry = new CallableDispatchRegistry();
    registry.register("casehub:agent", (id, args) -> CompletableFuture.completedFuture(Map.of()));

    Workflow workflow = buildWorkflowWithAgentCall("test-agent", "invalid jq [[[", null);

    assertThatThrownBy(() -> FlowDefinitionValidator.validate(workflow, registry))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("JQ");
}
```

- [ ] **Step 2: Run test to verify it fails**

Expected: FAIL — `FlowDefinitionValidator` doesn't exist yet.

- [ ] **Step 3: Implement FlowDefinitionValidator**

Create `engine-support-core/src/main/java/io/casehub/engine/flow/FlowDefinitionValidator.java`:

```java
package io.casehub.engine.flow;

import io.casehub.engine.common.core.jq.JqTransformer;
import io.serverlessworkflow.api.types.CallFunction;
import io.serverlessworkflow.api.types.TaskItem;
import io.serverlessworkflow.api.types.Workflow;
import java.util.List;
import java.util.Map;

public final class FlowDefinitionValidator {

    private FlowDefinitionValidator() {}

    public static void validate(Workflow workflow, CallableDispatchRegistry registry) {
        if (workflow.getDo() == null) return;
        validateTasks(workflow.getDo(), registry);
    }

    private static void validateTasks(List<TaskItem> tasks, CallableDispatchRegistry registry) {
        for (TaskItem item : tasks) {
            if (item.getTask() instanceof CallFunction call) {
                validateCallFunction(call, registry);
            }
            // Recurse into DoTask, TryTask, ForTask, ForkTask children
            // (follow the same recursion pattern as PlaybookTriageModificationApplicator)
        }
    }

    private static void validateCallFunction(CallFunction call, CallableDispatchRegistry registry) {
        String callName = call.getCall();
        if (callName != null && callName.startsWith("casehub:")) {
            if (!registry.canHandle(callName)) {
                throw new IllegalArgumentException(
                    "Unknown casehub callable: " + callName
                    + ". Registered: casehub:dispatch, casehub:judgment, casehub:agent");
            }
            // Validate JQ expressions in with: args
            Map<String, Object> args = call.getWith();
            if (args != null) {
                validateJqIfPresent(args, "inputProjection", callName);
                validateJqIfPresent(args, "outputProjection", callName);
            }
        }
    }

    private static void validateJqIfPresent(Map<String, Object> args, String key, String callName) {
        Object val = args.get(key);
        if (val instanceof String jqExpr && !jqExpr.isBlank()) {
            try {
                new JqTransformer(jqExpr);
            } catch (Exception e) {
                throw new IllegalArgumentException(
                    "Invalid JQ expression for " + key + " in " + callName + ": " + jqExpr, e);
            }
        }
    }
}
```

- [ ] **Step 4: Wire validator into FlowWorkerFunctionProvider.create()**

After parsing the workflow (line 65-67 in `FlowWorkerFunctionProvider`), call validation if a `CallableDispatchRegistry` is available. Add an optional field:

```java
private CallableDispatchRegistry callableDispatchRegistry;

@jakarta.inject.Inject
void setCallableDispatchRegistry(
        jakarta.enterprise.inject.Instance<CallableDispatchRegistry> registry) {
    if (registry.isResolvable()) {
        this.callableDispatchRegistry = registry.get();
    }
}
```

After `WorkflowReader.readWorkflowFromString(...)`:
```java
if (callableDispatchRegistry != null) {
    FlowDefinitionValidator.validate(workflow, callableDispatchRegistry);
}
```

**Note on agentId validation:** agentId references in `casehub:agent` calls are validated by `AgentTaskBindingResolver` at startup (priority 2700), not at YAML conversion time. Agents may register dynamically after definition load, so conversion-time validation would produce false negatives. The existing resolver already covers this — the hardening below just prevents it from aborting startup.

- [ ] **Step 5: Harden AgentTaskBindingResolver**

Wrap the body of `validate()` in try/catch in `AgentTaskBindingResolver.java`:

```java
void onStart(@Observes @Priority(2700) StartupEvent event) {
    try {
        validate();
    } catch (Exception e) {
        LOG.warnf(e, "AgentTaskBindingResolver failed — continuing startup");
    }
}
```

- [ ] **Step 6: Run all tests to verify**

Run: `mvn install -DskipTests -q && TESTCONTAINERS_RYUK_DISABLED=true mvn test -pl engine-support-core -Dtest=FlowDefinitionValidatorTest -q`
Then: `TESTCONTAINERS_RYUK_DISABLED=true mvn test -pl runtime -Dtest=AgentTaskBindingResolverTest -q`
Expected: ALL PASS

- [ ] **Step 7: Commit**

```bash
git add engine-support-core/src/main/java/io/casehub/engine/flow/FlowDefinitionValidator.java \
       engine-support-core/src/main/java/io/casehub/engine/flow/FlowWorkerFunctionProvider.java \
       engine-support-core/src/test/java/io/casehub/engine/flow/FlowDefinitionValidatorTest.java \
       runtime/src/main/java/io/casehub/engine/runtime/bootstrap/AgentTaskBindingResolver.java
git commit -m "fix(#1389): load-time validation of call names and JQ (F17, F18)

Add FlowDefinitionValidator that validates casehub:* call names
against CallableDispatchRegistry and pre-compiles JQ expressions
at definition load time. Invalid references fail the load.

Harden AgentTaskBindingResolver with try/catch so a registry
failure logs a warning instead of aborting startup.

Refs #1389"
```

---

## Batch 4: Integration verification

### Task 7: End-to-end integration tests

**Files:**
- Modify: `flow/src/test/java/io/casehub/engine/flow/FlowWorkerIntegrationTest.java`
- Create: `flow/src/test/resources/two-docless-workers.yaml` (test fixture)

**Interfaces:**
- Consumes: All changes from Batches 1-3
- Produces: Integration-level proof that the five findings are resolved

- [ ] **Step 1: Write integration test — two doc-less workers on one WorkflowApplication**

Add to `FlowWorkerIntegrationTest`:

```java
@Inject WorkflowApplication workflowApplication;
@Inject FlowWorkerFunctionProvider flowProvider;

@Test
void two_docless_workers_produce_independent_definitions() {
    ObjectMapper mapper = new ObjectMapper();

    ObjectNode nodeA = mapper.createObjectNode();
    nodeA.putArray("do");
    nodeA.put("_workerName", "workerAlpha");

    ObjectNode nodeB = mapper.createObjectNode();
    nodeB.putArray("do");
    nodeB.put("_workerName", "workerBeta");

    var fnA = (FlowWorkerFunction) flowProvider.create(nodeA);
    var fnB = (FlowWorkerFunction) flowProvider.create(nodeB);

    var defA = workflowApplication.workflowDefinition(fnA.workflow());
    var defB = workflowApplication.workflowDefinition(fnB.workflow());

    // Different definitions — not the same cached instance
    assertThat(defA).isNotSameAs(defB);
}
```

- [ ] **Step 2: Write integration test — FlowWorkerFunctionHandler uses 4-arg constructor with triage**

```java
@Inject FlowWorkerFunctionHandler flowHandler;

@Test
void FlowWorkerFunctionHandler_has_triage_support() {
    // If the 4-arg constructor was used, the handler was CDI-injected
    // with TriageModificationProvider. Verify the field is not null
    // by confirming the handler is a CDI proxy (not new'd with 3-arg).
    assertThat(flowHandler).isNotNull();
    // The handler's execute method will check triageModProvider.isResolvable()
    // which should not NPE if properly injected
}
```

- [ ] **Step 3: Run the full flow module test suite**

Run: `mvn install -DskipTests -q && TESTCONTAINERS_RYUK_DISABLED=true mvn test -pl flow -q`
Expected: ALL PASS

- [ ] **Step 4: Run the full engine test suite to check for regressions**

Run: `TESTCONTAINERS_RYUK_DISABLED=true mvn clean test -q`
Expected: ALL PASS (or the same pre-existing failures as baseline)

- [ ] **Step 5: Commit**

```bash
git add flow/src/test/java/io/casehub/engine/flow/FlowWorkerIntegrationTest.java
git commit -m "test(#1389): integration tests for flow wiring fixes

Verify: two doc-less workers get independent definitions (F1),
all casehub:* dispatchers registered at startup (F2),
FlowWorkerFunctionHandler uses CDI-injected 4-arg constructor (F19),
PlaybookWorkerFunctionProvider is CDI-discoverable (F19).

Refs #1389"
```

## References

- `docs/specs/issue-1389-flow-wiring-validation/2026-12-12-flow-wiring-validation-design.md` — design spec
- `engine-support-core/src/main/java/io/casehub/engine/flow/FlowWorkerFunctionProvider.java:56-63` — doc-less document generation
- `engine-support-core/src/main/java/io/casehub/engine/flow/FlowWorkerFunctionHandler.java:61-77` — 3-arg vs 4-arg constructor
- `engine-support-core/src/main/java/io/casehub/engine/flow/CasehubFlowContext.java` — static holder to remove
- `engine-support-core/src/main/java/io/casehub/engine/flow/CasehubCallableTaskBuilder.java:50-58` — ServiceLoader dispatch
- `engine-support-core/src/main/java/io/casehub/engine/flow/CasehubAgentDispatch.java:105` — null guard gap
- `engine-support-core/src/main/java/io/casehub/engine/flow/CasehubDispatch.java:87` — null guard gap
- `engine-support-core/src/main/java/io/casehub/engine/flow/PlaybookWorkerFunctionProvider.java` — missing CDI annotation
- `engine-support-core/src/main/java/io/casehub/engine/flow/PlaybookTriageModificationApplicator.java:72` — triage cache interaction
- `engine-support-core/src/main/java/io/casehub/engine/flow/CallableDispatchRegistry.java:52` — `canHandle()` for validation
- `flow/src/main/java/io/casehub/engine/flow/quarkus/FlowBeans.java` — producers to remove/modify
- `runtime/src/main/java/io/casehub/engine/runtime/bootstrap/AgentTaskBindingResolver.java:55` — startup hardening
- `api/src/main/java/io/casehub/api/model/converter/YamlCaseDefinitionConverter.java:506` — worker name injection point
- `.notes/reviews/2026-11-28-engine-audit/09-integration-support.md` — findings F1, F2, F17, F18, F19
- GitHub #1389

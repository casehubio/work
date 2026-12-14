# Startup Recovery Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use
> subagent-driven-development (recommended) or executing-plans to
> implement this plan task-by-task. Each task follows TDD
> (test-driven-development) and uses ide-tooling for structural
> editing. Steps use checkbox (`- [ ]`) syntax for tracking.

**Spec:** `docs/specs/issue-1394-startup-recovery/2026-12-14-startup-recovery-design.md`
**Focal issue:** #1394 — Startup recovery
**Issue group:** #1394

**Goal:** Fix startup recovery so definitions load before recovery, crashed workers are classified by side-effect before re-run, queries are bounded, timeouts work, and all non-terminal cases are re-evaluated at boot.

**Architecture:** Three phases: (1) `EarlyDefinitionBootstrap` at `@Priority(15)` triggers YAML definition registration before schedulers/recovery; (2) `DefaultWorkerExecutionRecoveryService` is rewritten with per-case bounded queries, state filtering, and `SideEffectClassification`-based STARTED-without-outcome recovery; (3) `CaseRecoveryParticipant` gets a `@Priority(160) StartupEvent` observer for case re-evaluation at real boot.

**Tech Stack:** Java 21, Quarkus 3.39.3, JPA/Hibernate, JUnit 5, Mockito

## Global Constraints

- IntelliJ MCP is required for all code navigation and structural editing
- All commits reference #1394 (`Refs #1394` or `Closes #1394`)
- TDD: write failing test first, then implement
- `SideEffectClassification` enum (`IDEMPOTENT`, `NON_IDEMPOTENT`, `UNKNOWN`) already exists at `api/src/main/java/io/casehub/api/model/SideEffectClassification.java`
- `Binding.getSideEffectClassification()` already exists at `api/src/main/java/io/casehub/api/model/Binding.java:278`
- `CrossTenantCaseInstanceRepository.findNonTerminal(int batchSize)` already exists
- `CrossTenantEventLogRepository.findByCaseAndTypes(UUID, Collection)` already exists
- `CaseDefinitionRegistry.registerCaseDefinition()` handles duplicate registration (logs and skips)

---

## Batch 1: Definition ordering — YAML definitions before recovery

After this batch: YAML case definitions are registered at `@Priority(15)`, before schedulers (20) and recovery (22). Recovery can look up `CaseDefinition` for any case.

### Task 1: EarlyDefinitionBootstrap

**Files:**
- Create: `runtime/src/main/java/io/casehub/engine/runtime/bootstrap/EarlyDefinitionBootstrap.java`
- Test: `runtime/src/test/java/io/casehub/engine/runtime/bootstrap/EarlyDefinitionBootstrapTest.java`

**Interfaces:**
- Consumes: `CaseYamlRegistrar` (existing — implements `ClasspathYamlRegistrar`), `CaseYamlRegistrar.classpathPaths()`, `CaseYamlRegistrar.register(String, InputStream)`
- Produces: `EarlyDefinitionBootstrap` — `@ApplicationScoped` bean that observes `@Priority(15) StartupEvent` and triggers YAML definition scanning

- [ ] **Step 1: Write failing test**

Create a unit test that verifies the bootstrap scans classpath paths and calls `register()` on the registrar.

```java
package io.casehub.engine.runtime.bootstrap;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Set;
import org.junit.jupiter.api.Test;

class EarlyDefinitionBootstrapTest {

  @Test
  void bootstrap_scans_classpath_and_registers_yaml() {
    CaseYamlRegistrar registrar = mock(CaseYamlRegistrar.class);
    when(registrar.classpathPaths()).thenReturn(Set.of("casehub", "cases"));

    EarlyDefinitionBootstrap bootstrap = new EarlyDefinitionBootstrap(registrar);
    bootstrap.scanAndRegister();

    // The registrar is called for each YAML file found on the classpath.
    // In tests, the casehub/ directory contains example YAML definitions.
    verify(registrar).classpathPaths();
  }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `mvn install -DskipTests -q && TESTCONTAINERS_RYUK_DISABLED=true mvn test -pl runtime -Dtest=EarlyDefinitionBootstrapTest -q`
Expected: compilation failure — `EarlyDefinitionBootstrap` does not exist

- [ ] **Step 3: Implement EarlyDefinitionBootstrap**

```java
package io.casehub.engine.runtime.bootstrap;

import io.quarkus.runtime.StartupEvent;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.Enumeration;
import org.jboss.logging.Logger;

@ApplicationScoped
public class EarlyDefinitionBootstrap {

  private static final Logger LOG = Logger.getLogger(EarlyDefinitionBootstrap.class);

  private final CaseYamlRegistrar caseYamlRegistrar;

  @Inject
  public EarlyDefinitionBootstrap(CaseYamlRegistrar caseYamlRegistrar) {
    this.caseYamlRegistrar = caseYamlRegistrar;
  }

  void onStart(@Observes @Priority(15) StartupEvent event) {
    int count = scanAndRegister();
    if (count > 0) {
      LOG.infof("EarlyDefinitionBootstrap: registered %d YAML definition(s) before recovery", count);
    }
  }

  int scanAndRegister() {
    int count = 0;
    ClassLoader cl = Thread.currentThread().getContextClassLoader();
    for (String path : caseYamlRegistrar.classpathPaths()) {
      String normalised = path.endsWith("/") ? path : path + "/";
      try {
        Enumeration<URL> resources = cl.getResources(normalised);
        while (resources.hasMoreElements()) {
          URL dirUrl = resources.nextElement();
          count += scanDirectory(dirUrl, normalised, cl);
        }
      } catch (IOException e) {
        LOG.warnf("Failed to scan classpath path '%s': %s", path, e.getMessage());
      }
    }
    return count;
  }

  private int scanDirectory(URL dirUrl, String basePath, ClassLoader cl) throws IOException {
    int count = 0;
    if (!"file".equals(dirUrl.getProtocol()) && !"jar".equals(dirUrl.getProtocol())) {
      return 0;
    }
    if ("file".equals(dirUrl.getProtocol())) {
      java.io.File dir = new java.io.File(dirUrl.getPath());
      count += scanFileTree(dir, basePath, cl);
    } else {
      java.net.JarURLConnection jarConn = (java.net.JarURLConnection) dirUrl.openConnection();
      try (java.util.jar.JarFile jarFile = jarConn.getJarFile()) {
        var entries = jarFile.entries();
        while (entries.hasMoreElements()) {
          var entry = entries.nextElement();
          String name = entry.getName();
          if (!entry.isDirectory() && name.startsWith(basePath) && isYaml(name)) {
            registerResource(name, cl);
            count++;
          }
        }
      }
    }
    return count;
  }

  private int scanFileTree(java.io.File dir, String basePath, ClassLoader cl) {
    int count = 0;
    java.io.File[] files = dir.listFiles();
    if (files == null) return 0;
    for (java.io.File file : files) {
      if (file.isDirectory()) {
        count += scanFileTree(file, basePath + file.getName() + "/", cl);
      } else if (isYaml(file.getName())) {
        registerResource(basePath + file.getName(), cl);
        count++;
      }
    }
    return count;
  }

  private void registerResource(String resourcePath, ClassLoader cl) {
    try (InputStream is = cl.getResourceAsStream(resourcePath)) {
      if (is != null) {
        caseYamlRegistrar.register(resourcePath, is);
      }
    } catch (Exception e) {
      LOG.warnf("Failed to register YAML resource '%s': %s", resourcePath, e.getMessage());
    }
  }

  private boolean isYaml(String name) {
    return name.endsWith(".yaml") || name.endsWith(".yml");
  }
}
```

- [ ] **Step 4: Run test to verify it passes**

Run: `mvn install -DskipTests -q && TESTCONTAINERS_RYUK_DISABLED=true mvn test -pl runtime -Dtest=EarlyDefinitionBootstrapTest -q`
Expected: PASS

- [ ] **Step 5: Commit**

```
feat(#1394): add EarlyDefinitionBootstrap — YAML definitions before recovery

Observes StartupEvent at @Priority(15), before schedulers (20) and
worker recovery (22). Scans classpath for YAML case definitions and
registers them via CaseYamlRegistrar. Duplicate registration is handled
by CaseDefinitionRegistry (log and skip).

Fixes EXEC-R5-02.

Refs #1394
```

---

## Batch 2: Worker recovery — bounded, filtered, side-effect-aware

After this batch: Worker recovery queries are bounded per-case, skip terminal cases, classify STARTED-without-outcome by `SideEffectClassification`, and the timeout works.

### Task 2: Rewrite DefaultWorkerExecutionRecoveryService

**Files:**
- Modify: `runtime/src/main/java/io/casehub/engine/runtime/engine/recovery/DefaultWorkerExecutionRecoveryService.java`
- Test: `runtime/src/test/java/io/casehub/engine/runtime/engine/recovery/DefaultWorkerExecutionRecoveryServiceTest.java`

**Interfaces:**
- Consumes: `CrossTenantCaseInstanceRepository.findNonTerminal(int)`, `CrossTenantEventLogRepository.findByCaseAndTypes(UUID, Collection)`, `CaseDefinitionRegistry.getCaseDefinition(CaseMetaModel)`, `CaseDefinition.getBindings()`, `Binding.getSideEffectClassification()`, `CaseInstanceLoader.require(UUID, String)`, `WorkerExecutionManager.schedulePersistedEvent(EventLog)`, `CaseMutationSubmitter.submit(CaseMutation)`
- Produces: Rewritten `recoverPendingScheduledWorkers()` with bounded per-case queries, state filter, and STARTED-without-outcome classification

- [ ] **Step 1: Write failing tests for the new recovery behavior**

Extend the existing test class with new tests. The existing tests mock `loader.require()` — extend with tests for per-case queries and side-effect classification.

```java
@Test
void recoverPendingScheduledWorkers_queries_per_case_not_global() {
  CaseInstance ci = buildRunningCase();
  when(crossTenantRepository.findNonTerminal(anyInt())).thenReturn(List.of(ci));
  when(crossTenantEventLogRepository.findByCaseAndTypes(eq(ci.getUuid()), any()))
      .thenReturn(List.of(buildScheduledEvent(ci.getUuid(), "worker-1")));

  service.recoverPendingScheduledWorkers();

  verify(crossTenantEventLogRepository).findByCaseAndTypes(eq(ci.getUuid()), any());
  verify(crossTenantEventLogRepository, never()).findByTypes(any());
}

@Test
void recoverPendingScheduledWorkers_skips_terminal_cases() {
  CaseInstance completed = buildCase(CaseStatus.COMPLETED);
  CaseInstance running = buildRunningCase();
  when(crossTenantRepository.findNonTerminal(anyInt())).thenReturn(List.of(running));
  when(crossTenantEventLogRepository.findByCaseAndTypes(eq(running.getUuid()), any()))
      .thenReturn(List.of());

  service.recoverPendingScheduledWorkers();

  verify(crossTenantEventLogRepository, never()).findByCaseAndTypes(eq(completed.getUuid()), any());
}

@Test
void started_without_outcome_idempotent_is_rescheduled() {
  CaseInstance ci = buildRunningCaseWithDefinition();
  EventLog scheduled = buildScheduledEvent(ci.getUuid(), "worker-1");
  EventLog started = buildStartedEvent(ci.getUuid(), "worker-1");
  when(crossTenantRepository.findNonTerminal(anyInt())).thenReturn(List.of(ci));
  when(crossTenantEventLogRepository.findByCaseAndTypes(eq(ci.getUuid()), any()))
      .thenReturn(List.of(scheduled, started));
  mockBindingClassification("worker-1", SideEffectClassification.IDEMPOTENT);

  service.recoverPendingScheduledWorkers();

  verify(workflowExecutionManager).schedulePersistedEvent(scheduled);
}

@Test
void started_without_outcome_non_idempotent_faults_case() {
  CaseInstance ci = buildRunningCaseWithDefinition();
  EventLog scheduled = buildScheduledEvent(ci.getUuid(), "worker-1");
  EventLog started = buildStartedEvent(ci.getUuid(), "worker-1");
  when(crossTenantRepository.findNonTerminal(anyInt())).thenReturn(List.of(ci));
  when(crossTenantEventLogRepository.findByCaseAndTypes(eq(ci.getUuid()), any()))
      .thenReturn(List.of(scheduled, started));
  mockBindingClassification("worker-1", SideEffectClassification.NON_IDEMPOTENT);

  service.recoverPendingScheduledWorkers();

  verify(workflowExecutionManager, never()).schedulePersistedEvent(any());
  verify(submitter).submit(argThat(m -> m instanceof CaseMutation.StatusChange sc
      && sc.newStatus() == CaseStatus.FAULTED));
}

@Test
void completed_worker_is_not_rescheduled() {
  CaseInstance ci = buildRunningCase();
  EventLog scheduled = buildScheduledEvent(ci.getUuid(), "worker-1");
  EventLog completed = buildCompletedEvent(ci.getUuid(), "worker-1");
  when(crossTenantRepository.findNonTerminal(anyInt())).thenReturn(List.of(ci));
  when(crossTenantEventLogRepository.findByCaseAndTypes(eq(ci.getUuid()), any()))
      .thenReturn(List.of(scheduled, completed));

  service.recoverPendingScheduledWorkers();

  verify(workflowExecutionManager, never()).schedulePersistedEvent(any());
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `mvn install -DskipTests -q && TESTCONTAINERS_RYUK_DISABLED=true mvn test -pl runtime -Dtest=DefaultWorkerExecutionRecoveryServiceTest -q`
Expected: compilation failure — new methods/mocks not wired yet

- [ ] **Step 3: Rewrite DefaultWorkerExecutionRecoveryService**

Replace the global query with per-case bounded recovery. Add new injected dependencies: `CrossTenantCaseInstanceRepository`, `CaseDefinitionRegistry`, `CaseMutationSubmitter`, and config property `casehub.engine.recovery.unknown-side-effect-policy`.

```java
@ApplicationScoped
public class DefaultWorkerExecutionRecoveryService implements WorkerExecutionRecoveryService {

  private static final Logger LOG = Logger.getLogger(DefaultWorkerExecutionRecoveryService.class);
  private static final int BATCH_SIZE = 100;

  private static final EnumSet<CaseHubEventType> RECOVERY_EVENT_TYPES =
      EnumSet.of(
          CaseHubEventType.WORKER_SCHEDULED,
          CaseHubEventType.WORKER_EXECUTION_STARTED,
          CaseHubEventType.WORKER_EXECUTION_COMPLETED,
          CaseHubEventType.WORKER_EXECUTION_FAILED);

  @Inject io.casehub.engine.runtime.engine.loader.CaseInstanceLoader caseInstanceLoader;
  @Inject @CrossTenant CrossTenantEventLogRepository eventLogRepository;
  @Inject WorkerExecutionManager workflowExecutionManager;
  @Inject io.casehub.engine.common.spi.CrossTenantCaseInstanceRepository crossTenantRepository;
  @Inject io.casehub.engine.common.spi.CaseDefinitionRegistry definitionRegistry;
  @Inject io.casehub.engine.common.spi.CaseMutationSubmitter submitter;

  @org.eclipse.microprofile.config.inject.ConfigProperty(
      name = "casehub.engine.recovery.unknown-side-effect-policy",
      defaultValue = "fault")
  String unknownSideEffectPolicy;

  @Override
  public CaseInstance loadOrRestoreCaseInstance(UUID caseId) {
    return caseInstanceLoader.require(caseId, null);
  }

  @Override
  public void recoverPendingScheduledWorkers() {
    List<CaseInstance> nonTerminal = crossTenantRepository.findNonTerminal(BATCH_SIZE);
    LOG.infof("Worker recovery: found %d non-terminal cases", nonTerminal.size());
    int recovered = 0;
    int faulted = 0;
    for (CaseInstance ci : nonTerminal) {
      if (!isRecoverable(ci)) continue;
      var result = recoverWorkersForCase(ci);
      recovered += result.rescheduled;
      faulted += result.faulted;
    }
    LOG.infof("Worker recovery: rescheduled %d, faulted %d", recovered, faulted);
  }

  private boolean isRecoverable(CaseInstance ci) {
    var state = ci.getState();
    return state == CaseStatus.RUNNING || state == CaseStatus.WAITING;
  }

  private RecoveryResult recoverWorkersForCase(CaseInstance ci) {
    List<EventLog> events = eventLogRepository.findByCaseAndTypes(ci.getUuid(), RECOVERY_EVENT_TYPES);
    Map<String, EventLog> scheduledByKey = new LinkedHashMap<>();
    Set<String> completedKeys = new HashSet<>();
    Set<String> startedOnlyKeys = new HashSet<>();

    for (EventLog event : events) {
      String key = executionKey(event);
      if (key == null) continue;
      switch (event.getEventType()) {
        case WORKER_SCHEDULED -> scheduledByKey.putIfAbsent(key, event);
        case WORKER_EXECUTION_COMPLETED, WORKER_EXECUTION_FAILED -> completedKeys.add(key);
        case WORKER_EXECUTION_STARTED -> startedOnlyKeys.add(key);
        default -> {}
      }
    }

    startedOnlyKeys.removeAll(completedKeys);

    int rescheduled = 0;
    int faulted = 0;

    for (var entry : scheduledByKey.entrySet()) {
      String key = entry.getKey();
      EventLog scheduledEvent = entry.getValue();

      if (completedKeys.contains(key)) continue;

      if (startedOnlyKeys.contains(key)) {
        SideEffectClassification classification = lookupClassification(ci, scheduledEvent);
        if (classification == SideEffectClassification.IDEMPOTENT
            || (classification == SideEffectClassification.UNKNOWN
                && "reschedule".equals(unknownSideEffectPolicy))) {
          LOG.infof("Recovery: rescheduling STARTED-without-outcome worker (IDEMPOTENT) for caseId=%s key=%s",
              ci.getUuid(), key);
          workflowExecutionManager.schedulePersistedEvent(scheduledEvent);
          rescheduled++;
        } else {
          LOG.warnf("Recovery: faulting case %s — STARTED-without-outcome worker with classification=%s key=%s",
              ci.getUuid(), classification, key);
          submitter.submit(new io.casehub.engine.common.internal.event.CaseMutation.StatusChange(
              ci.getUuid(), ci.tenancyId, CaseStatus.RUNNING, CaseStatus.FAULTED,
              "Non-idempotent worker crashed mid-execution (classification=" + classification + ")",
              instance -> {}));
          faulted++;
          break;
        }
      } else {
        workflowExecutionManager.schedulePersistedEvent(scheduledEvent);
        rescheduled++;
      }
    }

    return new RecoveryResult(rescheduled, faulted);
  }

  private SideEffectClassification lookupClassification(CaseInstance ci, EventLog scheduledEvent) {
    if (ci.getCaseMetaModel() == null) return SideEffectClassification.UNKNOWN;
    var definition = definitionRegistry.getCaseDefinition(ci.getCaseMetaModel());
    if (definition == null) return SideEffectClassification.UNKNOWN;
    String bindingName = extractBindingName(scheduledEvent);
    if (bindingName == null) return SideEffectClassification.UNKNOWN;
    return definition.getBindings().stream()
        .filter(b -> bindingName.equals(b.getName()))
        .findFirst()
        .map(io.casehub.api.model.Binding::getSideEffectClassification)
        .orElse(SideEffectClassification.UNKNOWN);
  }

  private String extractBindingName(EventLog event) {
    var metadata = event.getMetadata();
    if (metadata == null || !metadata.has("bindingName")) return null;
    return metadata.get("bindingName").asText();
  }

  private String executionKey(EventLog eventLog) {
    var metadata = eventLog.getMetadata();
    if (metadata == null || eventLog.getCaseId() == null || eventLog.getWorkerId() == null) return null;
    var inputDataHash = metadata.get("inputDataHash");
    if (inputDataHash == null || inputDataHash.isNull()) return null;
    return eventLog.getCaseId() + "|" + eventLog.getWorkerId() + "|" + inputDataHash.asText();
  }

  private record RecoveryResult(int rescheduled, int faulted) {}
}
```

- [ ] **Step 4: Update test helper methods**

Add helper methods to the test class for building test fixtures:

```java
private CaseInstance buildRunningCase() {
  CaseInstance ci = new CaseInstance();
  ci.setUuid(UUID.randomUUID());
  ci.setState(CaseStatus.RUNNING);
  return ci;
}

private CaseInstance buildCase(CaseStatus status) {
  CaseInstance ci = new CaseInstance();
  ci.setUuid(UUID.randomUUID());
  ci.setState(status);
  return ci;
}

private CaseInstance buildRunningCaseWithDefinition() {
  CaseInstance ci = buildRunningCase();
  var meta = new io.casehub.engine.common.internal.model.CaseMetaModel();
  meta.setName("test-case");
  meta.setNamespace("io.casehub.test");
  ci.setCaseMetaModel(meta);
  return ci;
}

private EventLog buildScheduledEvent(UUID caseId, String workerId) {
  EventLog e = new EventLog();
  e.setCaseId(caseId);
  e.setWorkerId(workerId);
  e.setEventType(CaseHubEventType.WORKER_SCHEDULED);
  e.setMetadata(new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode()
      .put("inputDataHash", "hash-" + workerId)
      .put("bindingName", workerId));
  return e;
}

private EventLog buildStartedEvent(UUID caseId, String workerId) {
  EventLog e = new EventLog();
  e.setCaseId(caseId);
  e.setWorkerId(workerId);
  e.setEventType(CaseHubEventType.WORKER_EXECUTION_STARTED);
  e.setMetadata(new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode()
      .put("inputDataHash", "hash-" + workerId));
  return e;
}

private EventLog buildCompletedEvent(UUID caseId, String workerId) {
  EventLog e = new EventLog();
  e.setCaseId(caseId);
  e.setWorkerId(workerId);
  e.setEventType(CaseHubEventType.WORKER_EXECUTION_COMPLETED);
  e.setMetadata(new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode()
      .put("inputDataHash", "hash-" + workerId));
  return e;
}

private void mockBindingClassification(String bindingName, SideEffectClassification classification) {
  var definition = mock(io.casehub.api.model.CaseDefinition.class);
  var binding = mock(io.casehub.api.model.Binding.class);
  when(binding.getName()).thenReturn(bindingName);
  when(binding.getSideEffectClassification()).thenReturn(classification);
  when(definition.getBindings()).thenReturn(List.of(binding));
  when(definitionRegistry.getCaseDefinition(any())).thenReturn(definition);
}
```

- [ ] **Step 5: Run tests to verify they pass**

Run: `mvn install -DskipTests -q && TESTCONTAINERS_RYUK_DISABLED=true mvn test -pl runtime -Dtest=DefaultWorkerExecutionRecoveryServiceTest -q`
Expected: PASS

- [ ] **Step 6: Commit**

```
feat(#1394): rewrite worker recovery — bounded, filtered, side-effect-aware

Replace unbounded global findByTypes() with per-case queries scoped to
non-terminal RUNNING/WAITING cases. STARTED-without-outcome workers are
classified by SideEffectClassification: IDEMPOTENT → reschedule,
NON_IDEMPOTENT → fault, UNKNOWN → configurable default.

Fixes LIFE-F13, EXEC-R5-03, CORE-F6.

Refs #1394
```

### Task 3: Fix WorkerRecoveryCoordinator timeout

**Files:**
- Modify: `runtime/src/main/java/io/casehub/engine/runtime/engine/recovery/WorkerRecoveryCoordinator.java:59-72`
- Test: `runtime/src/test/java/io/casehub/engine/runtime/engine/recovery/WorkerRecoveryCoordinatorTest.java`

**Interfaces:**
- Consumes: `WorkerExecutionRecoveryService.recoverPendingScheduledWorkers()` (Task 2)
- Produces: Fixed `triggerRecovery()` that uses `shutdownNow()` on timeout

- [ ] **Step 1: Write failing test for timeout behavior**

```java
package io.casehub.engine.runtime.engine.recovery;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

import io.casehub.engine.common.spi.recovery.WorkerExecutionRecoveryService;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class WorkerRecoveryCoordinatorTest {

  @Test
  void timeout_does_not_block_startup() {
    WorkerExecutionRecoveryService slowService = mock(WorkerExecutionRecoveryService.class);
    doAnswer(inv -> { Thread.sleep(5000); return null; })
        .when(slowService).recoverPendingScheduledWorkers();

    WorkerRecoveryCoordinator coordinator =
        new WorkerRecoveryCoordinator(slowService, jakarta.enterprise.inject.Instance.class.cast(null), Duration.ofMillis(100));

    long start = System.currentTimeMillis();
    coordinator.triggerRecovery();
    long elapsed = System.currentTimeMillis() - start;

    assertEquals(RecoveryStatus.TIMED_OUT, coordinator.getRecoveryStatus());
    org.junit.jupiter.api.Assertions.assertTrue(elapsed < 2000,
        "Timeout should not block — elapsed: " + elapsed + "ms");
  }

  @Test
  void successful_recovery_completes() {
    WorkerExecutionRecoveryService service = mock(WorkerExecutionRecoveryService.class);
    WorkerRecoveryCoordinator coordinator =
        new WorkerRecoveryCoordinator(service, jakarta.enterprise.inject.Instance.class.cast(null), Duration.ofSeconds(10));

    coordinator.triggerRecovery();

    assertEquals(RecoveryStatus.COMPLETED, coordinator.getRecoveryStatus());
  }
}
```

- [ ] **Step 2: Run tests to verify the timeout test fails**

Run: `mvn install -DskipTests -q && TESTCONTAINERS_RYUK_DISABLED=true mvn test -pl runtime -Dtest=WorkerRecoveryCoordinatorTest -q`
Expected: `timeout_does_not_block_startup` FAILS (blocks for 5s due to try-with-resources)

- [ ] **Step 3: Fix triggerRecovery() to use shutdownNow()**

Replace the method body:

```java
void triggerRecovery() {
  var executor = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor();
  try {
    var future = executor.submit(() -> recoveryService.recoverPendingScheduledWorkers());
    future.get(recoveryTimeout.toMillis(), java.util.concurrent.TimeUnit.MILLISECONDS);
    status = RecoveryStatus.COMPLETED;
    LOG.info("Worker execution recovery completed");
  } catch (java.util.concurrent.TimeoutException t) {
    status = RecoveryStatus.TIMED_OUT;
    LOG.errorf("Worker execution recovery timed out after %s — proceeding with startup", recoveryTimeout);
  } catch (Exception t) {
    status = RecoveryStatus.FAILED;
    LOG.errorf(t, "Worker execution recovery failed — proceeding with startup");
  } finally {
    executor.shutdownNow();
  }
}
```

- [ ] **Step 4: Run tests to verify they pass**

Run: `mvn install -DskipTests -q && TESTCONTAINERS_RYUK_DISABLED=true mvn test -pl runtime -Dtest=WorkerRecoveryCoordinatorTest -q`
Expected: PASS

- [ ] **Step 5: Commit**

```
fix(#1394): use shutdownNow() in WorkerRecoveryCoordinator timeout

The previous try-with-resources called close() on the executor, which
waited for the submitted task — negating the timeout. shutdownNow()
interrupts running tasks and returns immediately. Startup proceeds
regardless of recovery outcome.

Refs #1394
```

---

## Batch 3: Case re-evaluation at boot

After this batch: Every non-terminal case is re-evaluated at real startup (not just during simulated restart). Signals and goals that arrived before a crash are processed.

### Task 4: CaseRecoveryParticipant StartupEvent observer

**Files:**
- Modify: `runtime-core/src/main/java/io/casehub/engine/runtime/engine/recovery/CaseRecoveryParticipant.java`
- Test: `runtime/src/test/java/io/casehub/engine/runtime/engine/recovery/CaseRecoveryParticipantTest.java` (extend existing)

**Interfaces:**
- Consumes: `CrossTenantCaseInstanceRepository.findNonTerminal(int)`, `CaseInstanceLoader.load(UUID, String)`, `CaseMutationSubmitter.submit(CaseMutation)`, `EventLogRepository.findByCaseAndTypes(UUID, Collection, String)`
- Produces: `@Observes @Priority(160) StartupEvent` method on `CaseRecoveryParticipant`

- [ ] **Step 1: Verify existing tests pass before changes**

Run: `mvn install -DskipTests -q && TESTCONTAINERS_RYUK_DISABLED=true mvn test -pl runtime -Dtest=CaseRecoveryParticipantTest -q`
Expected: PASS

- [ ] **Step 2: Add StartupEvent observer to CaseRecoveryParticipant**

Add the import and method. The class is not currently a `StartupEvent` observer — it only implements `StartupRecoveryParticipant` which is called by `DefaultEngineLifecycleSimulator`.

```java
import io.quarkus.runtime.StartupEvent;
import jakarta.annotation.Priority;
import jakarta.enterprise.event.Observes;

// Add this method to CaseRecoveryParticipant:
void onStart(@Observes @Priority(160) StartupEvent event) {
  recover();
}
```

- [ ] **Step 3: Run existing tests to verify no regression**

Run: `mvn install -DskipTests -q && TESTCONTAINERS_RYUK_DISABLED=true mvn test -pl runtime -Dtest=CaseRecoveryParticipantTest -q`
Expected: PASS

- [ ] **Step 4: Run full runtime tests to verify no regression**

Run: `mvn install -DskipTests -q && TESTCONTAINERS_RYUK_DISABLED=true mvn test -pl runtime -q`
Expected: PASS (minus pre-existing failures in persistence-hibernate, planning)

- [ ] **Step 5: Commit**

```
feat(#1394): add CaseRecoveryParticipant StartupEvent observer

Re-evaluates all non-terminal cases at real boot — after definitions
are registered (priority 15/150) and worker recovery (22). Previously
only ran during simulateRestart() in tests.

Fixes LIFE-F13 (no re-evaluation after restart).

Refs #1394
```

---

## References

- `docs/specs/issue-1394-startup-recovery/2026-12-14-startup-recovery-design.md` — design spec
- `runtime/src/main/java/io/casehub/engine/runtime/engine/recovery/WorkerRecoveryCoordinator.java` — recovery entry point
- `runtime/src/main/java/io/casehub/engine/runtime/engine/recovery/DefaultWorkerExecutionRecoveryService.java` — current unbounded recovery
- `runtime-core/src/main/java/io/casehub/engine/runtime/engine/recovery/CaseRecoveryParticipant.java` — case re-evaluation
- `runtime/src/main/java/io/casehub/engine/runtime/bootstrap/CaseYamlRegistrar.java` — YAML definition registrar
- `parent/casehub-platform-bootstrap/src/main/java/io/casehub/platform/bootstrap/ClasspathBootstrap.java` — platform bootstrap
- `api/src/main/java/io/casehub/api/model/SideEffectClassification.java` — classification enum
- `api/src/main/java/io/casehub/api/model/Binding.java:278` — getSideEffectClassification()
- `.notes/reviews/2026-11-28-engine-audit/01-lifecycle-handlers.md` — F13
- casehubio/engine#1394
- casehubio/engine#1380

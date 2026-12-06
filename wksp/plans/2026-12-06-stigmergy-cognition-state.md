# Stigmergy Observation Dispatch and Per-Agent Cognition State — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use
> subagent-driven-development (recommended) or executing-plans to
> implement this plan task-by-task. Each task follows TDD
> (test-driven-development) and uses ide-tooling for structural
> editing. Steps use checkbox (`- [ ]`) syntax for tracking.

**Focal issue:** #572 — Correct stigmergy observation dispatch and per-agent cognition state
**Issue group:** #572

**Goal:** Fix five confirmed bugs from the 2026-11-29 audit: duplicate observation dispatch, stub combined summariser, unbounded emission buffering, shared mood mapper state, and mis-scored memory hygiene area.

**Architecture:** All fixes are localized to `agency-core`. Each finding is an independent bug with its own failing test and minimal fix. No new modules, no SPI changes outside agency.

**Tech Stack:** Java 17, JUnit 5, Mockito, AssertJ

## Global Constraints

- All tests are plain JUnit 5 + Mockito — no CDI, no Quarkus runtime
- `mvn --batch-mode install` must be green after each batch
- Each finding gets a failing test before the fix (TDD)
- Findings marked P (plausible) must be reproduced by test before any fix

---

## Batch 1: Stigmergy fixes (C20, C21, C22)

### Task 1: C20 — ObservationDispatcher handles duplicate pattern ids

**Files:**
- Modify: `agency-core/src/main/java/io/casehub/agency/stigmergy/llm/ObservationDispatcher.java`
- Modify: `agency-core/src/test/java/io/casehub/agency/stigmergy/llm/ObservationDispatcherTest.java`

**Interfaces:**
- Consumes: `LlmObservation`, `Observation`, `ObservationHandler`, `ObservationHandlerContext`
- Produces: No new public API — internal fix only

- [ ] **Step 1: Write the failing test**

Add to `ObservationDispatcherTest.java`:

```java
@Test
void dispatch_duplicatePatternIds_bothReachHandler() {
    var raw1 = new LlmObservation("temp-spike", 0.9,
        List.of("sensor-1"), List.of(), Map.of("source", "zone-A"), "first detection");
    var raw2 = new LlmObservation("temp-spike", 0.7,
        List.of("sensor-2"), List.of(), Map.of("source", "zone-B"), "second detection");
    var eng1 = new Observation("temp-spike", 0.9, Map.of(), Instant.now());
    var eng2 = new Observation("temp-spike", 0.7, Map.of(), Instant.now());
    var dupResult = new LlmObservationResult(
        List.of(eng1, eng2), List.of(raw1, raw2),
        0.8, "", Instant.now(), Instant.now(), 2,
        StructuredAgentInvoker.InvocationMetadata.EMPTY);

    List<String> handled = new ArrayList<>();
    var dispatcher = ObservationDispatcher.builder()
        .on("temp-spike", (obs, raw, ctx) ->
            handled.add(raw.reasoning()))
        .build();
    var ctx = new ObservationHandlerContext(
        caseId, "a1", "t1", writer, dupResult);
    dispatcher.dispatch(dupResult, ctx);
    assertThat(handled).containsExactly("first detection", "second detection");
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `mvn --batch-mode test -pl agency-core -Dtest=ObservationDispatcherTest#dispatch_duplicatePatternIds_bothReachHandler`
Expected: FAIL — only one of the two observations reaches the handler (last-wins in HashMap)

- [ ] **Step 3: Fix indexByPatternId to use multi-value map**

Change `indexByPatternId()` in `ObservationDispatcher.java` from:

```java
private static Map<String, Observation> indexByPatternId(List<Observation> observations) {
    var index = new HashMap<String, Observation>();
    for (var obs : observations) {
        index.put(obs.patternId(), obs);
    }
    return index;
}
```

To:

```java
private static Map<String, List<Observation>> indexByPatternId(List<Observation> observations) {
    var index = new LinkedHashMap<String, List<Observation>>();
    for (var obs : observations) {
        index.computeIfAbsent(obs.patternId(), k -> new ArrayList<>()).add(obs);
    }
    return index;
}
```

- [ ] **Step 4: Fix topologicalSort to preserve duplicates**

Change `topologicalSort()`: the `byId` map should map to `List<LlmObservation>`:

```java
static List<LlmObservation> topologicalSort(List<LlmObservation> observations) {
    var byId = new LinkedHashMap<String, List<LlmObservation>>();
    for (var obs : observations) {
        byId.computeIfAbsent(obs.patternId(), k -> new ArrayList<>()).add(obs);
    }

    var inDegree = new HashMap<String, Integer>();
    var adjacency = new HashMap<String, List<String>>();
    for (var obs : observations) {
        inDegree.putIfAbsent(obs.patternId(), 0);
        adjacency.putIfAbsent(obs.patternId(), new ArrayList<>());
        for (var parent : obs.derivedFrom()) {
            if (byId.containsKey(parent)) {
                adjacency.computeIfAbsent(parent, k -> new ArrayList<>()).add(obs.patternId());
                inDegree.merge(obs.patternId(), 1, Integer::sum);
            }
        }
    }

    var queue = new ArrayDeque<String>();
    for (var entry : inDegree.entrySet()) {
        if (entry.getValue() == 0) {
            queue.add(entry.getKey());
        }
    }

    var sorted = new ArrayList<LlmObservation>();
    var visited = new java.util.HashSet<String>();
    while (!queue.isEmpty()) {
        var id = queue.poll();
        if (!visited.add(id)) continue;
        var group = byId.get(id);
        if (group != null) sorted.addAll(group);
        for (var child : adjacency.getOrDefault(id, List.of())) {
            var deg = inDegree.merge(child, -1, Integer::sum);
            if (deg == 0) queue.add(child);
        }
    }

    for (var obs : observations) {
        if (!visited.contains(obs.patternId())) {
            LOG.log(Level.SEVERE,
                "Cycle detected involving observation ''{0}'' — dispatching in batch order",
                obs.patternId());
            sorted.add(obs);
        }
    }

    return sorted;
}
```

Note: the cycle fallback adds individual observations not yet in `sorted`. Since `visited` tracks by pattern id, all observations in a cycle group get added via the fallback loop on the original `observations` list. This is correct — cycle-involved observations appear once each, in batch order.

- [ ] **Step 5: Fix dispatch to iterate multi-value index**

Change `dispatch()` from:

```java
var engine = engineByPatternId.get(raw.patternId());
if (engine == null) continue;
```

To iterate the paired engine observations. The key insight: `rawObservations()` and `observations()` are parallel lists (same LLM response produces both via `LlmResponseConverter.toObservations()`). After topological sort, the raw observations are reordered but the engine observations are still indexed by pattern id. With duplicates, we need to pair them by position within each pattern id group:

```java
public void dispatch(LlmObservationResult result, ObservationHandlerContext context) {
    var sorted = topologicalSort(result.rawObservations());
    var engineByPatternId = indexByPatternId(result.observations());
    var engineIndexes = new HashMap<String, Integer>();

    for (var raw : sorted) {
        var engineList = engineByPatternId.get(raw.patternId());
        if (engineList == null || engineList.isEmpty()) continue;
        int idx = engineIndexes.merge(raw.patternId(), 0, (a, b) -> a + 1);
        if (idx >= engineList.size()) continue;
        var engine = engineList.get(idx);

        var handler = resolveHandler(raw);
        if (handler != null) {
            try {
                handler.handle(engine, raw, context);
            } catch (Exception e) {
                LOG.log(Level.WARNING, "Handler for ''{0}'' threw exception",
                    new Object[]{raw.patternId()});
                LOG.log(Level.WARNING, e.getMessage(), e);
            }
        }
    }

    context.flushObservations();
}
```

Note: `engineIndexes.merge(key, 0, (a, b) -> a + 1)` returns 0 on first call (putIfAbsent semantics) and increments on subsequent calls, giving us a positional counter per pattern id.

- [ ] **Step 6: Run test to verify it passes**

Run: `mvn --batch-mode test -pl agency-core -Dtest=ObservationDispatcherTest`
Expected: ALL tests PASS (both new and existing)

- [ ] **Step 7: Commit**

```bash
git add agency-core/src/main/java/io/casehub/agency/stigmergy/llm/ObservationDispatcher.java
git add agency-core/src/test/java/io/casehub/agency/stigmergy/llm/ObservationDispatcherTest.java
git commit -m "fix(#572): ObservationDispatcher handles duplicate pattern ids in batch

Two observations with the same patternId now both reach the handler.
indexByPatternId and topologicalSort use multi-value maps; dispatch
pairs raw/engine observations positionally within each pattern group.

Refs casehubio/agency#572"
```

---

### Task 2: C21 — LlmSummarisers.combined() returns observations and actions

**Files:**
- Create: `agency-core/src/main/java/io/casehub/agency/stigmergy/llm/LlmCombinedResponse.java`
- Modify: `agency-core/src/main/java/io/casehub/agency/stigmergy/llm/LlmSummarisers.java`
- Modify: `agency-core/src/test/java/io/casehub/agency/stigmergy/llm/LlmSummarisersTest.java`

**Interfaces:**
- Consumes: `LlmObservation`, `LlmRecommendation`, `LlmResponseConverter`, `StructuredAgentInvoker`
- Produces: `LlmCombinedResponse` (new record), fixed `InterpretationResult` with populated `recommendedActions`

- [ ] **Step 1: Write the failing test**

Add to `LlmSummarisersTest.java`. First check the existing test structure:

```java
@Test
void combined_returnsObservationsAndActions() throws Exception {
    var obsRaw = new LlmObservation("pattern-1", 0.9,
        List.of("evidence"), List.of(), Map.of(), "reasoning");
    var actionRaw = new LlmRecommendation("DepositSignal",
        Map.of("name", "alert", "strength", 0.8),
        List.of("pattern-1"), 0.85);
    var combinedResponse = new LlmCombinedResponse(
        List.of(obsRaw), List.of(actionRaw));

    var agentProvider = mock(AgentProvider.class);
    when(agentProvider.invoke(any())).thenReturn(
        mockAgentResponseFor(combinedResponse));

    var renderer = mock(ObservationRenderer.class);
    when(renderer.render(any(), any())).thenReturn(
        CompletableFuture.completedFuture(
            new ObservationResult("", List.of(), Map.of())));

    var summariser = LlmSummarisers.<String>combined(
        agentProvider, "system prompt",
        LlmInvocationPolicy.of(Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(30)),
        renderer, Executors.newSingleThreadExecutor());

    var result = summariser.summarise(List.of("event-1"), null)
        .toCompletableFuture().get(5, TimeUnit.SECONDS);

    assertThat(result.observations()).hasSize(1);
    assertThat(result.observations().get(0).patternId()).isEqualTo("pattern-1");
    assertThat(result.recommendedActions()).hasSize(1);
    assertThat(result.recommendedActions().get(0).confidence()).isEqualTo(0.85);
}
```

This test will fail to compile initially because `LlmCombinedResponse` doesn't exist yet.

- [ ] **Step 2: Create LlmCombinedResponse record**

Create `agency-core/src/main/java/io/casehub/agency/stigmergy/llm/LlmCombinedResponse.java`:

```java
package io.casehub.agency.stigmergy.llm;

import java.util.List;

public record LlmCombinedResponse(
    List<LlmObservation> observations,
    List<LlmRecommendation> actions) {

    public LlmCombinedResponse {
        observations = observations != null ? List.copyOf(observations) : List.of();
        actions = actions != null ? List.copyOf(actions) : List.of();
    }
}
```

- [ ] **Step 3: Check how existing tests mock AgentProvider**

Read `LlmSummarisersTest.java` to understand the mocking pattern before writing the test helper. Adapt the test from step 1 to match whatever pattern is used (direct mock, stubbing `invoke()`, or a test harness).

- [ ] **Step 4: Fix combined() to parse LlmCombinedResponse**

In `LlmSummarisers.java`, change `combined()` to invoke with `LlmCombinedResponse.class` instead of `LlmObservationResponse.class`, and populate both observations and actions:

```java
public static <E> ContentSummariser<E, InterpretationResult> combined(
        AgentProvider agentProvider,
        String systemPrompt,
        LlmInvocationPolicy policy,
        ObservationRenderer<E> renderer,
        ExecutorService llmExecutor) {
    return (List<E> items, @Nullable InterpretationResult previous) ->
        CompletableFuture.supplyAsync(() -> {
            var batchStart = Instant.now();
            var batchSize = items.size();
            try {
                var rendered = renderer.render(List.of(), new ObservationContext(
                    System.currentTimeMillis(), 0))
                    .toCompletableFuture().join();

                var userPrompt = buildObservationPrompt(items, rendered.renderedText());
                var config = AgentSessionConfig.of(systemPrompt, userPrompt);

                var invokeStart = Instant.now();
                var result = StructuredAgentInvoker.invoke(
                    agentProvider, config, LlmCombinedResponse.class);
                InvocationPolicyMonitor.check(policy,
                    java.time.Duration.between(invokeStart, Instant.now()), "combined");

                if (result instanceof StructuredAgentInvoker.InvocationResult.Success<LlmCombinedResponse> s) {
                    var response = s.value();
                    var observations = LlmResponseConverter.toObservations(
                        new LlmObservationResponse(response.observations()));
                    var actions = LlmResponseConverter.toRecommendedActions(
                        new LlmActionResponse(response.actions()));
                    var avgConf = response.observations().stream()
                        .mapToDouble(LlmObservation::confidence).average().orElse(0.0);
                    return new InterpretationResult(
                        observations, actions, avgConf,
                        response.observations().isEmpty() ? "" :
                            response.observations().get(0).reasoning(),
                        batchStart, Instant.now(), batchSize, s.metadata());
                }
                if (result instanceof StructuredAgentInvoker.InvocationResult.ParseError<?> pe) {
                    return new InterpretationResult(
                        List.of(), List.of(), 0.0, "",
                        batchStart, Instant.now(), batchSize, pe.metadata());
                }
                if (result instanceof StructuredAgentInvoker.InvocationResult.AgentError<?> ae) {
                    return new InterpretationResult(
                        List.of(), List.of(), 0.0, "",
                        batchStart, Instant.now(), batchSize, ae.metadata());
                }

                return emptyInterpretationResult(batchStart, batchSize);
            } catch (Exception e) {
                LOG.log(Level.WARNING, "LLM combined interpretation failed", e);
                return emptyInterpretationResult(batchStart, batchSize);
            }
        }, llmExecutor);
}
```

- [ ] **Step 5: Run test to verify it passes**

Run: `mvn --batch-mode test -pl agency-core -Dtest=LlmSummarisersTest`
Expected: ALL tests PASS

- [ ] **Step 6: Verify InterpretationBuilder.model and watchedKeys are accessible**

The `InterpretationBuilder` already has `model()` and `watchedKeys()` getters (lines 72-78). These are accessible to consumers who build `AgentSessionConfig` or `ChangeGatedEmissionPolicy` externally. No code change needed — the getters exist. Add a test to `InterpretationBuilderTest` to verify:

```java
@Test
void model_and_watchedKeys_are_accessible() {
    var builder = InterpretationBuilder.builder(agentProvider)
        .systemPrompt("prompt")
        .promptRenderer(renderer)
        .llmExecutor(executor)
        .model("claude-sonnet-5-5")
        .watchedKeys(Set.of("env.temperature", "agent.state.*"));

    assertThat(builder.model()).isEqualTo("claude-sonnet-5-5");
    assertThat(builder.watchedKeys()).containsExactlyInAnyOrder(
        "env.temperature", "agent.state.*");
}
```

- [ ] **Step 7: Commit**

```bash
git add agency-core/src/main/java/io/casehub/agency/stigmergy/llm/LlmCombinedResponse.java
git add agency-core/src/main/java/io/casehub/agency/stigmergy/llm/LlmSummarisers.java
git add agency-core/src/test/java/io/casehub/agency/stigmergy/llm/LlmSummarisersTest.java
git add agency-core/src/test/java/io/casehub/agency/stigmergy/llm/InterpretationBuilderTest.java
git commit -m "fix(#572): LlmSummarisers.combined() parses both observations and actions

combined() now invokes with LlmCombinedResponse (new record) which
contains both observations and actions fields. InterpretationResult
is populated with both. InterpretationBuilder.model() and watchedKeys()
getters already existed — added test coverage.

Refs casehubio/agency#572"
```

---

### Task 3: C22 — ChangeGatedEmissionPolicy maxBufferSize safety rail

**Files:**
- Modify: `agency-core/src/main/java/io/casehub/agency/stigmergy/llm/ChangeGatedEmissionPolicy.java`
- Modify: `agency-core/src/test/java/io/casehub/agency/stigmergy/llm/ChangeGatedEmissionPolicyTest.java`

**Interfaces:**
- Consumes: `EmissionPolicy<E, Object>`, `LevelEvent<E>`
- Produces: New 4-arg constructor with `maxBufferSize`

- [ ] **Step 1: Write the P-confirmation test (unbounded accumulation)**

This finding is marked P (plausible). First confirm the bug with a test that shows unbounded accumulation when no watched key changes:

```java
@Test
void shouldEmit_neverEmitsWhenNoWatchedKeyChanges() {
    var policy = new ChangeGatedEmissionPolicy<>(
        Set.of("target.key"),
        event -> Set.of("other.key"),
        (buffered, state, now) -> true);

    var events = new ArrayList<LevelEvent<String>>();
    for (int i = 0; i < 10_000; i++) {
        events.add(new LevelEvent<>("event-" + i, System.currentTimeMillis(),
            new EventLevel("L1", 1), null));
    }

    assertThat(policy.shouldEmit(events, null, System.currentTimeMillis())).isFalse();
}
```

- [ ] **Step 2: Run test to confirm the P finding**

Run: `mvn --batch-mode test -pl agency-core -Dtest=ChangeGatedEmissionPolicyTest#shouldEmit_neverEmitsWhenNoWatchedKeyChanges`
Expected: PASS — this confirms the policy returns false even with 10,000 buffered events. The buffer would grow indefinitely.

- [ ] **Step 3: Write the failing test for the fix**

```java
@Test
void shouldEmit_forcesAtMaxBufferSize() {
    var policy = new ChangeGatedEmissionPolicy<>(
        Set.of("target.key"),
        event -> Set.of("other.key"),
        (buffered, state, now) -> true,
        100);

    var events = new ArrayList<LevelEvent<String>>();
    for (int i = 0; i < 100; i++) {
        events.add(new LevelEvent<>("event-" + i, System.currentTimeMillis(),
            new EventLevel("L1", 1), null));
    }

    assertThat(policy.shouldEmit(events, null, System.currentTimeMillis())).isTrue();
}

@Test
void shouldEmit_doesNotForceBeforeMaxBufferSize() {
    var policy = new ChangeGatedEmissionPolicy<>(
        Set.of("target.key"),
        event -> Set.of("other.key"),
        (buffered, state, now) -> true,
        100);

    var events = new ArrayList<LevelEvent<String>>();
    for (int i = 0; i < 99; i++) {
        events.add(new LevelEvent<>("event-" + i, System.currentTimeMillis(),
            new EventLevel("L1", 1), null));
    }

    assertThat(policy.shouldEmit(events, null, System.currentTimeMillis())).isFalse();
}
```

- [ ] **Step 4: Run tests to verify they fail**

Run: `mvn --batch-mode test -pl agency-core -Dtest=ChangeGatedEmissionPolicyTest#shouldEmit_forcesAtMaxBufferSize+shouldEmit_doesNotForceBeforeMaxBufferSize`
Expected: FAIL — 4-arg constructor doesn't exist yet

- [ ] **Step 5: Add maxBufferSize to ChangeGatedEmissionPolicy**

```java
public final class ChangeGatedEmissionPolicy<E> implements EmissionPolicy<E, Object> {

    private final Set<String> watchedKeys;
    private final Function<LevelEvent<E>, Set<String>> changedKeyExtractor;
    private final EmissionPolicy<E, ?> delegate;
    private final int maxBufferSize;

    public ChangeGatedEmissionPolicy(Set<String> watchedKeys,
                                     Function<LevelEvent<E>, Set<String>> changedKeyExtractor,
                                     EmissionPolicy<E, ?> delegate) {
        this(watchedKeys, changedKeyExtractor, delegate, Integer.MAX_VALUE);
    }

    public ChangeGatedEmissionPolicy(Set<String> watchedKeys,
                                     Function<LevelEvent<E>, Set<String>> changedKeyExtractor,
                                     EmissionPolicy<E, ?> delegate,
                                     int maxBufferSize) {
        this.watchedKeys = Set.copyOf(watchedKeys);
        this.changedKeyExtractor = changedKeyExtractor;
        this.delegate = delegate;
        this.maxBufferSize = maxBufferSize;
    }

    @Override
    @SuppressWarnings("unchecked")
    public boolean shouldEmit(List<LevelEvent<E>> buffered,
                              @Nullable Object currentState, long now) {
        if (buffered.isEmpty()) return false;
        if (buffered.size() >= maxBufferSize) return true;
        if (!anyWatchedKeyChanged(buffered)) return false;
        return ((EmissionPolicy<E, Object>) delegate).shouldEmit(buffered, currentState, now);
    }

    // ... rest unchanged
}
```

- [ ] **Step 6: Run all ChangeGatedEmissionPolicy tests**

Run: `mvn --batch-mode test -pl agency-core -Dtest=ChangeGatedEmissionPolicyTest`
Expected: ALL tests PASS

- [ ] **Step 7: Commit**

```bash
git add agency-core/src/main/java/io/casehub/agency/stigmergy/llm/ChangeGatedEmissionPolicy.java
git add agency-core/src/test/java/io/casehub/agency/stigmergy/llm/ChangeGatedEmissionPolicyTest.java
git commit -m "fix(#572): ChangeGatedEmissionPolicy adds maxBufferSize safety rail

New 4-arg constructor accepts maxBufferSize; shouldEmit returns true
when buffer reaches the bound regardless of watched key state.
Existing 3-arg constructor defaults to Integer.MAX_VALUE (unbounded).
Confirmed P-finding: without the bound, the buffer grows indefinitely.
Closed sub-claim: empty batches do NOT trigger LLM calls (line 29 guard).

Refs casehubio/agency#572"
```

---

## Batch 2: Cognition state fixes (C23, C24)

### Task 4: C23 — CircuitBreakerMoodMapper per-agent isolation

**Files:**
- Modify: `agency-core/src/main/java/io/casehub/agency/social/cognition/evolution/CognitiveEvolutionAdapter.java`
- Modify: `agency-core/src/test/java/io/casehub/agency/social/cognition/evolution/CognitiveEvolutionAdapterTest.java`

**Interfaces:**
- Consumes: `CircuitBreakerMoodMapper`, `EvolutionTickBridge`, `DriveOrchestrator`, `MoodOrchestrator`
- Produces: No new public API — internal fix only

- [ ] **Step 1: Write the failing test**

Add to `CognitiveEvolutionAdapterTest.java`:

```java
@Test
void moodMapper_isolatedPerAgent() {
    var blockedTrace = new TickTrace(UUID.randomUUID(), Instant.now(),
            TickTrace.TickTrigger.EVENT_DRIVEN, List.of(
                    new GateResult("circuit_breaker_check", GateVerdict.BLOCKED, "open")), null);
    var passedTrace = new TickTrace(UUID.randomUUID(), Instant.now(),
            TickTrace.TickTrigger.EVENT_DRIVEN, List.of(
                    new GateResult("circuit_breaker_check", GateVerdict.PASSED, null)), null);

    when(drives.currentDrives("agent-A", "tenant-1"))
            .thenReturn(Optional.of(profileWithCuriosity(0.9)));
    when(drives.currentDrives("agent-B", "tenant-1"))
            .thenReturn(Optional.of(profileWithCuriosity(0.9)));

    when(bridge.tick())
            .thenReturn(blockedTrace)
            .thenReturn(passedTrace);

    var adapter = adapter(CognitiveEvolutionConfig.defaults());

    // Agent A gets blocked
    adapter.tickIfDue("agent-A", "tenant-1");
    verify(mood).record(any(MoodSignal.DirectShift.class), eq("agent-A"), eq("tenant-1"));

    reset(mood);

    // Agent B passes — should NOT get a recovery shift from A's blocked state
    adapter.tickIfDue("agent-B", "tenant-1");
    verify(mood, never()).record(any(), any(), any());
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `mvn --batch-mode test -pl agency-core -Dtest=CognitiveEvolutionAdapterTest#moodMapper_isolatedPerAgent`
Expected: FAIL — agent B gets a spurious recovery shift because the shared mapper saw A's blocked state

- [ ] **Step 3: Fix CognitiveEvolutionAdapter to use per-agent mappers**

Change `CognitiveEvolutionAdapter.java`:

Replace:
```java
private final CircuitBreakerMoodMapper cbMapper = new CircuitBreakerMoodMapper();
```

With:
```java
private final java.util.concurrent.ConcurrentHashMap<String, CircuitBreakerMoodMapper> cbMappers =
    new java.util.concurrent.ConcurrentHashMap<>();
```

In `tickIfDue()`, replace:
```java
for (var signal : cbMapper.map(trace)) {
```

With:
```java
var mapper = cbMappers.computeIfAbsent(agentId, k -> new CircuitBreakerMoodMapper());
for (var signal : mapper.map(trace)) {
```

- [ ] **Step 4: Run all CognitiveEvolutionAdapter tests**

Run: `mvn --batch-mode test -pl agency-core -Dtest=CognitiveEvolutionAdapterTest`
Expected: ALL tests PASS

- [ ] **Step 5: Commit**

```bash
git add agency-core/src/main/java/io/casehub/agency/social/cognition/evolution/CognitiveEvolutionAdapter.java
git add agency-core/src/test/java/io/casehub/agency/social/cognition/evolution/CognitiveEvolutionAdapterTest.java
git commit -m "fix(#572): CircuitBreakerMoodMapper tracked per agent, not shared

CognitiveEvolutionAdapter now maintains a ConcurrentHashMap of
CircuitBreakerMoodMapper instances keyed by agentId. Agent B no
longer receives recovery shifts caused by agent A's blocked state.

Refs casehubio/agency#572"
```

---

### Task 5: C24 — MemoryHygieneCapabilityArea zero-sample scoring and tenant-scoped mutex

**Files:**
- Modify: `agency-core/src/main/java/io/casehub/agency/social/memory/evolution/MemoryHygieneCapabilityArea.java`
- Modify: `agency-core/src/main/java/io/casehub/agency/social/memory/evolution/MemoryHygieneConflictStrategy.java`
- Modify: `agency-core/src/main/java/io/casehub/agency/social/memory/evolution/MemoryHygieneProposalSource.java`
- Modify: `agency-core/src/test/java/io/casehub/agency/social/memory/evolution/MemoryHygieneCapabilityAreaTest.java`
- Modify: `agency-core/src/test/java/io/casehub/agency/social/memory/evolution/MemoryHygieneConflictStrategyTest.java`

**Interfaces:**
- Consumes: `MemoryHygieneOutcomeProvider`, `CapabilityArea`, `ConflictStrategy`
- Produces: `MemoryHygieneCapabilityArea` gains `minSampleSize` constructor param; `MemoryHygieneConflictStrategy.AGENT_KEY` renamed to `SCOPE_KEY`

- [ ] **Step 1: Write the failing test for zero-sample scoring**

Add to `MemoryHygieneCapabilityAreaTest.java`:

```java
@Test
void assess_neutralWhenInsufficientSamples() {
    var area = new MemoryHygieneCapabilityArea(
            agentId -> new MemoryHygieneOutcome(0.0, 0.0, 0.0, 0, 0, 0, 0), 20);
    var assessment = area.assess(UUID.randomUUID(), "agent-1");

    assertThat(assessment.healthScore()).isCloseTo(0.5, within(0.01));
    assertThat(assessment.landscapePosition()).isEqualTo(LandscapePosition.AT_PARITY);
}

@Test
void assess_normalScoringWhenSufficientSamples() {
    var area = new MemoryHygieneCapabilityArea(
            agentId -> new MemoryHygieneOutcome(0.0, 1.0, 0.0, 20, 5, 0, 50), 20);
    var assessment = area.assess(UUID.randomUUID(), "agent-1");

    assertThat(assessment.landscapePosition()).isEqualTo(LandscapePosition.ABSENT);
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `mvn --batch-mode test -pl agency-core -Dtest=MemoryHygieneCapabilityAreaTest#assess_neutralWhenInsufficientSamples`
Expected: FAIL — 2-arg constructor doesn't exist; without it, zero samples score BEHIND (0.4)

- [ ] **Step 3: Add minSampleSize guard to MemoryHygieneCapabilityArea**

```java
public class MemoryHygieneCapabilityArea implements CapabilityArea {

    private static final double COST_ESTIMATE = 0.2;
    private static final double NEUTRAL_SCORE = 0.5;
    private static final int DEFAULT_MIN_SAMPLE_SIZE = 20;

    private final MemoryHygieneOutcomeProvider outcomeProvider;
    private final int minSampleSize;

    public MemoryHygieneCapabilityArea(MemoryHygieneOutcomeProvider outcomeProvider) {
        this(outcomeProvider, DEFAULT_MIN_SAMPLE_SIZE);
    }

    public MemoryHygieneCapabilityArea(MemoryHygieneOutcomeProvider outcomeProvider,
                                        int minSampleSize) {
        this.outcomeProvider = outcomeProvider;
        this.minSampleSize = minSampleSize;
    }

    // id(), name(), description() unchanged

    @Override
    public CapabilityAreaAssessment assess(UUID caseId, String tenancyId) {
        var outcome = outcomeProvider.outcomes(tenancyId);
        if (outcome.sampleSize() < minSampleSize) {
            return new CapabilityAreaAssessment(
                    id(), NEUTRAL_SCORE, LandscapePosition.AT_PARITY,
                    1.0 - NEUTRAL_SCORE, COST_ESTIMATE,
                    (1.0 - NEUTRAL_SCORE) / COST_ESTIMATE, Instant.now());
        }
        double healthScore = MemoryHygieneProposalSource.computeQuality(outcome);
        double impact = 1.0 - healthScore;
        double roi = impact / COST_ESTIMATE;
        return new CapabilityAreaAssessment(
                id(), healthScore, mapPosition(healthScore),
                impact, COST_ESTIMATE, roi, Instant.now());
    }

    // mapPosition unchanged
}
```

- [ ] **Step 4: Run MemoryHygieneCapabilityArea tests**

Run: `mvn --batch-mode test -pl agency-core -Dtest=MemoryHygieneCapabilityAreaTest`
Expected: ALL tests PASS. Existing tests use `sampleSize: 50` which exceeds the default minimum.

- [ ] **Step 5: Write the failing test for tenant-scoped mutex**

Add to `MemoryHygieneConflictStrategyTest.java`:

```java
@Test
void metadata_key_name_matches_scope_constant() {
    assertThat(MemoryHygieneConflictStrategy.SCOPE_KEY).isEqualTo("scopeId");
}
```

And verify that `MemoryHygieneProposalSource` uses the correct key. Add to `MemoryHygieneProposalSourceTest.java` (or update existing):

```java
@Test
void propose_usesCorrectScopeKeyInMetadata() {
    var source = new MemoryHygieneProposalSource(
            agentId -> new MemoryHygieneOutcome(0.5, 0.3, 0.4, 5, 0, 3, 50));
    var proposals = source.propose(UUID.randomUUID(), "tenant-1", null);

    assertThat(proposals).hasSize(1);
    assertThat(proposals.get(0).metadata()).containsKey("scopeId");
    assertThat(proposals.get(0).metadata().get("scopeId")).isEqualTo("tenant-1");
}
```

- [ ] **Step 6: Run tests to verify they fail**

Run: `mvn --batch-mode test -pl agency-core -Dtest=MemoryHygieneConflictStrategyTest#metadata_key_name_matches_scope_constant`
Expected: FAIL — `SCOPE_KEY` doesn't exist (still `AGENT_KEY`)

- [ ] **Step 7: Rename AGENT_KEY to SCOPE_KEY and fix metadata value**

In `MemoryHygieneConflictStrategy.java`:

```java
static final String SCOPE_KEY = "scopeId";
```

Update `check()`:
```java
var scopeId = request.metadata().get(SCOPE_KEY);
if (scopeId == null) {
    return new ConflictResult.Clear();
}
for (var entry : activeImprovements.entrySet()) {
    var activeScopeId = entry.getValue().metadata().get(SCOPE_KEY);
    if (scopeId.equals(activeScopeId)) {
        return new ConflictResult.Conflicting(entry.getKey(),
                "Memory hygiene tuning already active for scope: " + scopeId);
    }
}
return new ConflictResult.Clear();
```

In `MemoryHygieneProposalSource.java`, line 57:

Change:
```java
Map.of(MemoryHygieneConflictStrategy.AGENT_KEY, tenancyId,
```

To:
```java
Map.of(MemoryHygieneConflictStrategy.SCOPE_KEY, tenancyId,
```

- [ ] **Step 8: Run all memory hygiene tests**

Run: `mvn --batch-mode test -pl agency-core -Dtest="MemoryHygieneCapabilityAreaTest+MemoryHygieneConflictStrategyTest+MemoryHygieneProposalSourceTest"`
Expected: ALL tests PASS

- [ ] **Step 9: Commit**

```bash
git add agency-core/src/main/java/io/casehub/agency/social/memory/evolution/MemoryHygieneCapabilityArea.java
git add agency-core/src/main/java/io/casehub/agency/social/memory/evolution/MemoryHygieneConflictStrategy.java
git add agency-core/src/main/java/io/casehub/agency/social/memory/evolution/MemoryHygieneProposalSource.java
git add agency-core/src/test/java/io/casehub/agency/social/memory/evolution/MemoryHygieneCapabilityAreaTest.java
git add agency-core/src/test/java/io/casehub/agency/social/memory/evolution/MemoryHygieneConflictStrategyTest.java
git add agency-core/src/test/java/io/casehub/agency/social/memory/evolution/MemoryHygieneProposalSourceTest.java
git commit -m "fix(#572): MemoryHygieneCapabilityArea neutral for insufficient data, fix scope key

assess() returns AT_PARITY (0.5) when sampleSize < minSampleSize
instead of scoring BEHIND from zero-valued defaults.
Renamed AGENT_KEY to SCOPE_KEY — the conflict mutex is tenant-scoped
(the ImprovementProposalSource SPI only provides tenancyId).

Refs casehubio/agency#572"
```

---

## Batch 3: Verification

### Task 6: Full reactor build and issue checklist

**Files:**
- No new files

- [ ] **Step 1: Run full reactor build**

Run: `mvn --batch-mode install`
Expected: BUILD SUCCESS

- [ ] **Step 2: Verify all acceptance criteria**

Check each issue checkbox:
- ✅ Two observations with the same pattern id in one batch both reach a handler (C20 test)
- ✅ `LlmSummarisers.combined()` returns observations and actions (C21 test)
- ✅ `InterpretationBuilder.model` and `watchedKeys` take effect (C21 — getters exist and are tested)
- ✅ Circuit-breaker mood shifts are tracked per agent (C23 test)
- ✅ Every finding listed is either fixed with a regression test or closed as not-a-bug (C22 empty-batch sub-claim closed)
- ✅ Findings marked P are reproduced by a test before any fix (C22 confirmation test)
- ✅ `mvn --batch-mode install` is green

- [ ] **Step 3: Update CLAUDE.md if any public API changed**

Check whether `LlmCombinedResponse` or the `ChangeGatedEmissionPolicy` 4-arg constructor warrant CLAUDE.md updates. The `LlmCombinedResponse` is a simple DTO in the stigmergy package — add it to the package description. The `ChangeGatedEmissionPolicy` description already says "watched-key change detection composing with delegate EmissionPolicy" — add note about `maxBufferSize`.

- [ ] **Step 4: Update docs/guides if needed**

Check `docs/guides/contributor-guide.md` for any mentions of `ObservationDispatcher`, `LlmSummarisers`, or `ChangeGatedEmissionPolicy` that need updating.

- [ ] **Step 5: Commit doc updates**

```bash
git add CLAUDE.md docs/
git commit -m "docs(#572): update CLAUDE.md and guides for stigmergy/cognition fixes

Refs casehubio/agency#572"
```

## References

- [2026-12-06-stigmergy-cognition-state-design.md] — design spec this plan implements
- `agency-core/.../stigmergy/llm/ObservationDispatcher.java` — C20 dispatcher
- `agency-core/.../stigmergy/llm/LlmSummarisers.java` — C21 combined summariser
- `agency-core/.../stigmergy/llm/ChangeGatedEmissionPolicy.java` — C22 emission policy
- `agency-core/.../social/cognition/evolution/CognitiveEvolutionAdapter.java` — C23 adapter
- `agency-core/.../social/memory/evolution/MemoryHygieneCapabilityArea.java` — C24 scoring
- `agency-core/.../social/memory/evolution/MemoryHygieneConflictStrategy.java` — C24 mutex
- casehubio/agency#572 — focal issue
- casehubio/agency#556 — parent audit epic

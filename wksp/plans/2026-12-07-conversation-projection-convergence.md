# Conversation Projection, Turn-Taking and Convergence — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use
> subagent-driven-development (recommended) or executing-plans to
> implement this plan task-by-task. Each task follows TDD
> (test-driven-development) and uses ide-tooling for structural
> editing. Steps use checkbox (`- [ ]`) syntax for tracking.

**Focal issue:** #568 — Correct conversation projection, turn-taking and convergence
**Issue group:** #568

**Goal:** Fix nine confirmed bugs across conversation projection, orchestration, convergence detection, common ground analysis, channel execution strategies, and dispatch utilities.

**Architecture:** All fixes are in `agency-core`. The conversation threading chain (B5→B9→B10) is the most interconnected; other findings are independent. The parent `ConversationProjection.handleDomain()` already has correct create-vs-respond routing — the bugs are in what calls it and what it calls.

**Tech Stack:** Java 17, JUnit 5, Mockito, AssertJ, Mutiny (for orchestrator)

## Global Constraints

- All tests are plain JUnit 5 + Mockito — no CDI, no Quarkus runtime
- `mvn --batch-mode install` must be green after each batch
- Each finding gets a failing test before the fix (TDD)
- Findings marked P are reproduced by a test before any fix
- Pre-existing MVEL test failures (`RoutingStrategyRegistryTest`) are excluded from green checks

---

## Batch 1: Dispatch utilities (B22, B24)

### Task 1: B22 — ChannelMessageMeta.encode rejects special characters

**Files:**
- Modify: `agency-core/src/main/java/io/casehub/agency/communication/dispatch/ChannelMessageMeta.java`
- Modify: `agency-core/src/test/java/io/casehub/agency/communication/dispatch/ChannelMessageMetaTest.java`

**Interfaces:**
- Consumes: nothing new
- Produces: `encode()` now throws `IllegalArgumentException` for values containing `|`, `=`, or `\n\n`

- [ ] **Step 1: Write failing tests**

Add to `ChannelMessageMetaTest.java`:

```java
@Test
void encode_rejectsPipeInValue() {
    assertThatThrownBy(() ->
        ChannelMessageMeta.encode("@@test:", Map.of("key", "val|ue"), "body"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("|");
}

@Test
void encode_rejectsEqualsInValue() {
    assertThatThrownBy(() ->
        ChannelMessageMeta.encode("@@test:", Map.of("key", "a=b"), "body"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("=");
}

@Test
void encode_rejectsPipeInKey() {
    assertThatThrownBy(() ->
        ChannelMessageMeta.encode("@@test:", Map.of("k|ey", "value"), "body"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("|");
}

@Test
void encode_rejectsNewlineInValue() {
    assertThatThrownBy(() ->
        ChannelMessageMeta.encode("@@test:", Map.of("key", "line1\n\nline2"), "body"))
        .isInstanceOf(IllegalArgumentException.class);
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `mvn --batch-mode test -pl agency-core -Dtest=ChannelMessageMetaTest`
Expected: New tests FAIL (no validation exists)

- [ ] **Step 3: Add validation to encode()**

Read the `encode()` method. Add validation before writing each key and value. The check should reject `|`, `=`, and strings containing `\n\n`:

```java
private static void validateMeta(String key, String value) {
    if (key.contains("|") || key.contains("=")) {
        throw new IllegalArgumentException(
            "Meta key must not contain '|' or '=': " + key);
    }
    if (value.contains("|") || value.contains("=")) {
        throw new IllegalArgumentException(
            "Meta value must not contain '|' or '=': " + value);
    }
    if (value.contains("\n\n")) {
        throw new IllegalArgumentException(
            "Meta value must not contain blank lines: " + key);
    }
}
```

Call `validateMeta(key, value)` for each entry before encoding.

- [ ] **Step 4: Run all ChannelMessageMeta tests**

Run: `mvn --batch-mode test -pl agency-core -Dtest=ChannelMessageMetaTest`
Expected: ALL PASS

- [ ] **Step 5: Commit**

```bash
git add agency-core/src/main/java/io/casehub/agency/communication/dispatch/ChannelMessageMeta.java
git add agency-core/src/test/java/io/casehub/agency/communication/dispatch/ChannelMessageMetaTest.java
git commit -m "fix(#568): ChannelMessageMeta.encode rejects | and = in meta values

Refs casehubio/agency#568"
```

---

### Task 2: B24 — ChannelAgentDispatcher error classification and double-fire guard

**Files:**
- Modify: `agency-core/src/main/java/io/casehub/agency/communication/dispatch/ChannelAgentDispatcher.java`
- Modify: `agency-core/src/test/java/io/casehub/agency/communication/dispatch/ChannelAgentDispatcherTest.java`

**Interfaces:**
- Consumes: `ChannelAgentHandler`, `AgentTask`, `ChannelAgentRequest`
- Produces: Distinct error messages for agent vs sink failures; `onError` called at most once per dispatch

- [ ] **Step 1: Write failing tests**

Add to `ChannelAgentDispatcherTest.java`:

```java
@Test
void dispatch_sinkFailure_reportedAsDispatchError() {
    // Set up handler that succeeds, but sink that throws
    // Verify onError message contains "dispatch" not "agent"
}

@Test
void dispatch_onError_notFiredTwice() {
    // Set up handler where buildResponse throws AgentResultParseException
    // Override onError to throw on second call
    // Verify no second onError invocation
}
```

Read the existing test to understand the mocking pattern — the test uses concrete subclasses of `ChannelAgentDispatcher` with handler lists and mock sinks. Adapt the test from the existing `dispatch_parseError_callsOnError` pattern.

- [ ] **Step 2: Run tests to verify they fail**

Run: `mvn --batch-mode test -pl agency-core -Dtest=ChannelAgentDispatcherTest`

- [ ] **Step 3: Fix dispatch() error handling**

Read `ChannelAgentDispatcher.dispatch()`. The fix:
1. Add `boolean errorReported = false` at the start of dispatch
2. Wrap `messageSink.accept(response)` in its own try-catch with message "Message dispatch failed for channel: {channelId}"
3. Set `errorReported = true` after any `onError` call
4. Guard the outer catch: `if (!errorReported) onError(...)`

- [ ] **Step 4: Run all ChannelAgentDispatcher tests**

Run: `mvn --batch-mode test -pl agency-core -Dtest=ChannelAgentDispatcherTest`
Expected: ALL PASS

- [ ] **Step 5: Commit**

```bash
git add agency-core/src/main/java/io/casehub/agency/communication/dispatch/ChannelAgentDispatcher.java
git add agency-core/src/test/java/io/casehub/agency/communication/dispatch/ChannelAgentDispatcherTest.java
git commit -m "fix(#568): ChannelAgentDispatcher distinguishes sink vs agent errors, guards double onError

Refs casehubio/agency#568"
```

---

## Batch 2: Conversation threading (B5, B9)

### Task 3: B5 — ConversationProjection state-aware point routing

**Files:**
- Modify: `agency-core/src/main/java/io/casehub/agency/deliberation/conversation/ConversationProjection.java`
- Modify: `agency-core/src/main/java/io/casehub/agency/deliberation/conversation/protocol/DefaultConversationProjection.java`
- Modify: `agency-core/src/test/java/io/casehub/agency/deliberation/conversation/ConversationProjectionTest.java` (or create `protocol/DefaultConversationProjectionTest.java`)

**Interfaces:**
- Consumes: `ConversationState`, `ConversationFold`, `MessageView`
- Produces: Correct threading — replies appended to existing points, not overwriting

- [ ] **Step 1: Write the failing test**

Create or extend a test that sends two messages with the same correlationId — the first creates a point, the second should be routed as a response:

```java
@Test
void reply_appendedToExistingThread() {
    var projection = new DefaultConversationProjection();
    var state = projection.identity();

    // Message 1: creates point "point-1"
    var msg1 = buildMessage("agent-A", "point-1", "RAISE", "claim text");
    state = projection.apply(state, msg1);
    assertThat(state.points()).containsKey("point-1");
    assertThat(state.points().get("point-1").thread()).hasSize(1);

    // Message 2: replies to point "point-1" — should NOT overwrite
    var msg2 = buildMessage("agent-B", "point-1", "RESPONSE", "counter-argument");
    state = projection.apply(state, msg2);
    assertThat(state.points().get("point-1").thread()).hasSize(2);
}
```

The `buildMessage()` helper creates a `MessageView` with the sentinel-encoded metadata (`@@conv:ENTRY_TYPE=<type>|ROLE=<sender>\n\nbody`) and the given correlationId.

- [ ] **Step 2: Run test to verify it fails**

Run: `mvn --batch-mode test -pl agency-core -Dtest=ConversationProjectionTest#reply_appendedToExistingThread`
Expected: FAIL — thread has size 1 (overwritten)

- [ ] **Step 3: Fix handleDomain in ConversationProjection**

In `ConversationProjection.java`, modify `handleDomain()` (line 94-107) to check state before the `isPointInitiator` hook:

```java
private ConversationState handleDomain(ConversationState state, MessageView message,
                                       Map<String, String> meta, String entryType) {
    String role = meta.get(ConversationConstants.ROLE);
    if (role == null) {
        LOG.log(Level.WARNING, "Message missing role — discarded (entryType={0})", entryType);
        return state;
    }

    // State-aware routing: if correlationId matches an existing point, treat as response
    if (message.correlationId() != null && state.points().containsKey(message.correlationId())) {
        return handlePointResponse(state, message, meta, role, entryType);
    }

    if (isPointInitiator(entryType)) {
        return handlePointInitiation(state, message, meta, role, entryType);
    } else {
        return handlePointResponse(state, message, meta, role, entryType);
    }
}
```

- [ ] **Step 4: Also fix DefaultConversationProjection.statusAfter()**

`statusAfter()` always returns `"ACTIVE"`. It should return meaningful statuses for different response types. At minimum, DECLINE should not leave the point as ACTIVE — it should mark it as disputed. But since there are no centralized domain type constants, keep the default behavior and let subclasses override as needed. The threading fix is what matters here.

- [ ] **Step 5: Run all conversation projection tests**

Run: `mvn --batch-mode test -pl agency-core -Dtest="ConversationProjectionTest,ConversationFoldTest"`
Expected: ALL PASS

- [ ] **Step 6: Commit**

```bash
git add agency-core/src/main/java/io/casehub/agency/deliberation/conversation/ConversationProjection.java
git add agency-core/src/test/java/io/casehub/agency/deliberation/conversation/ConversationProjectionTest.java
git commit -m "fix(#568): ConversationProjection routes replies to existing threads via state check

handleDomain now checks if correlationId matches an existing point
before consulting isPointInitiator(). Replies are appended via
respondToPoint instead of overwriting via createPoint.

Refs casehubio/agency#568"
```

---

### Task 4: B9 — ConversationChannelAdapter metadata pass-through

**Files:**
- Modify: `agency-core/src/main/java/io/casehub/agency/communication/channel/ConversationChannelAdapter.java`
- Modify: `agency-core/src/test/java/io/casehub/agency/communication/channel/ConversationChannelAdapterTest.java`

**Interfaces:**
- Consumes: `ChannelExecutionStrategy.Conversation`, `ConversationOrchestrator`
- Produces: `MessageDispatch` with correlationId, topic, and targetId populated

- [ ] **Step 1: Write the failing test**

```java
@Test
void dispatch_passesCorrelationIdAndTarget() {
    // Build an agent response with correlationId and targetId
    // Verify the MessageDispatch passed to the message sink includes them
}
```

Read the existing `ConversationChannelAdapterTest` to understand the test pattern — it likely uses mocked channel managers and message dispatchers.

- [ ] **Step 2: Run test to verify it fails**

Expected: FAIL — correlationId and targetId are null in the dispatched message

- [ ] **Step 3: Fix the response dispatcher**

Read the response dispatcher lambda (around line 52). Add `correlationId`, `topic`, and `targetId` from the agent's response message to the `MessageDispatch` builder.

- [ ] **Step 4: Fix sentinel mismatch**

If the adapter uses `CH:` anywhere for metadata encoding, change to `@@conv:` to match `DefaultConversationProjection`'s sentinel. Search the file for `"CH:"` and replace with the conversation sentinel.

- [ ] **Step 5: Run all ConversationChannelAdapter tests**

Run: `mvn --batch-mode test -pl agency-core -Dtest=ConversationChannelAdapterTest`
Expected: ALL PASS

- [ ] **Step 6: Commit**

```bash
git add agency-core/src/main/java/io/casehub/agency/communication/channel/ConversationChannelAdapter.java
git add agency-core/src/test/java/io/casehub/agency/communication/channel/ConversationChannelAdapterTest.java
git commit -m "fix(#568): ConversationChannelAdapter passes correlationId, topic, targetId through dispatch

Also unifies sentinel to @@conv: matching DefaultConversationProjection.

Refs casehubio/agency#568"
```

---

## Batch 3: Orchestrator fixes (B10, B11)

### Task 5: B10 — ConversationOrchestrator extractContext passes target and type

**Files:**
- Modify: `agency-core/src/main/java/io/casehub/agency/deliberation/conversation/orchestration/ConversationOrchestrator.java`
- Modify: `agency-core/src/test/java/io/casehub/agency/deliberation/conversation/orchestration/ConversationOrchestratorTest.java`
- Modify: `agency-core/src/test/java/io/casehub/agency/deliberation/conversation/orchestration/AddressedTurnPolicyTest.java` (if it asserts empty results)

**Interfaces:**
- Consumes: `MessageView`, `ChannelMessageMeta`, `TurnContext`
- Produces: `TurnContext` with populated `targetId` and `entryType`

- [ ] **Step 1: Write the failing test**

```java
@Test
void addressedTurnPolicy_selectsTargetedParticipant() {
    // Set up orchestrator with AddressedTurnPolicy
    // Send a message with targetId metadata pointing to a specific agent
    // Verify the turn policy selects that agent
}
```

- [ ] **Step 2: Run test to verify it fails**

Expected: FAIL — target is always null, so AddressedTurnPolicy returns empty

- [ ] **Step 3: Fix extractContext**

Read `extractContext()` (around line 182). Change from hardcoded nulls to extracting from message metadata:

```java
private TurnContext extractContext(MessageView message) {
    var meta = ChannelMessageMeta.parseMeta(sentinel, message.content());
    var targetId = meta.get("TARGET");  // or message.targetId() if available
    var entryType = meta.getOrDefault(ConversationConstants.ENTRY_TYPE, "");
    return new TurnContext(message.sender(), targetId, entryType, meta);
}
```

Check what fields `MessageView` exposes for `targetId` — it may be `message.targetId()` or in metadata.

- [ ] **Step 4: Update any tests that assert empty results as correct**

The existing `AddressedTurnPolicyTest` may assert empty results because the test enshrines the bug. Update those tests to pass correct target data and assert selection.

- [ ] **Step 5: Run orchestrator and turn policy tests**

Run: `mvn --batch-mode test -pl agency-core -Dtest="ConversationOrchestratorTest,AddressedTurnPolicyTest"`
Expected: ALL PASS

- [ ] **Step 6: Commit**

```bash
git add agency-core/src/main/java/io/casehub/agency/deliberation/conversation/orchestration/ConversationOrchestrator.java
git add agency-core/src/test/java/io/casehub/agency/deliberation/conversation/orchestration/ConversationOrchestratorTest.java
git add agency-core/src/test/java/io/casehub/agency/deliberation/conversation/orchestration/AddressedTurnPolicyTest.java
git commit -m "fix(#568): ConversationOrchestrator extractContext reads targetId and entryType from message

AddressedTurnPolicy now receives the actual target, enabling addressed
turn selection. Updated test that previously asserted empty results.

Refs casehubio/agency#568"
```

---

### Task 6: B11 — ConversationOrchestrator terminate() handling

**Files:**
- Modify: `agency-core/src/main/java/io/casehub/agency/deliberation/conversation/orchestration/ConversationOrchestrator.java`
- Modify: `agency-core/src/test/java/io/casehub/agency/deliberation/conversation/orchestration/ConversationOrchestratorTest.java`

**Interfaces:**
- Consumes: `TerminationDecision`, `ConversationOutcome`
- Produces: `Cancelled` outcome on external termination; pre-subscription terminate honored

- [ ] **Step 1: Write failing tests**

```java
@Test
void terminate_yieldsCancelledOutcome() {
    // Start conversation, call terminate() mid-conversation
    // Verify outcome terminationDecision is Cancelled, not Complete
}

@Test
void preSubscriptionTerminate_immediatelyCancels() {
    // Call terminate() before converse()
    // Verify converse() returns immediately with Cancelled
}
```

- [ ] **Step 2: Run tests to verify they fail**

Expected: FAIL — outcome is `Complete("Queue drained")` instead of `Cancelled`

- [ ] **Step 3: Fix converse()**

Three changes in `ConversationOrchestrator.converse()`:

1. Remove `terminated = false` reset at start (around line 85)
2. Add early return: `if (terminated) return Uni.createFrom().item(cancelledOutcome())`
3. After the loop, check `terminated`:
```java
if (terminated) {
    var decision = new TerminationDecision.Cancelled("External termination requested");
    return new ConversationOutcome(state, decision, results, dispatchCount, elapsed);
}
```
4. Replace `.await().indefinitely()` with `.await().atMost(Duration.ofSeconds(60))` and check `terminated` between iterations

- [ ] **Step 4: Run all orchestrator tests**

Run: `mvn --batch-mode test -pl agency-core -Dtest=ConversationOrchestratorTest`
Expected: ALL PASS

- [ ] **Step 5: Verify TerminationDecision has Cancelled variant**

Check if `TerminationDecision` sealed interface already has a `Cancelled` variant. If not, add it. It's in `agency-core/src/main/java/io/casehub/agency/core/orchestration/termination/TerminationDecision.java`.

- [ ] **Step 6: Commit**

```bash
git add agency-core/src/main/java/io/casehub/agency/deliberation/conversation/orchestration/ConversationOrchestrator.java
git add agency-core/src/test/java/io/casehub/agency/deliberation/conversation/orchestration/ConversationOrchestratorTest.java
git commit -m "fix(#568): terminate() yields Cancelled outcome, pre-subscription terminate honored

Removed terminated=false reset at converse() start. External termination
now returns Cancelled instead of Complete. Added timeout to agent
invocations.

Refs casehubio/agency#568"
```

---

## Batch 4: Epistemic fixes (B13, B12)

### Task 7: B13 — CommonGroundAnalyser self-acknowledgment and sticky disputes

**Files:**
- Modify: `agency-core/src/main/java/io/casehub/agency/deliberation/conversation/CommonGroundAnalyser.java`
- Modify: `agency-core/src/test/java/io/casehub/agency/deliberation/conversation/CommonGroundAnalyserTest.java`

**Interfaces:**
- Consumes: `ConversationState`, `ConversationPoint`, `ThreadEntry`, `EpistemicRule`
- Produces: `CommonGroundState` with correct `acknowledgedBy` and `disputedBy`

- [ ] **Step 1: Write failing tests**

```java
@Test
void authorNotInAcknowledgedBy() {
    // Create a point by agent-A
    // Agent-A sends DONE on their own point
    // Verify acknowledgedBy does NOT contain agent-A
}

@Test
void disputeWithdrawnOnDone() {
    // Create a point by agent-A
    // Agent-B sends DECLINE (dispute)
    // Agent-B sends DONE (acknowledge)
    // Verify disputedBy does NOT contain agent-B
    // Verify acknowledgedBy contains agent-B
}
```

- [ ] **Step 2: Run tests to verify they fail**

Expected: FAIL — author is in acknowledgedBy; agent-B is in both disputedBy and acknowledgedBy

- [ ] **Step 3: Fix buildContext()**

In `CommonGroundAnalyser.buildContext()` (around lines 54-77):

1. Get the point's author from the first thread entry: `String author = point.thread().getFirst().sender()`
2. When adding to `acknowledgedBy`, skip if sender equals author:
```java
if (!te.sender().equals(author)) {
    acknowledgedBy.add(te.sender());
}
```
3. When adding to `acknowledgedBy` with DONE/RESPONSE, also remove from `disputedBy`:
```java
if (!te.sender().equals(author)) {
    acknowledgedBy.add(te.sender());
    disputedBy.remove(te.sender());  // supersedes earlier dispute
}
```

- [ ] **Step 4: Run all CommonGroundAnalyser tests**

Run: `mvn --batch-mode test -pl agency-core -Dtest=CommonGroundAnalyserTest`
Expected: ALL PASS

- [ ] **Step 5: Commit**

```bash
git add agency-core/src/main/java/io/casehub/agency/deliberation/conversation/CommonGroundAnalyser.java
git add agency-core/src/test/java/io/casehub/agency/deliberation/conversation/CommonGroundAnalyserTest.java
git commit -m "fix(#568): CommonGroundAnalyser excludes author from acknowledgedBy, withdraws disputes on DONE

Refs casehubio/agency#568"
```

---

### Task 8: B12 — ConvergencePolicies ordering, Jaccard, divide-by-zero

**Files:**
- Modify: `agency-core/src/main/java/io/casehub/agency/deliberation/conversation/ConvergencePolicies.java`
- Modify: `agency-core/src/main/java/io/casehub/agency/deliberation/conversation/protocol/ConversationRules.java`
- Modify: `agency-core/src/test/java/io/casehub/agency/deliberation/conversation/ConvergenceAnalyserTest.java` (or relevant test)
- Modify: `agency-core/src/test/java/io/casehub/agency/deliberation/conversation/protocol/ConversationRulesTest.java`

**Interfaces:**
- Consumes: `ConvergenceContext`, `CommonGroundState`, `ConvergencePolicy`
- Produces: Correct `ConvergenceSignal` — CONSENSUS not shadowed by DEADLOCK

- [ ] **Step 1: Write failing tests**

```java
@Test
void structural_consensusNotShadowedByDeadlock() {
    // All points established, high similarity
    // Should report CONSENSUS, not DEADLOCK
}

@Test
void structural_emptyBodiesNotDeadlock() {
    // Messages with empty bodies (Jaccard empty-set edge case)
    // Should NOT report DEADLOCK
}

@Test
void structural_staleRoundsZeroNoException() {
    // staleRounds=0 should not throw ArithmeticException
    // Should return PROGRESSING
}

@Test
void conversationRules_deadlockNotAnnouncedAsConvergence() {
    // A DEADLOCK signal should not trigger "convergence detected" advisory
}
```

- [ ] **Step 2: Run tests to verify they fail**

Expected: Consensus test fails (DEADLOCK returned), staleRounds test throws, etc.

- [ ] **Step 3: Fix ConvergencePolicies.structural()**

Reorder the checks in `structural()`. The new order:

```java
// 1. Guard: staleRounds=0 means no data for stale assessment
if (staleRounds == 0) {
    return new ConvergenceSignal(ConvergenceState.PROGRESSING, 0.0, "Insufficient stale-round data");
}

// 2. CONSENSUS first: if all points established, that's the answer
if (ctx.establishedCount() > 0 && ctx.pendingCount() == 0 && ctx.disputedCount() == 0) {
    double confidence = (double) ctx.establishedCount() / ctx.totalPoints();
    return new ConvergenceSignal(ConvergenceState.CONSENSUS, confidence, "All points established");
}

// 3. DEADLOCK: high similarity BUT not consensus (guarded above)
//    Guard: empty-set Jaccard returns 0.0, not 1.0
double similarity = ctx.recentSimilarity();
if (similarity >= similarityThreshold && ctx.totalPoints() > 0) {
    return new ConvergenceSignal(ConvergenceState.DEADLOCK, similarity, "High message similarity without consensus");
}

// 4. DIMINISHING_RETURNS: stale rounds
if (ctx.roundsSinceNewPoint() >= staleRounds) {
    double confidence = Math.min(1.0, (double) ctx.roundsSinceNewPoint() / (staleRounds * 2));
    return new ConvergenceSignal(ConvergenceState.DIMINISHING_RETURNS, confidence, "No new points for " + ctx.roundsSinceNewPoint() + " rounds");
}
```

Also fix the Jaccard similarity computation wherever it's calculated — if both sets are empty, return 0.0 not 1.0. This may be in `ConvergenceContext` or in the analyser that builds it.

- [ ] **Step 4: Fix ConversationRules.evaluateConvergence()**

In `ConversationRules` (around line 152), change the advisory check from just confidence to also checking state:

```java
if (signal.confidence() >= convergenceThreshold
        && (signal.state() == ConvergenceState.CONSENSUS || signal.state() == ConvergenceState.CONVERGING)) {
    // fire convergence advisory
}
```

- [ ] **Step 5: Run all convergence tests**

Run: `mvn --batch-mode test -pl agency-core -Dtest="ConvergenceAnalyserTest,ConversationRulesTest"`
Expected: ALL PASS

- [ ] **Step 6: Commit**

```bash
git add agency-core/src/main/java/io/casehub/agency/deliberation/conversation/ConvergencePolicies.java
git add agency-core/src/main/java/io/casehub/agency/deliberation/conversation/protocol/ConversationRules.java
git add agency-core/src/test/java/io/casehub/agency/deliberation/conversation/ConvergenceAnalyserTest.java
git add agency-core/src/test/java/io/casehub/agency/deliberation/conversation/protocol/ConversationRulesTest.java
git commit -m "fix(#568): ConvergencePolicies checks CONSENSUS before DEADLOCK, guards Jaccard and staleRounds

Reordered structural() evaluation: CONSENSUS first, then DEADLOCK, then
DIMINISHING_RETURNS. Empty-set Jaccard returns 0.0. staleRounds=0 returns
PROGRESSING. ConversationRules only announces convergence for CONSENSUS/CONVERGING.

Refs casehubio/agency#568"
```

---

## Batch 5: Channel parallelism (B19)

### Task 9: B19 — FanIn and Barrier parallel dispatch

**Files:**
- Modify: `agency-core/src/main/java/io/casehub/agency/communication/channel/ChannelExecutionStrategy.java`
- Modify: `agency-core/src/test/java/io/casehub/agency/communication/channel/FanInStrategyTest.java`
- Modify: `agency-core/src/test/java/io/casehub/agency/communication/channel/BarrierStrategyTest.java`

**Interfaces:**
- Consumes: `AgentRef`, `AgentInvoker`, message sink
- Produces: FanIn dispatches results as they arrive; Barrier collects then dispatches

- [ ] **Step 1: Write failing tests**

```java
// FanInStrategyTest
@Test
void fanIn_dispatchesInParallel() {
    // Set up 3 agents with artificial delays (100ms, 200ms, 300ms)
    // Verify all 3 dispatched in under 400ms (parallel, not 600ms sequential)
    // Verify results dispatched incrementally (first arrives before last)
}

// BarrierStrategyTest
@Test
void barrier_collectsThenDispatches() {
    // Set up 3 agents with delays
    // Verify dispatch happens all-at-once after the slowest completes
    // Verify all dispatched in under 400ms (parallel)
}
```

- [ ] **Step 2: Run tests to verify they fail**

Expected: Timing assertions fail (sequential = 600ms+)

- [ ] **Step 3: Rewrite FanIn to use parallel dispatch**

Replace the sequential loop with virtual thread submission:

```java
var futures = new ArrayList<CompletableFuture<Void>>();
for (var candidate : candidates) {
    futures.add(CompletableFuture.runAsync(() -> {
        var result = invokeWithTimeout(candidate, invoker, timeout);
        messageSink.accept(result);  // dispatch immediately on completion
    }));
}
CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();
```

- [ ] **Step 4: Rewrite Barrier to collect then dispatch**

```java
var futures = new ArrayList<CompletableFuture<MessageDispatch>>();
for (var candidate : candidates) {
    futures.add(CompletableFuture.supplyAsync(() ->
        invokeWithTimeout(candidate, invoker, timeout)));
}
CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();
// All complete — dispatch all results together
for (var future : futures) {
    messageSink.accept(future.join());
}
```

- [ ] **Step 5: Run all channel execution tests**

Run: `mvn --batch-mode test -pl agency-core -Dtest="FanInStrategyTest,BarrierStrategyTest"`
Expected: ALL PASS

- [ ] **Step 6: Commit**

```bash
git add agency-core/src/main/java/io/casehub/agency/communication/channel/ChannelExecutionStrategy.java
git add agency-core/src/test/java/io/casehub/agency/communication/channel/FanInStrategyTest.java
git add agency-core/src/test/java/io/casehub/agency/communication/channel/BarrierStrategyTest.java
git commit -m "fix(#568): FanIn dispatches in parallel (immediate), Barrier collects then dispatches

Both strategies now submit agent invocations concurrently via
CompletableFuture. FanIn dispatches each result on completion.
Barrier waits for all, then dispatches sequentially.

Refs casehubio/agency#568"
```

---

## Batch 6: Verification

### Task 10: Full reactor build and issue checklist

**Files:**
- No new files

- [ ] **Step 1: Run full reactor build**

Run: `mvn --batch-mode install` (excluding pre-existing MVEL failures)
Expected: BUILD SUCCESS

- [ ] **Step 2: Verify acceptance criteria**

- ✅ A reply to a point is appended to that point's thread under the protocol projection (B5 test)
- ✅ `AddressedTurnPolicy` selects the addressed participant through the orchestrator (B10 test)
- ✅ `terminate()` yields a cancelled outcome, including when called before subscription (B11 tests)
- ✅ A conversation whose points are all established reports CONSENSUS (B12 test)
- ✅ `FanIn` and `Barrier` dispatch in parallel and differ as documented (B19 tests)
- ✅ Every finding fixed with regression test or closed as not-a-bug
- ✅ Findings marked P reproduced by test before fix (B12/B13 P sub-items)
- ✅ `mvn install` green

- [ ] **Step 3: Update CLAUDE.md for changed APIs**

Changes to document:
- `ChannelMessageMeta.encode()` now validates keys and values
- `ConversationProjection.handleDomain()` state-aware routing
- `ConvergencePolicies.structural()` reordered evaluation
- `ChannelExecutionStrategy.FanIn/Barrier` now parallel
- `TerminationDecision.Cancelled` variant (if added)

- [ ] **Step 4: Update docs/guides**

Check `consumer-guide.md` and `contributor-guide.md` for mentions of FanIn, Barrier, ChangeGatedEmissionPolicy, and ConversationProjection. Update descriptions where behavior changed.

- [ ] **Step 5: Commit doc updates**

```bash
git add CLAUDE.md docs/
git commit -m "docs(#568): update CLAUDE.md and guides for conversation/convergence fixes

Refs casehubio/agency#568"
```

## References

- [2026-12-07-conversation-projection-convergence-design.md] — design spec
- `agency-core/.../deliberation/conversation/ConversationProjection.java:94-107` — B5 handleDomain
- `agency-core/.../deliberation/conversation/protocol/DefaultConversationProjection.java:24` — B5 isPointInitiator
- `agency-core/.../communication/channel/ConversationChannelAdapter.java:52,107` — B9
- `agency-core/.../deliberation/conversation/orchestration/ConversationOrchestrator.java:85,168,182` — B10, B11
- `agency-core/.../deliberation/conversation/ConvergencePolicies.java:24-50` — B12
- `agency-core/.../deliberation/conversation/protocol/ConversationRules.java:152` — B12
- `agency-core/.../deliberation/conversation/CommonGroundAnalyser.java:54-77` — B13
- `agency-core/.../communication/channel/ChannelExecutionStrategy.java:42-134` — B19
- `agency-core/.../communication/dispatch/ChannelMessageMeta.java:49` — B22
- `agency-core/.../communication/dispatch/ChannelAgentDispatcher.java:66` — B24
- casehubio/agency#568
- casehubio/agency#556

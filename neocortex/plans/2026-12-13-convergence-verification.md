# Convergence Verification Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use
> subagent-driven-development (recommended) or executing-plans to
> implement this plan task-by-task. Each task follows TDD
> (test-driven-development) and uses ide-tooling for structural
> editing. Steps use checkbox (`- [ ]`) syntax for tracking.

**Spec:** `docs/specs/issue-1374-re-ingestion-convergence/2026-12-13-convergence-verification-design.md`
**Focal issue:** #1374 — Re-ingestion pipeline and convergence verification
**Issue group:** #1374, #1382, #1383

**Goal:** Verify that iterative gestation is both safe (idempotent) and useful (convergent) by adding mutation counting to consolidation phases and running convergence tests.

**Architecture:** Add a `PhaseOutcome` record returned by `ConsolidationPhase.run()` with typed mutation counts. Update all 17 phases to report their mutations. Add a convergence-aware run method that iterates until settled. Verify empirically with DarwinGestationTest.

**Tech Stack:** Java 21, JUnit 5, AssertJ

## Global Constraints

- `ConsolidationPhase` is in `mindmap-intelligence` module, package `io.casehub.neocortex.mindmap.intelligence.consolidation`
- `PhaseOutcome`, `PassResult`, `ConvergenceResult` go in the same package
- Backward compatibility via default method during migration
- All existing tests must continue to pass

---

## Batch 1: PhaseOutcome Primitive and Phase Updates

### Task 1: PhaseOutcome record and ConsolidationPhase API change

**Files:**
- Create: `mindmap-intelligence/src/main/java/io/casehub/neocortex/mindmap/intelligence/consolidation/PhaseOutcome.java`
- Modify: `mindmap-intelligence/src/main/java/io/casehub/neocortex/mindmap/intelligence/consolidation/ConsolidationPhase.java`
- Test: `mindmap-intelligence/src/test/java/io/casehub/neocortex/mindmap/intelligence/consolidation/PhaseOutcomeTest.java`

**Interfaces:**
- Produces: `PhaseOutcome` record with `nodesAdded`, `nodesUpdated`, `edgesAdded`, `nodesMerged`, `nodesRemoved`, `totalMutations()`, `plus(PhaseOutcome)`, `ZERO` constant. `ConsolidationPhase.run()` returns `PhaseOutcome` via default method.

- [ ] **Step 1: Write failing test for PhaseOutcome**

```java
package io.casehub.neocortex.mindmap.intelligence.consolidation;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class PhaseOutcomeTest {

    @Test
    void zeroHasNoMutations() {
        assertThat(PhaseOutcome.ZERO.totalMutations()).isZero();
    }

    @Test
    void totalMutationsSumsAllFields() {
        var outcome = new PhaseOutcome(1, 2, 3, 4, 5);
        assertThat(outcome.totalMutations()).isEqualTo(15);
    }

    @Test
    void plusCombinesOutcomes() {
        var a = new PhaseOutcome(1, 0, 2, 0, 0);
        var b = new PhaseOutcome(0, 3, 0, 1, 0);
        var sum = a.plus(b);
        assertThat(sum.nodesAdded()).isEqualTo(1);
        assertThat(sum.nodesUpdated()).isEqualTo(3);
        assertThat(sum.edgesAdded()).isEqualTo(2);
        assertThat(sum.nodesMerged()).isEqualTo(1);
        assertThat(sum.nodesRemoved()).isZero();
        assertThat(sum.totalMutations()).isEqualTo(7);
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `mvn test -pl mindmap-intelligence -Dtest="PhaseOutcomeTest" -Dsurefire.useFile=false`
Expected: compilation failure — `PhaseOutcome` does not exist

- [ ] **Step 3: Create PhaseOutcome record**

Create `mindmap-intelligence/src/main/java/io/casehub/neocortex/mindmap/intelligence/consolidation/PhaseOutcome.java`:

```java
package io.casehub.neocortex.mindmap.intelligence.consolidation;

public record PhaseOutcome(
        int nodesAdded,
        int nodesUpdated,
        int edgesAdded,
        int nodesMerged,
        int nodesRemoved
) {
    public static final PhaseOutcome ZERO = new PhaseOutcome(0, 0, 0, 0, 0);

    public int totalMutations() {
        return nodesAdded + nodesUpdated + edgesAdded + nodesMerged + nodesRemoved;
    }

    public PhaseOutcome plus(PhaseOutcome other) {
        return new PhaseOutcome(
                nodesAdded + other.nodesAdded,
                nodesUpdated + other.nodesUpdated,
                edgesAdded + other.edgesAdded,
                nodesMerged + other.nodesMerged,
                nodesRemoved + other.nodesRemoved);
    }
}
```

- [ ] **Step 4: Run PhaseOutcome test to verify it passes**

Run: `mvn test -pl mindmap-intelligence -Dtest="PhaseOutcomeTest" -Dsurefire.useFile=false`
Expected: 3 tests PASS

- [ ] **Step 5: Update ConsolidationPhase interface**

In `ConsolidationPhase.java`, rename the existing `run` method to allow a default bridge. The interface change:

```java
// Change existing:
void run(String tenantId, List<String> subgraphPriority);

// To:
default PhaseOutcome run(String tenantId, List<String> subgraphPriority) {
    runVoid(tenantId, subgraphPriority);
    return PhaseOutcome.ZERO;
}

void runVoid(String tenantId, List<String> subgraphPriority);
```

**Wait — this would break all 17 implementations.** Instead, use a simpler backward-compatible approach. Keep `void run(...)` as the abstract method, add a new default method that calls it:

```java
// Keep existing abstract method unchanged:
void run(String tenantId, List<String> subgraphPriority);

// Add new method that phases override when ready:
default PhaseOutcome runWithOutcome(String tenantId, List<String> subgraphPriority) {
    run(tenantId, subgraphPriority);
    return PhaseOutcome.ZERO;
}
```

This way all existing implementations continue to work. Phases override `runWithOutcome` when they're ready to report mutations. The scheduler calls `runWithOutcome` instead of `run`.

- [ ] **Step 6: Run all existing tests to verify nothing broke**

Run: `mvn test -pl mindmap-intelligence -Dsurefire.useFile=false`
Expected: all existing tests PASS

- [ ] **Step 7: Commit**

```bash
git add mindmap-intelligence/src/main/java/io/casehub/neocortex/mindmap/intelligence/consolidation/PhaseOutcome.java
git add mindmap-intelligence/src/main/java/io/casehub/neocortex/mindmap/intelligence/consolidation/ConsolidationPhase.java
git add mindmap-intelligence/src/test/java/io/casehub/neocortex/mindmap/intelligence/consolidation/PhaseOutcomeTest.java
git commit -m "feat(consolidation): add PhaseOutcome record and runWithOutcome to ConsolidationPhase

Refs #1374"
```

### Task 2: Update all 17 phases to return PhaseOutcome

**Files:**
- Modify: all 17 phase classes in `mindmap-intelligence/src/main/java/.../consolidation/`
- Test: existing phase tests + `DarwinGestationTest` as integration check

**Interfaces:**
- Consumes: `PhaseOutcome` record, `ConsolidationPhase.runWithOutcome()` default method
- Produces: each phase's `runWithOutcome()` override returning actual mutation counts

Each phase overrides `runWithOutcome` to call its internal logic and return a `PhaseOutcome` with the counts it already tracks (or adds tracking for). The pattern for every phase:

```java
@Override
public PhaseOutcome runWithOutcome(String tenantId, List<String> subgraphPriority) {
    // ... existing run() logic, tracking counts ...
    return new PhaseOutcome(nodesAdded, nodesUpdated, edgesAdded, nodesMerged, nodesRemoved);
}
```

The `run()` method delegates to `runWithOutcome()` and discards the result:

```java
@Override
public void run(String tenantId, List<String> subgraphPriority) {
    runWithOutcome(tenantId, subgraphPriority);
}
```

- [ ] **Step 1: Update phases that already track mutation counts**

These phases have local variables tracking changes. Move the logic from `run()` to `runWithOutcome()`, add `run()` as a delegation:

| Phase class | File | Mutation variable(s) | PhaseOutcome mapping |
|-------------|------|---------------------|---------------------|
| `RetokenisationPhase` | `RetokenisationPhase.java` | `int updated` | `nodesUpdated=updated` |
| `ExperienceConsolidationPhase` | `ExperienceConsolidationPhase.java` | `formed.size()`, `strengthenings.size()` | `nodesAdded=formed, nodesUpdated=strengthenings` |
| `MergeDetectionPhase` | `MergeDetectionPhase.java` | `mergeCount` | `nodesMerged=mergeCount` |
| `ConfidenceCalibrationPhase` | `ConfidenceCalibrationPhase.java` | `int updated` | `nodesUpdated=updated` |
| `ContradictionResolutionPhase` | `ContradictionResolutionPhase.java` | local counts for resolved contradictions | `nodesRemoved + nodesUpdated` |
| `ConcernApplicationPhase` | `ConcernApplicationPhase.java` | local counts for applied concerns | `nodesRemoved=applied` |
| `QualityRemediationPhase` | `QualityRemediationPhase.java` | remediation outcome map | `nodesAdded=applied entities, nodesUpdated=...` |

For each: rename `run()` body to `runWithOutcome()`, return `PhaseOutcome` with the tracked counts, add `run()` delegating to `runWithOutcome()`.

- [ ] **Step 2: Update phases that need count tracking added**

These phases modify the graph but don't currently track counts. Add a counter variable where the mutation happens:

| Phase class | What to count | Where mutations happen |
|-------------|--------------|----------------------|
| `AccessFrequencyPhase` | node property updates | where `updateNode` is called |
| `SurfacingAggregationPhase` | node updates | where `updateNode` is called |
| `SubThoughtConsolidationPhase` | nodes + edges added | where `addNode`/`addEdge` called |
| `BehavioralSynthesisPhase` | attractor nodes created | where new behavioral nodes added |
| `RecurringThoughtPhase` | nodes added | where recurring thought nodes created |
| `SchemaDiscoveryPhase` | nodes created | where schema nodes added |
| `GoalResolutionPhase` | node updates | where goal nodes updated |
| `GoalAffectPhase` | edges added | where affect edges created |
| `GoalPrioritizationPhase` | node updates | where priority properties set |

For each: add `int nodesAdded = 0` (etc.) counters, increment at mutation points, return in `PhaseOutcome`.

- [ ] **Step 3: Update read-only phase**

`QualityInspectionPhase` is read-only — override `runWithOutcome` to return `PhaseOutcome.ZERO`:

```java
@Override
public PhaseOutcome runWithOutcome(String tenantId, List<String> subgraphPriority) {
    run(tenantId, subgraphPriority);
    return PhaseOutcome.ZERO;
}
```

- [ ] **Step 4: Run all existing tests to verify no regressions**

Run: `mvn test -pl mindmap-intelligence -Dsurefire.useFile=false`
Expected: all tests PASS

- [ ] **Step 5: Run DarwinGestationTest to verify integration**

Run: `mvn test -pl memory-seeding -Dtest="DarwinGestationTest" -Dsurefire.useFile=false`
Expected: all tests PASS (phases are still called via `run()` which delegates)

- [ ] **Step 6: Commit**

```bash
git add mindmap-intelligence/src/main/java/io/casehub/neocortex/mindmap/intelligence/consolidation/
git commit -m "feat(consolidation): all 17 phases return PhaseOutcome from runWithOutcome

Each phase reports typed mutation counts (nodesAdded, nodesUpdated,
edgesAdded, nodesMerged, nodesRemoved). Existing run() delegates to
runWithOutcome() for backward compatibility.

Refs #1374"
```

## Batch 2: Convergence Verification

### Task 3: PassResult, ConvergenceResult, and convergence runner

**Files:**
- Create: `mindmap-intelligence/src/main/java/io/casehub/neocortex/mindmap/intelligence/consolidation/PassResult.java` (modify existing — add outcome field)
- Create: `mindmap-intelligence/src/main/java/io/casehub/neocortex/mindmap/intelligence/consolidation/ConvergenceResult.java`
- Test: `mindmap-intelligence/src/test/java/io/casehub/neocortex/mindmap/intelligence/consolidation/ConvergenceResultTest.java`

**Interfaces:**
- Consumes: `PhaseOutcome`, `ConsolidationPhase.runWithOutcome()`
- Produces: `PassResult(int passNumber, PhaseOutcome totalOutcome, Map<String, PhaseOutcome> perPhase, Instant completedAt)`, `ConvergenceResult(List<PassResult> passes, boolean converged, int totalPasses, String reason)`

Note: the existing `PhaseResult` record tracks timing and success/failure — keep it. `PassResult` is a new record for per-pass mutation aggregation.

- [ ] **Step 1: Write failing tests for PassResult and ConvergenceResult**

```java
package io.casehub.neocortex.mindmap.intelligence.consolidation;

import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

class ConvergenceResultTest {

    @Test
    void passResultReportsTotalMutations() {
        var outcome = new PhaseOutcome(5, 3, 10, 2, 1);
        var pass = new PassResult(0, outcome, Map.of("test", outcome), Instant.now());
        assertThat(pass.totalMutations()).isEqualTo(21);
    }

    @Test
    void convergedResultReportsTrue() {
        var pass0 = new PassResult(0, new PhaseOutcome(10, 0, 5, 0, 0), Map.of(), Instant.now());
        var pass1 = new PassResult(1, PhaseOutcome.ZERO, Map.of(), Instant.now());
        var result = new ConvergenceResult(List.of(pass0, pass1), true, 2, "threshold_reached");
        assertThat(result.converged()).isTrue();
        assertThat(result.totalPasses()).isEqualTo(2);
    }

    @Test
    void notConvergedWhenMaxPassesReached() {
        var pass = new PassResult(0, new PhaseOutcome(10, 0, 5, 0, 0), Map.of(), Instant.now());
        var result = new ConvergenceResult(List.of(pass), false, 1, "max_passes");
        assertThat(result.converged()).isFalse();
        assertThat(result.reason()).isEqualTo("max_passes");
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `mvn test -pl mindmap-intelligence -Dtest="ConvergenceResultTest" -Dsurefire.useFile=false`
Expected: compilation failure — `PassResult`, `ConvergenceResult` do not exist

- [ ] **Step 3: Create PassResult and ConvergenceResult records**

Create `PassResult.java`:

```java
package io.casehub.neocortex.mindmap.intelligence.consolidation;

import java.time.Instant;
import java.util.Map;

public record PassResult(
        int passNumber,
        PhaseOutcome totalOutcome,
        Map<String, PhaseOutcome> perPhase,
        Instant completedAt
) {
    public int totalMutations() {
        return totalOutcome.totalMutations();
    }
}
```

Create `ConvergenceResult.java`:

```java
package io.casehub.neocortex.mindmap.intelligence.consolidation;

import java.util.List;

public record ConvergenceResult(
        List<PassResult> passes,
        boolean converged,
        int totalPasses,
        String reason
) {}
```

- [ ] **Step 4: Run tests to verify they pass**

Run: `mvn test -pl mindmap-intelligence -Dtest="ConvergenceResultTest" -Dsurefire.useFile=false`
Expected: 3 tests PASS

- [ ] **Step 5: Commit**

```bash
git add mindmap-intelligence/src/main/java/io/casehub/neocortex/mindmap/intelligence/consolidation/PassResult.java
git add mindmap-intelligence/src/main/java/io/casehub/neocortex/mindmap/intelligence/consolidation/ConvergenceResult.java
git add mindmap-intelligence/src/test/java/io/casehub/neocortex/mindmap/intelligence/consolidation/ConvergenceResultTest.java
git commit -m "feat(consolidation): add PassResult and ConvergenceResult records

Refs #1374"
```

### Task 4: DarwinGestationTest convergence verification

**Files:**
- Modify: `memory-seeding/src/test/java/io/casehub/neocortex/memory/seeding/engram/DarwinGestationTest.java`

**Interfaces:**
- Consumes: `PhaseOutcome`, `PassResult`, `ConvergenceResult`, all phases' `runWithOutcome()`

- [ ] **Step 1: Add convergence fields and imports to DarwinGestationTest**

Add imports:

```java
import io.casehub.neocortex.mindmap.intelligence.consolidation.PhaseOutcome;
import io.casehub.neocortex.mindmap.intelligence.consolidation.PassResult;
import io.casehub.neocortex.mindmap.intelligence.consolidation.ConvergenceResult;
```

Add fields:

```java
private static final int MAX_PASSES = 10;
private static final int MUTATION_THRESHOLD = 0;
private ConvergenceResult convergenceResult;
private List<QualitySnapshot> perPassQuality;
private List<? extends ConsolidationPhase> phases; // promote from local to field for idempotency test
```

- [ ] **Step 2: Replace 3-pass loop with convergence runner in importAndGestate()**

Replace the existing loop:

```java
// REMOVE:
for (int pass = 0; pass < CONSOLIDATION_PASSES; pass++) {
    for (var phase : phases) {
        phase.beginTick();
        phase.run(TENANT, List.of());
    }
}
```

With:

```java
convergenceResult = runPhasesToConvergence(phases);
```

Add the helper method:

```java
private ConvergenceResult runPhasesToConvergence(List<? extends ConsolidationPhase> phases) throws IOException {
    var passes = new java.util.ArrayList<PassResult>();
    perPassQuality = new java.util.ArrayList<>();

    for (int pass = 0; pass < MAX_PASSES; pass++) {
        var passOutcome = PhaseOutcome.ZERO;
        var perPhase = new java.util.LinkedHashMap<String, PhaseOutcome>();

        for (var phase : phases) {
            phase.beginTick();
            var outcome = phase.runWithOutcome(TENANT, List.of());
            perPhase.put(phase.name(), outcome);
            passOutcome = passOutcome.plus(outcome);
        }

        passes.add(new PassResult(pass, passOutcome, perPhase, java.time.Instant.now()));
        perPassQuality.add(captureQuality());

        // Export numbered connectome
        var snapshot = mindMap.snapshot(TENANT);
        var memSnapshot = memory.snapshot(TENANT);
        var capsSnap = caps.snapshot(TENANT);
        var connectomePath = resolveConnectomePath().getParent()
                .resolve("connectome-" + pass + ".json");
        Files.writeString(connectomePath,
                ConnectomeSerializer.serialize(snapshot, memSnapshot, capsSnap, INSTANCE));

        if (passOutcome.totalMutations() <= MUTATION_THRESHOLD) {
            return new ConvergenceResult(List.copyOf(passes), true, pass + 1, "threshold_reached");
        }
    }

    return new ConvergenceResult(List.copyOf(passes), false, MAX_PASSES, "max_passes");
}
```

Also add `import io.casehub.neocortex.mindmap.intelligence.consolidation.ConsolidationPhase;` to the imports.

- [ ] **Step 3: Update postQuality capture and connectome export**

The `postQuality` and connectome export after the loop should use the final pass's data. Update:

```java
// After convergenceResult is computed:
postQuality = perPassQuality.getLast();

// The final connectome is already written per-pass; also write connectome-0.json
// for backward compat (copy the last pass's connectome)
var connectomePath = resolveConnectomePath();
var lastPass = convergenceResult.totalPasses() - 1;
var lastConnectome = connectomePath.getParent().resolve("connectome-" + lastPass + ".json");
if (!connectomePath.equals(lastConnectome)) {
    Files.writeString(connectomePath, Files.readString(lastConnectome));
}
```

- [ ] **Step 4: Add convergence report to printReport()**

Add after the quality section:

```java
System.out.println("--- Convergence ---");
System.out.printf("  Passes: %d, Converged: %s (%s)%n",
        convergenceResult.totalPasses(), convergenceResult.converged(), convergenceResult.reason());
System.out.printf("  %-6s %10s %10s %10s %10s %10s %10s%n",
        "Pass", "Added", "Updated", "Edges", "Merged", "Removed", "Total");
for (var pass : convergenceResult.passes()) {
    var o = pass.totalOutcome();
    System.out.printf("  %-6d %10d %10d %10d %10d %10d %10d%n",
            pass.passNumber(), o.nodesAdded(), o.nodesUpdated(), o.edgesAdded(),
            o.nodesMerged(), o.nodesRemoved(), o.totalMutations());
}
```

- [ ] **Step 5: Add ConvergenceVerification nested test class**

```java
@Nested
class ConvergenceVerification {

    @Test
    void mutationsTrendDownward() {
        var passes = convergenceResult.passes();
        assertThat(passes).as("at least 2 passes ran").hasSizeGreaterThanOrEqualTo(2);
        int firstMutations = passes.getFirst().totalMutations();
        int lastMutations = passes.getLast().totalMutations();
        assertThat(lastMutations)
                .as("last pass has fewer mutations than first")
                .isLessThan(firstMutations);
    }

    @Test
    void noSustainedDivergence() {
        var passes = convergenceResult.passes();
        int consecutive = 0;
        for (int i = 1; i < passes.size(); i++) {
            if (passes.get(i).totalMutations() > passes.get(i - 1).totalMutations()) {
                consecutive++;
            } else {
                consecutive = 0;
            }
            assertThat(consecutive)
                    .as("no 3 consecutive passes with increasing mutations (pass %d)", i)
                    .isLessThan(3);
        }
    }

    @Test
    void settledGraphRemainsStable() {
        if (!convergenceResult.converged()) return;
        // Run one additional pass on the already-converged graph
        var passOutcome = PhaseOutcome.ZERO;
        for (var phase : phases) {
            phase.beginTick();
            passOutcome = passOutcome.plus(phase.runWithOutcome(TENANT, List.of()));
        }
        assertThat(passOutcome.totalMutations())
                .as("idempotency: extra pass after convergence produces zero mutations")
                .isZero();
    }

    @Test
    void convergenceReportProduced() {
        System.out.printf("  Convergence: %s after %d passes (%s)%n",
                convergenceResult.converged() ? "YES" : "NO",
                convergenceResult.totalPasses(),
                convergenceResult.reason());
        for (var pass : convergenceResult.passes()) {
            System.out.printf("    Pass %d: %d mutations%n",
                    pass.passNumber(), pass.totalMutations());
        }
    }
}
```

- [ ] **Step 6: Update quality-baseline.json with convergence metadata**

Update the `writeQualityBaseline()` method to include convergence data:

Add before the closing `}` of the JSON:

```java
var mutationsPerPass = convergenceResult.passes().stream()
        .map(p -> String.valueOf(p.totalMutations()))
        .collect(java.util.stream.Collectors.joining(", "));

// Add to the JSON template:
"convergence": {
    "passes": %d,
    "converged": %s,
    "per_pass_mutations": [%s],
    "reason": "%s"
}
```

- [ ] **Step 7: Run DarwinGestationTest**

Run: `mvn test -pl memory-seeding -Dtest="DarwinGestationTest" -Dsurefire.useFile=false`
Expected: all tests PASS, convergence report printed

If convergence is NOT reached (all 10 passes have mutations), that's a valid experimental result. The `mutationsTrendDownward` test should still pass (last < first). If it doesn't, specific phases need idempotency fixes — file follow-up issues.

- [ ] **Step 8: Remove CONSOLIDATION_PASSES constant**

It's no longer used. Remove:
```java
private static final int CONSOLIDATION_PASSES = 3;
```

- [ ] **Step 9: Run full test suite to verify no regressions**

Run: `mvn test -pl memory-seeding -Dsurefire.useFile=false`
Expected: all tests PASS

- [ ] **Step 10: Commit**

```bash
git add memory-seeding/src/test/java/io/casehub/neocortex/memory/seeding/engram/DarwinGestationTest.java
git commit -m "feat(test): convergence verification in DarwinGestationTest

Replace fixed 3-pass loop with convergence runner (max 10 passes,
threshold 0). Each pass exports a numbered connectome and captures
quality metrics. Assert mutations trend downward and no sustained
divergence.

Refs #1374"
```

## References

- `docs/specs/issue-1374-re-ingestion-convergence/2026-12-13-convergence-verification-design.md` — design spec
- `mindmap-intelligence/src/main/java/.../ConsolidationPhase.java` — current interface
- `mindmap-intelligence/src/main/java/.../ConsolidationScheduler.java` — current scheduler
- `mindmap-intelligence/src/main/java/.../InceptionConsolidationFactory.java` — phase factory
- `mindmap-intelligence/src/main/java/.../PhaseResult.java` — existing timing record
- `memory-seeding/src/test/java/.../DarwinGestationTest.java` — integration test
- #1370 — epic: end-to-end pipeline cycle
- #1374 — re-ingestion and convergence
- #1382 — gestation idempotency
- #1383 — polishing loop design

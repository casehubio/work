# Concern Management Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use
> subagent-driven-development (recommended) or executing-plans to
> implement this plan task-by-task. Each task follows TDD
> (test-driven-development) and uses ide-tooling for structural
> editing. Steps use checkbox (`- [ ]`) syntax for tracking.

**Spec:** `docs/specs/issue-1373-concern-management/2026-12-13-concern-management-design.md`
**Focal issue:** #1373 — Concern management
**Issue group:** #1373

**Goal:** Persistent concern tracking for unresolvable quality remediation
outcomes, with human review workflow and automated application.

**Architecture:** Concerns are MindMap nodes in a `concern-registry`
subgraph. `QualityRemediationPhase` writes concerns via a `ConcernWriter`
collaborator. `ConcernApplicationPhase` (priority 49) applies ACCEPTED
concerns before inspection. `QualityInspectionPhase` suppresses REJECTED
findings.

**Tech Stack:** Java 21, Quarkus 3.39.3, MindMap store SPI

## Global Constraints

- `cognition-api` has zero Quarkus dependency — plain Java records only
- `mindmap-intelligence` depends on `cognition-api` and `mindmap-api`
- CDI decorator priority ordering: lower number = runs earlier
- Use `SubgraphUtils.ensureSubgraph()` for subgraph creation (idempotent)
- Use `NodeUpdate.empty().withPropertiesToSet()` for property updates
- Use `store.eraseNode()` for node deletion (cascading)
- Use `store.mergeNodes()` for node merging

---

## Batch 1: Data Model — concern types in cognition-api

### Task 1: Concern data model records and enums

**Files:**
- Create: `cognition-api/src/main/java/io/casehub/neocortex/cognition/inspection/ConcernStatus.java`
- Create: `cognition-api/src/main/java/io/casehub/neocortex/cognition/inspection/ConcernRecommendation.java`
- Create: `cognition-api/src/main/java/io/casehub/neocortex/cognition/inspection/ConcernIdentity.java`
- Create: `cognition-api/src/main/java/io/casehub/neocortex/cognition/inspection/Concern.java`
- Create: `cognition-api/src/main/java/io/casehub/neocortex/cognition/inspection/ConcernSnapshot.java`
- Create: `cognition-api/src/main/java/io/casehub/neocortex/cognition/inspection/ConcernEntry.java`
- Test: `cognition-api/src/test/java/io/casehub/neocortex/cognition/inspection/ConcernTest.java`

**Interfaces:**
- Consumes: `FindingCategory` (existing enum)
- Produces: `ConcernStatus`, `ConcernRecommendation`, `ConcernIdentity`, `Concern`, `ConcernSnapshot`, `ConcernEntry` — used by all subsequent tasks

- [ ] **Step 1: Write failing tests for concern data model**

```java
package io.casehub.neocortex.cognition.inspection;

import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConcernTest {

    @Test
    void concernIdentityDeterministicId() {
        var id1 = new ConcernIdentity(FindingCategory.ORPHANED_NODE,
                new TreeSet<>(Set.of("node-1", "node-2")), "desc".hashCode());
        var id2 = new ConcernIdentity(FindingCategory.ORPHANED_NODE,
                new TreeSet<>(Set.of("node-2", "node-1")), "desc".hashCode());
        assertThat(id1.concernId()).isEqualTo(id2.concernId());
    }

    @Test
    void concernIdentityDifferentDescriptionHashesDiffer() {
        var id1 = new ConcernIdentity(FindingCategory.KNOWLEDGE_GAP,
                new TreeSet<>(Set.of("node-1")), "missing birth date".hashCode());
        var id2 = new ConcernIdentity(FindingCategory.KNOWLEDGE_GAP,
                new TreeSet<>(Set.of("node-1")), "missing nationality".hashCode());
        assertThat(id1.concernId()).isNotEqualTo(id2.concernId());
    }

    @Test
    void concernIdentityDifferentCategoriesDiffer() {
        var id1 = new ConcernIdentity(FindingCategory.ORPHANED_NODE,
                new TreeSet<>(Set.of("node-1")), "desc".hashCode());
        var id2 = new ConcernIdentity(FindingCategory.NOISE_NODE,
                new TreeSet<>(Set.of("node-1")), "desc".hashCode());
        assertThat(id1.concernId()).isNotEqualTo(id2.concernId());
    }

    @Test
    void concernRecordRejectsNulls() {
        assertThatThrownBy(() -> new Concern(null, FindingCategory.ORPHANED_NODE,
                ConcernStatus.OPEN, ConcernRecommendation.REMOVE_NODE,
                "desc", "question", "response", List.of("n1"),
                Map.of(), Instant.now(), Instant.now()))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void concernRecordDefensiveCopies() {
        var ids = new ArrayList<>(List.of("n1"));
        var ctx = new HashMap<>(Map.of("k", "v"));
        var concern = new Concern("c1", FindingCategory.ORPHANED_NODE,
                ConcernStatus.OPEN, ConcernRecommendation.REMOVE_NODE,
                "desc", "question", "response", ids, ctx,
                Instant.now(), Instant.now());
        ids.add("n2");
        ctx.put("k2", "v2");
        assertThat(concern.affectedEntityIds()).hasSize(1);
        assertThat(concern.context()).hasSize(1);
    }

    @Test
    void concernStatusTerminalStates() {
        assertThat(ConcernStatus.APPLIED.isTerminal()).isTrue();
        assertThat(ConcernStatus.REJECTED.isTerminal()).isTrue();
        assertThat(ConcernStatus.OPEN.isTerminal()).isFalse();
        assertThat(ConcernStatus.REVIEWED.isTerminal()).isFalse();
        assertThat(ConcernStatus.ACCEPTED.isTerminal()).isFalse();
    }

    @Test
    void concernSnapshotDefensiveCopy() {
        var entries = new ArrayList<>(List.of(
                new ConcernEntry("c1", ConcernStatus.OPEN,
                        ConcernRecommendation.REMOVE_NODE)));
        var snapshot = new ConcernSnapshot("tenant", Instant.now(), entries);
        entries.add(new ConcernEntry("c2", ConcernStatus.OPEN,
                ConcernRecommendation.KEEP_WITH_CAVEAT));
        assertThat(snapshot.entries()).hasSize(1);
    }
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `mvn test -pl cognition-api -Dtest=ConcernTest -Dsurefire.failIfNoSpecifiedTests=false`
Expected: compilation errors — types don't exist yet

- [ ] **Step 3: Implement ConcernStatus enum**

```java
package io.casehub.neocortex.cognition.inspection;

public enum ConcernStatus {
    OPEN,
    REVIEWED,
    ACCEPTED,
    REJECTED,
    APPLIED;

    public boolean isTerminal() {
        return this == APPLIED || this == REJECTED;
    }
}
```

- [ ] **Step 4: Implement ConcernRecommendation enum**

```java
package io.casehub.neocortex.cognition.inspection;

public enum ConcernRecommendation {
    REMOVE_NODE,
    KEEP_WITH_CAVEAT,
    NEEDS_HUMAN_JUDGMENT
}
```

- [ ] **Step 5: Implement ConcernIdentity record**

```java
package io.casehub.neocortex.cognition.inspection;

import java.util.Objects;
import java.util.SortedSet;

public record ConcernIdentity(
        FindingCategory category,
        SortedSet<String> entityIds,
        int descriptionHash
) {
    public ConcernIdentity {
        Objects.requireNonNull(category, "category");
        Objects.requireNonNull(entityIds, "entityIds");
    }

    public String concernId() {
        int hash = Objects.hash(category, entityIds, descriptionHash);
        return "concern-" + Integer.toHexString(hash);
    }
}
```

- [ ] **Step 6: Implement Concern record**

```java
package io.casehub.neocortex.cognition.inspection;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public record Concern(
        String concernId,
        FindingCategory category,
        ConcernStatus status,
        ConcernRecommendation recommendation,
        String description,
        String question,
        String llmResponse,
        List<String> affectedEntityIds,
        Map<String, String> context,
        Instant createdAtRun,
        Instant lastUpdatedAtRun
) {
    public Concern {
        Objects.requireNonNull(concernId, "concernId");
        Objects.requireNonNull(category, "category");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(recommendation, "recommendation");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(question, "question");
        Objects.requireNonNull(llmResponse, "llmResponse");
        affectedEntityIds = List.copyOf(affectedEntityIds);
        context = Map.copyOf(context);
        Objects.requireNonNull(createdAtRun, "createdAtRun");
        Objects.requireNonNull(lastUpdatedAtRun, "lastUpdatedAtRun");
    }
}
```

- [ ] **Step 7: Implement ConcernEntry and ConcernSnapshot records**

```java
// ConcernEntry.java
package io.casehub.neocortex.cognition.inspection;

import java.util.Objects;

public record ConcernEntry(
        String concernId,
        ConcernStatus status,
        ConcernRecommendation recommendation
) {
    public ConcernEntry {
        Objects.requireNonNull(concernId, "concernId");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(recommendation, "recommendation");
    }
}
```

```java
// ConcernSnapshot.java
package io.casehub.neocortex.cognition.inspection;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

public record ConcernSnapshot(
        String tenantId,
        Instant runTimestamp,
        List<ConcernEntry> entries
) {
    public ConcernSnapshot {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(runTimestamp, "runTimestamp");
        entries = List.copyOf(entries);
    }
}
```

- [ ] **Step 8: Run tests to verify they pass**

Run: `mvn test -pl cognition-api -Dtest=ConcernTest`
Expected: all 6 tests PASS

- [ ] **Step 9: Add SubgraphTypes.CONCERN_REGISTRY constant**

Modify: `mindmap-api/src/main/java/io/casehub/neocortex/mindmap/SubgraphTypes.java`

Add after `COGNITIVE_SCHEMA`:
```java
public static final String CONCERN_REGISTRY = "concern-registry";
```

- [ ] **Step 10: Add ConsolidationArtifact variants**

Modify: `mindmap-api/src/main/java/io/casehub/neocortex/mindmap/ConsolidationArtifact.java`

Add before the closing brace:
```java
record ConcernRaised(String tenantId, int newConcerns, int updatedConcerns,
                     int skippedConcerns, Instant timestamp)
        implements ConsolidationArtifact {}

record ConcernApplied(String tenantId, int applied, int skipped,
                      Instant timestamp)
        implements ConsolidationArtifact {}
```

- [ ] **Step 11: Compile all modules to verify no breakage**

Run: `mvn compile -pl cognition-api,mindmap-api`
Expected: BUILD SUCCESS

- [ ] **Step 12: Commit**

```
wip(feat): concern data model — ConcernStatus, ConcernRecommendation, ConcernIdentity, Concern, ConcernSnapshot Refs #1373
```

---

## Batch 2: ConcernWriter — writing concerns from remediation

### Task 2: ConcernWriter collaborator and integration with QualityRemediationPhase

**Files:**
- Create: `mindmap-intelligence/src/main/java/io/casehub/neocortex/mindmap/intelligence/consolidation/ConcernWriter.java`
- Create: `mindmap-intelligence/src/main/java/io/casehub/neocortex/mindmap/intelligence/consolidation/ConcernSnapshotConfig.java`
- Create: `mindmap-intelligence/src/main/java/io/casehub/neocortex/mindmap/intelligence/consolidation/ConcernSnapshotDepth.java`
- Modify: `mindmap-intelligence/src/main/java/io/casehub/neocortex/mindmap/intelligence/consolidation/QualityRemediationPhase.java`
- Modify: `mindmap-intelligence/src/main/java/io/casehub/neocortex/mindmap/intelligence/consolidation/InceptionConsolidationFactory.java`
- Test: `mindmap-intelligence/src/test/java/io/casehub/neocortex/mindmap/intelligence/consolidation/ConcernWriterTest.java`

**Interfaces:**
- Consumes: `Concern`, `ConcernIdentity`, `ConcernStatus`, `ConcernRecommendation`, `ConcernSnapshot`, `ConcernEntry`, `SubgraphTypes.CONCERN_REGISTRY`, `RemediationResult`, `RemediationOutcome`, `FindingCategory`, `MindMapStore`, `NodeInput`, `NodeUpdate`, `SubgraphUtils.ensureSubgraph()`
- Produces: `ConcernWriter.writeConcerns(List<RemediationResult>, String tenantId, Instant runTimestamp)` — called by `QualityRemediationPhase` after classifying outcomes. `ConcernWriter.loadExistingConcerns(String tenantId)` — returns `Map<String, Concern>` keyed by concernId. `ConcernSnapshotConfig`, `ConcernSnapshotDepth`.

- [ ] **Step 1: Write failing tests for ConcernWriter**

```java
package io.casehub.neocortex.mindmap.intelligence.consolidation;

import io.casehub.neocortex.cognition.inspection.*;
import io.casehub.neocortex.mindmap.MindMapQuery;
import io.casehub.neocortex.mindmap.SubgraphTypes;
import io.casehub.neocortex.mindmap.inmem.InMemoryMindMapStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ConcernWriterTest {

    private static final String TENANT = "test-tenant";
    private InMemoryMindMapStore store;
    private ConcernWriter writer;

    @BeforeEach
    void setUp() {
        store = new InMemoryMindMapStore();
        writer = new ConcernWriter(store,
                new ConcernSnapshotConfig(ConcernSnapshotDepth.FULL, 10));
    }

    @Test
    void writesNewConcernForUnresolvableResult() {
        var finding = new InspectionFinding(
                FindingCategory.KNOWLEDGE_GAP, InspectionSeverity.MEDIUM,
                "Missing birth date for Darwin",
                List.of("node-1"), "What is Darwin's birth date?",
                Map.of("entityName", "Darwin"));
        var result = new RemediationResult(finding,
                RemediationOutcome.UNRESOLVABLE, 0, 0, "LLM could not resolve");

        var report = writer.writeConcerns(List.of(result), TENANT, Instant.now());

        assertThat(report.newConcerns()).isEqualTo(1);
        var concerns = writer.loadExistingConcerns(TENANT);
        assertThat(concerns).hasSize(1);
        var concern = concerns.values().iterator().next();
        assertThat(concern.status()).isEqualTo(ConcernStatus.OPEN);
        assertThat(concern.recommendation()).isEqualTo(ConcernRecommendation.KEEP_WITH_CAVEAT);
    }

    @Test
    void writesRemoveNodeForRemovalRecommendedNoise() {
        var finding = new InspectionFinding(
                FindingCategory.NOISE_NODE, InspectionSeverity.LOW,
                "Noise node",
                List.of("node-1"), "Is X a distinct entity?",
                Map.of("entityName", "X"));
        var result = new RemediationResult(finding,
                RemediationOutcome.REMOVAL_RECOMMENDED, 0, 0, "Flagged");

        writer.writeConcerns(List.of(result), TENANT, Instant.now());

        var concerns = writer.loadExistingConcerns(TENANT);
        assertThat(concerns.values().iterator().next().recommendation())
                .isEqualTo(ConcernRecommendation.REMOVE_NODE);
    }

    @Test
    void deduplicatesExistingOpenConcern() {
        var finding = new InspectionFinding(
                FindingCategory.ORPHANED_NODE, InspectionSeverity.MEDIUM,
                "Orphan", List.of("node-1"), "Who is X?",
                Map.of("entityName", "X"));
        var result = new RemediationResult(finding,
                RemediationOutcome.UNRESOLVABLE, 0, 0, "LLM could not resolve");

        var now = Instant.now();
        writer.writeConcerns(List.of(result), TENANT, now);
        var later = now.plusSeconds(3600);
        var report = writer.writeConcerns(List.of(result), TENANT, later);

        assertThat(report.newConcerns()).isEqualTo(0);
        assertThat(report.updatedConcerns()).isEqualTo(1);
        var concerns = writer.loadExistingConcerns(TENANT);
        assertThat(concerns).hasSize(1);
    }

    @Test
    void skipsResolvedOutcomes() {
        var finding = new InspectionFinding(
                FindingCategory.ORPHANED_NODE, InspectionSeverity.MEDIUM,
                "Orphan", List.of("node-1"), "Who is X?",
                Map.of("entityName", "X"));
        var result = new RemediationResult(finding,
                RemediationOutcome.RESOLVED, 1, 2, "Applied");

        var report = writer.writeConcerns(List.of(result), TENANT, Instant.now());

        assertThat(report.newConcerns()).isEqualTo(0);
        assertThat(report.skippedConcerns()).isEqualTo(1);
    }

    @Test
    void skipsTerminalConcerns() {
        var finding = new InspectionFinding(
                FindingCategory.ORPHANED_NODE, InspectionSeverity.MEDIUM,
                "Orphan", List.of("node-1"), "Who is X?",
                Map.of("entityName", "X"));
        var result = new RemediationResult(finding,
                RemediationOutcome.UNRESOLVABLE, 0, 0, "LLM could not resolve");

        writer.writeConcerns(List.of(result), TENANT, Instant.now());

        // Manually set concern to REJECTED
        var concerns = writer.loadExistingConcerns(TENANT);
        var concern = concerns.values().iterator().next();
        var nodes = store.search(MindMapQuery.of(TENANT, 100)
                .withType(SubgraphTypes.CONCERN_REGISTRY));
        for (var node : nodes) {
            if (node.name().equals("concern:" + concern.concernId())) {
                store.updateNode(node.id(),
                        io.casehub.neocortex.mindmap.NodeUpdate.empty()
                                .withPropertiesToSet(Map.of("status", "REJECTED")),
                        TENANT);
            }
        }

        var report = writer.writeConcerns(List.of(result), TENANT, Instant.now());
        assertThat(report.skippedConcerns()).isEqualTo(1);
    }

    @Test
    void writesSnapshotSentinelInFullMode() {
        var finding = new InspectionFinding(
                FindingCategory.ORPHANED_NODE, InspectionSeverity.MEDIUM,
                "Orphan", List.of("node-1"), "Who is X?",
                Map.of("entityName", "X"));
        var result = new RemediationResult(finding,
                RemediationOutcome.UNRESOLVABLE, 0, 0, "Cannot resolve");

        writer.writeConcerns(List.of(result), TENANT, Instant.now());

        var allNodes = store.search(MindMapQuery.of(TENANT, 1000)
                .withType(SubgraphTypes.CONCERN_REGISTRY));
        var sentinels = allNodes.stream()
                .filter(n -> n.name().startsWith("_concern-snapshot-"))
                .toList();
        assertThat(sentinels).hasSize(1);
    }

    @Test
    void noSnapshotInCurrentOnlyMode() {
        store = new InMemoryMindMapStore();
        writer = new ConcernWriter(store,
                new ConcernSnapshotConfig(ConcernSnapshotDepth.CURRENT_ONLY, 10));

        var finding = new InspectionFinding(
                FindingCategory.ORPHANED_NODE, InspectionSeverity.MEDIUM,
                "Orphan", List.of("node-1"), "Who is X?",
                Map.of("entityName", "X"));
        var result = new RemediationResult(finding,
                RemediationOutcome.UNRESOLVABLE, 0, 0, "Cannot resolve");

        writer.writeConcerns(List.of(result), TENANT, Instant.now());

        var allNodes = store.search(MindMapQuery.of(TENANT, 1000)
                .withType(SubgraphTypes.CONCERN_REGISTRY));
        var sentinels = allNodes.stream()
                .filter(n -> n.name().startsWith("_concern-snapshot-"))
                .toList();
        assertThat(sentinels).isEmpty();
    }
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `mvn test -pl mindmap-intelligence -Dtest=ConcernWriterTest -Dsurefire.failIfNoSpecifiedTests=false`
Expected: compilation errors — ConcernWriter doesn't exist

- [ ] **Step 3: Implement ConcernSnapshotDepth and ConcernSnapshotConfig**

```java
// ConcernSnapshotDepth.java
package io.casehub.neocortex.mindmap.intelligence.consolidation;

public enum ConcernSnapshotDepth {
    FULL,
    CURRENT_ONLY
}
```

```java
// ConcernSnapshotConfig.java
package io.casehub.neocortex.mindmap.intelligence.consolidation;

public record ConcernSnapshotConfig(
    ConcernSnapshotDepth depth,
    int maxSnapshotRetention
) {
    public ConcernSnapshotConfig {
        if (maxSnapshotRetention < 1) {
            throw new IllegalArgumentException("maxSnapshotRetention must be >= 1");
        }
    }
}
```

- [ ] **Step 4: Implement ConcernWriter**

The `ConcernWriter` class handles:
- Mapping `RemediationOutcome` + `FindingCategory` → `ConcernRecommendation`
- Creating/updating concern nodes in the concern-registry subgraph
- Deduplication via `ConcernIdentity`
- Snapshot sentinel writing with retention pruning
- Loading existing concerns from the store

```java
package io.casehub.neocortex.mindmap.intelligence.consolidation;

import io.casehub.neocortex.cognition.inspection.*;
import io.casehub.neocortex.mindmap.*;
import io.casehub.neocortex.mindmap.intelligence.SubgraphUtils;

import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

public class ConcernWriter {

    private final MindMapStore store;
    private final ConcernSnapshotConfig config;

    public ConcernWriter(MindMapStore store, ConcernSnapshotConfig config) {
        this.store = Objects.requireNonNull(store);
        this.config = Objects.requireNonNull(config);
    }

    public record WriteReport(int newConcerns, int updatedConcerns, int skippedConcerns) {}

    public WriteReport writeConcerns(List<RemediationResult> results,
                                      String tenantId, Instant runTimestamp) {
        Map<String, Concern> existing = loadExistingConcerns(tenantId);
        int created = 0, updated = 0, skipped = 0;

        for (var result : results) {
            if (result.outcome() == RemediationOutcome.RESOLVED
                || result.outcome() == RemediationOutcome.PARTIALLY_RESOLVED) {
                skipped++;
                continue;
            }

            var identity = identityFor(result.finding());
            String cid = identity.concernId();

            if (existing.containsKey(cid)) {
                var ex = existing.get(cid);
                if (ex.status().isTerminal()) {
                    skipped++;
                } else {
                    updateConcernTimestamp(cid, runTimestamp, tenantId);
                    updated++;
                }
                continue;
            }

            var recommendation = mapRecommendation(result.outcome(),
                    result.finding().category());
            createConcernNode(cid, result.finding(), recommendation,
                    result.reason(), identity.descriptionHash(),
                    runTimestamp, tenantId);
            created++;
        }

        if (config.depth() == ConcernSnapshotDepth.FULL) {
            writeSnapshot(tenantId, runTimestamp);
        }

        return new WriteReport(created, updated, skipped);
    }

    public Map<String, Concern> loadExistingConcerns(String tenantId) {
        var nodes = store.search(MindMapQuery.of(tenantId, 10_000)
                .withType(SubgraphTypes.CONCERN_REGISTRY));
        Map<String, Concern> concerns = new LinkedHashMap<>();
        for (var node : nodes) {
            if (node.name().startsWith("_concern-snapshot-")) continue;
            if (!node.name().startsWith("concern:")) continue;
            var concern = fromNode(node);
            if (concern != null) concerns.put(concern.concernId(), concern);
        }
        return concerns;
    }

    static ConcernIdentity identityFor(InspectionFinding finding) {
        return new ConcernIdentity(
                finding.category(),
                new TreeSet<>(finding.affectedEntities()),
                finding.description().hashCode());
    }

    static ConcernRecommendation mapRecommendation(RemediationOutcome outcome,
                                                     FindingCategory category) {
        if (outcome == RemediationOutcome.REMOVAL_RECOMMENDED) {
            return switch (category) {
                case NOISE_NODE, ORPHANED_NODE -> ConcernRecommendation.REMOVE_NODE;
                default -> ConcernRecommendation.NEEDS_HUMAN_JUDGMENT;
            };
        }
        return switch (category) {
            case KNOWLEDGE_GAP -> ConcernRecommendation.KEEP_WITH_CAVEAT;
            case UNRESOLVED_CONTRADICTION -> ConcernRecommendation.NEEDS_HUMAN_JUDGMENT;
            default -> ConcernRecommendation.NEEDS_HUMAN_JUDGMENT;
        };
    }

    private void createConcernNode(String concernId, InspectionFinding finding,
                                    ConcernRecommendation recommendation,
                                    String llmResponse, int descriptionHash,
                                    Instant runTimestamp, String tenantId) {
        String sgId = SubgraphUtils.ensureSubgraph(store,
                SubgraphTypes.CONCERN_REGISTRY, tenantId);

        Map<String, String> props = new LinkedHashMap<>();
        props.put("category", finding.category().name());
        props.put("status", ConcernStatus.OPEN.name());
        props.put("recommendation", recommendation.name());
        props.put("description", finding.description());
        props.put("question", finding.question());
        props.put("llm-response", llmResponse);
        props.put("affected-entity-ids",
                String.join(",", finding.affectedEntities()));
        props.put("description-hash", String.valueOf(descriptionHash));
        props.put("created-at-run", runTimestamp.toString());
        props.put("last-updated-at-run", runTimestamp.toString());
        props.put("source", "quality-remediation");

        for (var ctx : finding.context().entrySet()) {
            props.put("ctx-" + ctx.getKey(), ctx.getValue());
        }

        store.addNode(NodeInput.of("concern:" + concernId, sgId)
                .withProperties(props)
                .withProvenance("quality-remediation"), tenantId);
    }

    private void updateConcernTimestamp(String concernId, Instant runTimestamp,
                                         String tenantId) {
        var nodes = store.search(MindMapQuery.of(tenantId, 10_000)
                .withType(SubgraphTypes.CONCERN_REGISTRY));
        for (var node : nodes) {
            if (node.name().equals("concern:" + concernId)) {
                store.updateNode(node.id(),
                        NodeUpdate.empty().withPropertiesToSet(
                                Map.of("last-updated-at-run", runTimestamp.toString())),
                        tenantId);
                return;
            }
        }
    }

    private void writeSnapshot(String tenantId, Instant runTimestamp) {
        Map<String, Concern> concerns = loadExistingConcerns(tenantId);
        String sgId = SubgraphUtils.ensureSubgraph(store,
                SubgraphTypes.CONCERN_REGISTRY, tenantId);

        Map<String, String> props = new LinkedHashMap<>();
        props.put("run-timestamp", runTimestamp.toString());
        props.put("concern-count", String.valueOf(concerns.size()));
        int i = 0;
        for (var concern : concerns.values()) {
            props.put("entry-" + i + "-id", concern.concernId());
            props.put("entry-" + i + "-status", concern.status().name());
            props.put("entry-" + i + "-recommendation", concern.recommendation().name());
            i++;
        }

        store.addNode(NodeInput.of("_concern-snapshot-" + runTimestamp, sgId)
                .withProperties(props)
                .withProvenance("concern-snapshot"), tenantId);

        pruneOldSnapshots(tenantId);
    }

    private void pruneOldSnapshots(String tenantId) {
        var nodes = store.search(MindMapQuery.of(tenantId, 10_000)
                .withType(SubgraphTypes.CONCERN_REGISTRY));
        var snapshots = nodes.stream()
                .filter(n -> n.name().startsWith("_concern-snapshot-"))
                .sorted(Comparator.comparing(MindMapNode::name))
                .collect(Collectors.toList());

        while (snapshots.size() > config.maxSnapshotRetention()) {
            store.eraseNode(snapshots.removeFirst().id(), tenantId);
        }
    }

    private static Concern fromNode(MindMapNode node) {
        var props = node.properties();
        String categoryStr = props.get("category");
        String statusStr = props.get("status");
        String recStr = props.get("recommendation");
        if (categoryStr == null || statusStr == null || recStr == null) return null;

        String concernId = node.name().substring("concern:".length());
        Map<String, String> context = new LinkedHashMap<>();
        for (var entry : props.entrySet()) {
            if (entry.getKey().startsWith("ctx-")) {
                context.put(entry.getKey().substring(4), entry.getValue());
            }
        }

        return new Concern(
                concernId,
                FindingCategory.valueOf(categoryStr),
                ConcernStatus.valueOf(statusStr),
                ConcernRecommendation.valueOf(recStr),
                props.getOrDefault("description", ""),
                props.getOrDefault("question", ""),
                props.getOrDefault("llm-response", ""),
                props.containsKey("affected-entity-ids")
                        ? List.of(props.get("affected-entity-ids").split(","))
                        : List.of(),
                context,
                Instant.parse(props.getOrDefault("created-at-run", Instant.EPOCH.toString())),
                Instant.parse(props.getOrDefault("last-updated-at-run", Instant.EPOCH.toString()))
        );
    }
}
```

- [ ] **Step 5: Modify QualityRemediationPhase to accept optional ConcernWriter**

Add a `ConcernWriter` field and an overloaded constructor. At the end of `remediate()`, if `concernWriter != null`, call `writeConcerns()` and produce a `ConcernRaised` artifact.

Modify `QualityRemediationPhase.java`:
- Add field: `private final ConcernWriter concernWriter;`
- Add to both constructors: `this.concernWriter = null;` (backward-compatible default)
- Add new constructor overload accepting `ConcernWriter`
- At the end of `remediate()`, after the existing `RemediationCompleted` artifact, add concern writing logic

- [ ] **Step 6: Update InceptionConsolidationFactory**

Add overloaded `qualityRemediation()` that accepts a `ConcernWriter`:

```java
public static QualityRemediationPhase qualityRemediation(
        QualityInspectionPhase inspection, MindMapStore store,
        MindMapExtractor extractor, ConcernWriter concernWriter) {
    return new QualityRemediationPhase(inspection, store, extractor,
            new QualityRemediationConfig(20, InspectionSeverity.MEDIUM),
            concernWriter);
}
```

- [ ] **Step 7: Run tests to verify they pass**

Run: `mvn test -pl mindmap-intelligence -Dtest=ConcernWriterTest`
Expected: all 7 tests PASS

- [ ] **Step 8: Run existing QualityRemediationPhaseTest to verify no regression**

Run: `mvn test -pl mindmap-intelligence -Dtest=QualityRemediationPhaseTest`
Expected: all existing tests PASS

- [ ] **Step 9: Commit**

```
wip(feat): ConcernWriter — write concerns from remediation outcomes, snapshot versioning Refs #1373
```

---

## Batch 3: ConcernApplicationPhase and inspection suppression

### Task 3: ConcernApplicationPhase — apply accepted concerns

**Files:**
- Create: `mindmap-intelligence/src/main/java/io/casehub/neocortex/mindmap/intelligence/consolidation/ConcernApplicationPhase.java`
- Modify: `mindmap-intelligence/src/main/java/io/casehub/neocortex/mindmap/intelligence/consolidation/InceptionConsolidationFactory.java`
- Test: `mindmap-intelligence/src/test/java/io/casehub/neocortex/mindmap/intelligence/consolidation/ConcernApplicationPhaseTest.java`

**Interfaces:**
- Consumes: `ConcernWriter.loadExistingConcerns()`, `Concern`, `ConcernStatus`, `ConcernRecommendation`, `MindMapStore.eraseNode()`, `MindMapStore.updateNode()`, `SubgraphTypes.CONCERN_REGISTRY`, `ConsolidationArtifact.ConcernApplied`
- Produces: `ConcernApplicationPhase` as a `ConsolidationPhase` at priority 49

- [ ] **Step 1: Write failing tests**

```java
package io.casehub.neocortex.mindmap.intelligence.consolidation;

import io.casehub.neocortex.cognition.inspection.*;
import io.casehub.neocortex.mindmap.*;
import io.casehub.neocortex.mindmap.inmem.InMemoryMindMapStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ConcernApplicationPhaseTest {

    private static final String TENANT = "test-tenant";
    private InMemoryMindMapStore store;
    private ConcernWriter writer;
    private ConcernApplicationPhase phase;

    @BeforeEach
    void setUp() {
        store = new InMemoryMindMapStore();
        var config = new ConcernSnapshotConfig(ConcernSnapshotDepth.CURRENT_ONLY, 10);
        writer = new ConcernWriter(store, config);
        phase = new ConcernApplicationPhase(store, writer);
    }

    @Test
    void nameIsConcernApplication() {
        assertThat(phase.name()).isEqualTo("concern-application");
    }

    @Test
    void appliesAcceptedRemoveNodeConcern() {
        // Create an entity node
        String sgId = store.createSubgraph(
                new SubgraphInput("persons", "person", null), TENANT);
        String nodeId = store.addNode(NodeInput.of("NoiseEntity", sgId), TENANT);

        // Create a concern for it
        var finding = new InspectionFinding(
                FindingCategory.NOISE_NODE, InspectionSeverity.LOW,
                "Noise", List.of(nodeId), "Is X distinct?",
                Map.of("entityName", "NoiseEntity"));
        var result = new RemediationResult(finding,
                RemediationOutcome.REMOVAL_RECOMMENDED, 0, 0, "Flagged");
        writer.writeConcerns(List.of(result), TENANT, Instant.now());

        // Set concern to ACCEPTED
        setConcernStatus(nodeId, ConcernStatus.ACCEPTED);

        // Run the phase
        phase.beginTick();
        phase.run(TENANT, List.of());

        // Entity should be erased
        assertThat(store.getNode(nodeId, TENANT)).isNull();

        // Concern should be APPLIED
        var concerns = writer.loadExistingConcerns(TENANT);
        var concern = concerns.values().iterator().next();
        assertThat(concern.status()).isEqualTo(ConcernStatus.APPLIED);

        // Artifact produced
        var artifacts = phase.artifacts();
        assertThat(artifacts).hasSize(1);
        assertThat(artifacts.getFirst())
                .isInstanceOf(ConsolidationArtifact.ConcernApplied.class);
    }

    @Test
    void appliesKeepWithCaveat() {
        String sgId = store.createSubgraph(
                new SubgraphInput("persons", "person", null), TENANT);
        String nodeId = store.addNode(NodeInput.of("GapEntity", sgId), TENANT);

        var finding = new InspectionFinding(
                FindingCategory.KNOWLEDGE_GAP, InspectionSeverity.MEDIUM,
                "Missing birth date", List.of(nodeId), "What is the birth date?",
                Map.of("entityName", "GapEntity"));
        var result = new RemediationResult(finding,
                RemediationOutcome.UNRESOLVABLE, 0, 0, "Cannot resolve");
        writer.writeConcerns(List.of(result), TENANT, Instant.now());

        setConcernStatus(nodeId, ConcernStatus.ACCEPTED);

        phase.beginTick();
        phase.run(TENANT, List.of());

        var node = store.getNode(nodeId, TENANT);
        assertThat(node).isNotNull();
        assertThat(node.property("caveat")).isPresent();
        assertThat(node.property("caveat").get())
                .contains("KNOWLEDGE_GAP");
    }

    @Test
    void skipsOpenConcerns() {
        String sgId = store.createSubgraph(
                new SubgraphInput("persons", "person", null), TENANT);
        String nodeId = store.addNode(NodeInput.of("Entity", sgId), TENANT);

        var finding = new InspectionFinding(
                FindingCategory.NOISE_NODE, InspectionSeverity.LOW,
                "Noise", List.of(nodeId), "Is X distinct?",
                Map.of("entityName", "Entity"));
        var result = new RemediationResult(finding,
                RemediationOutcome.REMOVAL_RECOMMENDED, 0, 0, "Flagged");
        writer.writeConcerns(List.of(result), TENANT, Instant.now());

        // Don't set to ACCEPTED — leave as OPEN
        phase.beginTick();
        phase.run(TENANT, List.of());

        // Entity should still exist
        assertThat(store.getNode(nodeId, TENANT)).isNotNull();
    }

    @Test
    void skipsStaleAcceptedConcerns() {
        // Create concern for a non-existent entity
        var finding = new InspectionFinding(
                FindingCategory.NOISE_NODE, InspectionSeverity.LOW,
                "Noise", List.of("deleted-node-id"), "Is X distinct?",
                Map.of("entityName", "Deleted"));
        var result = new RemediationResult(finding,
                RemediationOutcome.REMOVAL_RECOMMENDED, 0, 0, "Flagged");
        writer.writeConcerns(List.of(result), TENANT, Instant.now());

        // Set to ACCEPTED
        var concerns = writer.loadExistingConcerns(TENANT);
        var concernId = concerns.values().iterator().next().concernId();
        var nodes = store.search(MindMapQuery.of(TENANT, 100)
                .withType(SubgraphTypes.CONCERN_REGISTRY));
        for (var node : nodes) {
            if (node.name().equals("concern:" + concernId)) {
                store.updateNode(node.id(),
                        NodeUpdate.empty().withPropertiesToSet(
                                Map.of("status", "ACCEPTED")),
                        TENANT);
            }
        }

        phase.beginTick();
        phase.run(TENANT, List.of());

        // Should have marked as stale, not crashed
        var updatedConcerns = writer.loadExistingConcerns(TENANT);
        var updated = updatedConcerns.values().iterator().next();
        assertThat(updated.status()).isEqualTo(ConcernStatus.ACCEPTED);
    }

    private void setConcernStatus(String affectedNodeId, ConcernStatus status) {
        var concerns = writer.loadExistingConcerns(TENANT);
        for (var concern : concerns.values()) {
            if (concern.affectedEntityIds().contains(affectedNodeId)) {
                var nodes = store.search(MindMapQuery.of(TENANT, 100)
                        .withType(SubgraphTypes.CONCERN_REGISTRY));
                for (var node : nodes) {
                    if (node.name().equals("concern:" + concern.concernId())) {
                        store.updateNode(node.id(),
                                NodeUpdate.empty().withPropertiesToSet(
                                        Map.of("status", status.name())),
                                TENANT);
                    }
                }
            }
        }
    }
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `mvn test -pl mindmap-intelligence -Dtest=ConcernApplicationPhaseTest -Dsurefire.failIfNoSpecifiedTests=false`
Expected: compilation errors

- [ ] **Step 3: Implement ConcernApplicationPhase**

```java
package io.casehub.neocortex.mindmap.intelligence.consolidation;

import io.casehub.neocortex.cognition.inspection.*;
import io.casehub.neocortex.mindmap.*;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

@jakarta.enterprise.context.ApplicationScoped
@jakarta.annotation.Priority(49)
public class ConcernApplicationPhase implements ConsolidationPhase {

    private static final Logger LOG = Logger.getLogger(
            ConcernApplicationPhase.class.getName());

    private final MindMapStore store;
    private final ConcernWriter concernWriter;
    private final List<ConsolidationArtifact> pendingArtifacts = new ArrayList<>();

    public ConcernApplicationPhase(MindMapStore store, ConcernWriter concernWriter) {
        this.store = store;
        this.concernWriter = concernWriter;
    }

    @Override
    public String name() { return "concern-application"; }

    @Override
    public void beginTick() { pendingArtifacts.clear(); }

    @Override
    public List<ConsolidationArtifact> artifacts() {
        var result = List.copyOf(pendingArtifacts);
        pendingArtifacts.clear();
        return result;
    }

    @Override
    public void run(String tenantId, List<String> subgraphPriority) {
        var allConcerns = concernWriter.loadExistingConcerns(tenantId);
        var accepted = allConcerns.values().stream()
                .filter(c -> c.status() == ConcernStatus.ACCEPTED)
                .toList();

        if (accepted.isEmpty()) {
            pendingArtifacts.add(new ConsolidationArtifact.ConcernApplied(
                    tenantId, 0, 0, Instant.now()));
            return;
        }

        int applied = 0, skipped = 0;

        for (var concern : accepted) {
            boolean isStale = concern.affectedEntityIds().stream()
                    .allMatch(id -> store.getNode(id, tenantId) == null);

            if (isStale) {
                markStale(concern, tenantId);
                skipped++;
                continue;
            }

            try {
                applyRecommendation(concern, tenantId);
                transitionToApplied(concern, tenantId);
                applied++;
            } catch (Exception e) {
                LOG.log(Level.WARNING,
                        "Failed to apply concern " + concern.concernId(), e);
                skipped++;
            }
        }

        pendingArtifacts.add(new ConsolidationArtifact.ConcernApplied(
                tenantId, applied, skipped, Instant.now()));

        LOG.info("Concern application: " + applied + " applied, "
                + skipped + " skipped [tenant=" + tenantId + "]");
    }

    private void applyRecommendation(Concern concern, String tenantId) {
        switch (concern.recommendation()) {
            case REMOVE_NODE -> {
                for (String entityId : concern.affectedEntityIds()) {
                    if (store.getNode(entityId, tenantId) != null) {
                        store.eraseNode(entityId, tenantId);
                    }
                }
            }
            case KEEP_WITH_CAVEAT -> {
                String caveat = "[" + concern.category() + "] "
                        + concern.question();
                for (String entityId : concern.affectedEntityIds()) {
                    if (store.getNode(entityId, tenantId) != null) {
                        store.updateNode(entityId,
                                NodeUpdate.empty().withPropertiesToSet(
                                        Map.of("caveat", caveat)),
                                tenantId);
                    }
                }
            }
            case NEEDS_HUMAN_JUDGMENT -> LOG.warning(
                    "NEEDS_HUMAN_JUDGMENT concern reached ACCEPTED: "
                            + concern.concernId());
        }
    }

    private void transitionToApplied(Concern concern, String tenantId) {
        var nodes = store.search(MindMapQuery.of(tenantId, 10_000)
                .withType(SubgraphTypes.CONCERN_REGISTRY));
        for (var node : nodes) {
            if (node.name().equals("concern:" + concern.concernId())) {
                store.updateNode(node.id(),
                        NodeUpdate.empty().withPropertiesToSet(
                                Map.of("status", ConcernStatus.APPLIED.name(),
                                       "applied-at-run", Instant.now().toString())),
                        tenantId);
                return;
            }
        }
    }

    private void markStale(Concern concern, String tenantId) {
        var nodes = store.search(MindMapQuery.of(tenantId, 10_000)
                .withType(SubgraphTypes.CONCERN_REGISTRY));
        for (var node : nodes) {
            if (node.name().equals("concern:" + concern.concernId())) {
                store.updateNode(node.id(),
                        NodeUpdate.empty().withPropertiesToSet(
                                Map.of("stale", "true")),
                        tenantId);
                return;
            }
        }
    }
}
```

- [ ] **Step 4: Add factory method for ConcernApplicationPhase**

Add to `InceptionConsolidationFactory.java`:

```java
public static ConcernApplicationPhase concernApplication(
        MindMapStore store, ConcernWriter concernWriter) {
    return new ConcernApplicationPhase(store, concernWriter);
}
```

- [ ] **Step 5: Run tests to verify they pass**

Run: `mvn test -pl mindmap-intelligence -Dtest=ConcernApplicationPhaseTest`
Expected: all 4 tests PASS

- [ ] **Step 6: Commit**

```
wip(feat): ConcernApplicationPhase — apply accepted concerns before inspection Refs #1373
```

### Task 4: QualityInspectionPhase suppression of rejected concerns

**Files:**
- Modify: `mindmap-intelligence/src/main/java/io/casehub/neocortex/mindmap/intelligence/consolidation/QualityInspectionPhase.java`
- Modify: `mindmap-intelligence/src/test/java/io/casehub/neocortex/mindmap/intelligence/consolidation/QualityInspectionPhaseTest.java`

**Interfaces:**
- Consumes: `ConcernWriter.loadExistingConcerns()`, `ConcernIdentity`, `ConcernStatus`, `ConcernWriter.identityFor()`
- Produces: Modified `QualityInspectionPhase.inspect()` that filters out findings matching rejected concerns

- [ ] **Step 1: Write failing test for suppression**

Add to `QualityInspectionPhaseTest.java` (or create if it doesn't exist):

```java
@Test
void suppressesRejectedConcernFindings() {
    // Set up a noise node that would generate a finding
    String sgId = store.createSubgraph(
            new SubgraphInput("persons", "person", null), TENANT);
    String nodeId = store.addNode(NodeInput.of("NoiseEntity", sgId)
            .withConfidence(Confidence.inferred(0.1, Instant.now())), TENANT);

    // Create and reject a concern for this node
    var finding = new InspectionFinding(
            FindingCategory.NOISE_NODE, InspectionSeverity.LOW,
            "Node 'NoiseEntity' has low confidence (0.10), no corroboration",
            List.of(nodeId), "Is NoiseEntity a distinct entity?",
            Map.of("entityName", "NoiseEntity", "confidence", "0.10",
                   "mentionCount", "0", "edgeCount", "0"));
    var result = new RemediationResult(finding,
            RemediationOutcome.REMOVAL_RECOMMENDED, 0, 0, "Flagged");
    concernWriter.writeConcerns(List.of(result), TENANT, Instant.now());

    // Set concern to REJECTED
    var concerns = concernWriter.loadExistingConcerns(TENANT);
    var concernId = concerns.values().iterator().next().concernId();
    var allNodes = store.search(MindMapQuery.of(TENANT, 100)
            .withType(SubgraphTypes.CONCERN_REGISTRY));
    for (var n : allNodes) {
        if (n.name().equals("concern:" + concernId)) {
            store.updateNode(n.id(),
                    NodeUpdate.empty().withPropertiesToSet(
                            Map.of("status", "REJECTED")),
                    TENANT);
        }
    }

    // Run inspection — the noise finding should be suppressed
    var report = inspectionPhase.inspect(TENANT);
    var noiseFindings = report.findings().stream()
            .filter(f -> f.category() == FindingCategory.NOISE_NODE)
            .filter(f -> f.affectedEntities().contains(nodeId))
            .toList();
    assertThat(noiseFindings).isEmpty();
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `mvn test -pl mindmap-intelligence -Dtest=QualityInspectionPhaseTest#suppressesRejectedConcernFindings`
Expected: FAIL — finding is still generated

- [ ] **Step 3: Add ConcernWriter field and suppression logic to QualityInspectionPhase**

Add an optional `ConcernWriter` field (nullable). In `inspect()`, at the top after the empty-subgraph check, build a suppression set from rejected concerns. Then filter the `allFindings` list before building summaries.

```java
// New field
private final ConcernWriter concernWriter;

// In inspect(), after allFindings is populated and before buildSummaries:
if (concernWriter != null) {
    var rejected = concernWriter.loadExistingConcerns(tenantId).values().stream()
            .filter(c -> c.status() == ConcernStatus.REJECTED)
            .filter(c -> !"true".equals(c.context().getOrDefault("stale", "")))
            .map(c -> ConcernWriter.identityFor(new InspectionFinding(
                    c.category(), InspectionSeverity.MEDIUM,
                    c.description(), c.affectedEntityIds(), c.question(), c.context())))
            .collect(java.util.stream.Collectors.toSet());

    allFindings.removeIf(f -> rejected.contains(ConcernWriter.identityFor(f)));
}
```

Add constructor overloads that accept `ConcernWriter` and update the factory.

- [ ] **Step 4: Run test to verify it passes**

Run: `mvn test -pl mindmap-intelligence -Dtest=QualityInspectionPhaseTest#suppressesRejectedConcernFindings`
Expected: PASS

- [ ] **Step 5: Run all existing QualityInspectionPhaseTest tests**

Run: `mvn test -pl mindmap-intelligence -Dtest=QualityInspectionPhaseTest`
Expected: all existing tests PASS (backward-compatible — ConcernWriter is null by default)

- [ ] **Step 6: Commit**

```
wip(feat): QualityInspectionPhase — suppress rejected concern findings Refs #1373
```

---

## Batch 4: Integration and test gate

### Task 5: DarwinGestationTest concern gate and full pipeline wiring

**Files:**
- Modify: `memory-seeding/src/test/java/io/casehub/neocortex/memory/seeding/engram/DarwinGestationTest.java`

**Interfaces:**
- Consumes: `ConcernWriter`, `ConcernApplicationPhase`, `ConcernSnapshotConfig`, `InceptionConsolidationFactory.concernApplication()`, `InceptionConsolidationFactory.qualityRemediation()` (overload with ConcernWriter)

- [ ] **Step 1: Write failing test for concern lifecycle**

Add a `@Nested` test class inside `DarwinGestationTest` that tests the
concern lifecycle with programmatically seeded concerns:

```java
@Nested
class ConcernLifecycle {

    @Test
    void concernApplicationRemovesAcceptedNoiseNode() {
        // Create a noise node
        String sgId = mindMap.listSubgraphs(TENANT).stream()
                .filter(s -> "person".equals(s.type()))
                .map(MindMapSubgraph::id).findFirst().orElseThrow();
        String noiseId = mindMap.addNode(
                NodeInput.of("TestNoise", sgId)
                        .withConfidence(Confidence.inferred(0.05, Instant.now())),
                TENANT);

        var config = new ConcernSnapshotConfig(ConcernSnapshotDepth.CURRENT_ONLY, 10);
        var writer = new ConcernWriter(mindMap, config);
        var finding = new InspectionFinding(
                FindingCategory.NOISE_NODE, InspectionSeverity.LOW,
                "Noise node",
                List.of(noiseId), "Is TestNoise distinct?",
                Map.of("entityName", "TestNoise"));
        var result = new RemediationResult(finding,
                RemediationOutcome.REMOVAL_RECOMMENDED, 0, 0, "Flagged");
        writer.writeConcerns(List.of(result), TENANT, Instant.now());

        // Set to ACCEPTED
        var concerns = writer.loadExistingConcerns(TENANT);
        var cid = concerns.values().iterator().next().concernId();
        var nodes = mindMap.search(MindMapQuery.of(TENANT, 100)
                .withType(SubgraphTypes.CONCERN_REGISTRY));
        for (var n : nodes) {
            if (n.name().equals("concern:" + cid)) {
                mindMap.updateNode(n.id(),
                        NodeUpdate.empty().withPropertiesToSet(
                                Map.of("status", "ACCEPTED")),
                        TENANT);
            }
        }

        var phase = InceptionConsolidationFactory.concernApplication(mindMap, writer);
        phase.beginTick();
        phase.run(TENANT, List.of());

        assertThat(mindMap.getNode(noiseId, TENANT)).isNull();

        var updated = writer.loadExistingConcerns(TENANT);
        assertThat(updated.values().iterator().next().status())
                .isEqualTo(ConcernStatus.APPLIED);
    }
}
```

- [ ] **Step 2: Add concern count to QualitySnapshot record**

Add `openConcernCount` and `totalConcernCount` fields to the existing
`QualitySnapshot` record. Update `captureQuality()` to populate them
(returning 0 when no concern-registry subgraph exists).

- [ ] **Step 3: Run the new test**

Run: `mvn test -pl memory-seeding -Dtest="DarwinGestationTest\$ConcernLifecycle"`
Expected: PASS

- [ ] **Step 4: Run full DarwinGestationTest to verify no regression**

Run: `mvn test -pl memory-seeding -Dtest=DarwinGestationTest`
Expected: all existing tests PASS

- [ ] **Step 5: Compile full project**

Run: `mvn compile`
Expected: BUILD SUCCESS

- [ ] **Step 6: Commit**

```
feat(concern): concern management — concern file, human review, agreed removal Refs #1373
```

---

## References

- [2026-12-13-concern-management-design.md] — design spec this plan implements
- `cognition-api/src/main/java/io/casehub/neocortex/cognition/inspection/` — inspection data model
- `mindmap-intelligence/src/main/java/.../consolidation/QualityRemediationPhase.java` — concern source
- `mindmap-intelligence/src/main/java/.../consolidation/QualityInspectionPhase.java` — suppression target
- `mindmap-intelligence/src/main/java/.../consolidation/InceptionConsolidationFactory.java` — factory
- `mindmap-api/src/main/java/.../MindMapStore.java:94` — eraseNode API
- `mindmap-api/src/main/java/.../SubgraphTypes.java` — subgraph type constants
- `memory-seeding/src/test/java/.../DarwinGestationTest.java` — integration test harness
- GitHub #1373 — focal issue
- GitHub #1370 — parent epic

# Pipeline Audit Pre-Darwin Fixes — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use
> subagent-driven-development (recommended) or executing-plans to
> implement this plan task-by-task. Each task follows TDD
> (test-driven-development) and uses ide-tooling for structural
> editing. Steps use checkbox (`- [ ]`) syntax for tracking.

**Spec:** `docs/specs/issue-1414-pipeline-design-audit/2026-12-21-pipeline-design-audit.md`
**Focal issue:** #1414 — Pipeline design audit
**Issue group:** #1414

**Goal:** Resolve the pre-Darwin checklist items from the pipeline design audit — fix the synthesis prompt bug (F2), fix enrichment confidence (F5), add psychological richness quality categories (Goal 9), and produce the analysis documents (Goal 8 coverage matrix, F4 observation list).

**Architecture:** Small, targeted changes to existing classes. No new modules or SPIs. The quality inspection additions follow the existing detector pattern in `QualityInspectionPhase`.

**Tech Stack:** Java 21, Quarkus 3.39.3

## Global Constraints

- All commits reference #1414
- `mvn test -pl <module>` must pass after each task
- No new dependencies

---

## Batch 1: Source Fidelity Fixes (F2 + F5)

### Task 1: Fix synthesis prompt contradiction (F2)

**Files:**
- Modify: `mindmap-intelligence/src/main/java/io/casehub/neocortex/mindmap/intelligence/MindMapExtractor.java:121-145`
- Test: `mindmap-intelligence/src/test/java/io/casehub/neocortex/mindmap/intelligence/MindMapExtractorTest.java`

**Interfaces:**
- Consumes: none (self-contained change)
- Produces: none (no API change)

- [ ] **Step 1: Write failing test**

Add a test that verifies the SYNTHESIS_PROMPT does not contain the phrase "passage text provided":

```java
@Test
void synthesisPromptDoesNotReferencePassageText() {
    assertFalse(MindMapExtractor.SYNTHESIS_PROMPT_TEXT.contains("passage text provided"),
        "Synthesis prompt should not reference passage text — parseSynthesis() receives none");
}
```

Note: `SYNTHESIS_PROMPT` is private static. Either make it package-private for testability or test via the prompt content constant. Check the field's current visibility.

- [ ] **Step 2: Run test to verify it fails**

Run: `mvn test -pl mindmap-intelligence -Dtest=MindMapExtractorTest#synthesisPromptDoesNotReferencePassageText`
Expected: FAIL — the prompt currently says "Only include relationships supported by the passage text provided"

- [ ] **Step 3: Fix the prompt**

In `MindMapExtractor.java`, change the SYNTHESIS_PROMPT (line ~143):

From:
```
Only include relationships supported by the passage text provided. Do not \
add relationships from general knowledge.
```

To:
```
Only include relationships you are confident about based on the entity names, \
types, and your knowledge of the subject. Do not fabricate relationships \
without reasonable basis.
```

- [ ] **Step 4: Run test to verify it passes**

Run: `mvn test -pl mindmap-intelligence -Dtest=MindMapExtractorTest#synthesisPromptDoesNotReferencePassageText`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add mindmap-intelligence/src/main/java/io/casehub/neocortex/mindmap/intelligence/MindMapExtractor.java
git add mindmap-intelligence/src/test/java/io/casehub/neocortex/mindmap/intelligence/MindMapExtractorTest.java
git commit -m "fix: synthesis prompt no longer references absent passage text (F2) Refs #1414"
```

---

### Task 2: Change enrichment confidence to SPECULATED and add scorer source awareness (F5)

**Files:**
- Modify: `mindmap-intelligence/src/main/java/io/casehub/neocortex/mindmap/intelligence/consolidation/KnowledgeEnrichmentPhase.java:172-183`
- Modify: `mindmap-intelligence/src/main/java/io/casehub/neocortex/mindmap/intelligence/consolidation/DefaultGraduationScorer.java`
- Test: `mindmap-intelligence/src/test/java/io/casehub/neocortex/mindmap/intelligence/consolidation/KnowledgeEnrichmentPhaseTest.java`
- Test: `mindmap-intelligence/src/test/java/io/casehub/neocortex/mindmap/intelligence/consolidation/DefaultGraduationScorerTest.java`

**Interfaces:**
- Consumes: `ConfidenceOrigin.SPECULATED`, `MindMapConfidenceDefaults.forOrigin()`
- Produces: Scorer now returns a discounted score for memories whose source entity has `source=llm-enrichment`

- [ ] **Step 1: Write failing test for enrichment confidence change**

In `KnowledgeEnrichmentPhaseTest`, verify that `forceInferred()` (which will become `forceSpeculated()`) produces SPECULATED confidence, not INFERRED:

```java
@Test
void forceSpeculatedSetsSpeculatedConfidence() {
    var parsed = new ParsedExtraction(
        List.of(new ParsedEntity("Test", "person", Map.of(), ConfidenceOrigin.STATED, null, null, null)),
        List.of(), List.of(), List.of());
    var result = KnowledgeEnrichmentPhase.forceSpeculated(parsed);
    assertEquals(ConfidenceOrigin.SPECULATED, result.entities().get(0).origin());
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `mvn test -pl mindmap-intelligence -Dtest=KnowledgeEnrichmentPhaseTest#forceSpeculatedSetsSpeculatedConfidence`
Expected: FAIL — method doesn't exist yet

- [ ] **Step 3: Rename forceInferred to forceSpeculated, change to SPECULATED**

In `KnowledgeEnrichmentPhase.java`, rename the method and change the confidence origin:

```java
static ParsedExtraction forceSpeculated(ParsedExtraction parsed) {
    var entities = parsed.entities().stream()
                         .map(e -> new ParsedEntity(e.name(), e.type(), e.properties(),
                                                    ConfidenceOrigin.SPECULATED, e.pleasure(), e.arousal(), e.dominance()))
                         .toList();
    var relationships = parsed.relationships().stream()
                              .map(r -> new ParsedRelationship(r.source(), r.target(), r.type(),
                                                               ConfidenceOrigin.SPECULATED))
                              .toList();
    return new ParsedExtraction(entities, relationships, parsed.contradictions(),
                                parsed.mentions());
}
```

Update the caller in `enrichTypeGroup()` (line ~159) from `forceInferred(parsed)` to `forceSpeculated(parsed)`.

Use `ide_refactor_rename` on `forceInferred` to catch all references.

- [ ] **Step 4: Run test to verify it passes**

Run: `mvn test -pl mindmap-intelligence -Dtest=KnowledgeEnrichmentPhaseTest#forceSpeculatedSetsSpeculatedConfidence`
Expected: PASS

- [ ] **Step 5: Write failing test for scorer source awareness**

In `DefaultGraduationScorerTest`, test that the scorer returns 0 for a memory whose subject entity has `source=llm-enrichment`:

```java
@Test
void enrichmentSourcedMemoryScoresZero() {
    // A memory about an entity that was created by llm-enrichment
    // should not graduate — the corroboration is about an entity
    // that was itself hallucinated
    Memory memory = memoryWithConfidence(0.8);
    var context = contextWith(corroborations: 3, enrichmentSourced: true);
    double score = scorer.score(memory, context);
    assertEquals(0.0, score, 0.001);
}
```

Note: The scorer currently doesn't have access to whether the subject entity is enrichment-sourced. The `GraduationContext` needs an `enrichmentSourced()` accessor — check whether this already exists or needs adding.

- [ ] **Step 6: Run test to verify it fails**

Run: `mvn test -pl mindmap-intelligence -Dtest=DefaultGraduationScorerTest#enrichmentSourcedMemoryScoresZero`
Expected: FAIL

- [ ] **Step 7: Add enrichment source check to scorer**

Check `GraduationContext` — if it doesn't have an `enrichmentSourced()` method, the scorer needs another approach. Options:
- If `GraduationContext` can be extended with an `enrichmentSourced` flag, add it and check in `score()`
- If not, the scorer can check the memory's attributes for an enrichment marker

The simplest approach: in `ExperienceConsolidationPhase`, when building the `GraduationContext`, check if the subject entity node has `source=llm-enrichment`. Pass this as a flag. In the scorer, return 0 when the flag is set.

- [ ] **Step 8: Run test to verify it passes**

Run: `mvn test -pl mindmap-intelligence -Dtest=DefaultGraduationScorerTest#enrichmentSourcedMemoryScoresZero`
Expected: PASS

- [ ] **Step 9: Run full module tests**

Run: `mvn test -pl mindmap-intelligence`
Expected: All tests pass

- [ ] **Step 10: Commit**

```bash
git add mindmap-intelligence/src/main/java/io/casehub/neocortex/mindmap/intelligence/consolidation/KnowledgeEnrichmentPhase.java
git add mindmap-intelligence/src/main/java/io/casehub/neocortex/mindmap/intelligence/consolidation/DefaultGraduationScorer.java
git add mindmap-intelligence/src/test/java/io/casehub/neocortex/mindmap/intelligence/consolidation/KnowledgeEnrichmentPhaseTest.java
git add mindmap-intelligence/src/test/java/io/casehub/neocortex/mindmap/intelligence/consolidation/DefaultGraduationScorerTest.java
git commit -m "fix: enrichment content uses SPECULATED confidence, scorer discounts enrichment-sourced (F5) Refs #1414"
```

---

## Batch 2: Psychological Richness Quality Categories (Goal 9)

### Task 3: Add richness categories to quality inspection

**Files:**
- Modify: `cognition-api/src/main/java/io/casehub/neocortex/cognition/inspection/FindingCategory.java`
- Modify: `mindmap-intelligence/src/main/java/io/casehub/neocortex/mindmap/intelligence/consolidation/QualityInspectionPhase.java`
- Test: `mindmap-intelligence/src/test/java/io/casehub/neocortex/mindmap/intelligence/consolidation/QualityInspectionPhaseTest.java`

**Interfaces:**
- Consumes: `MindMapStore`, `CaseMemoryStore` (already injected in QualityInspectionPhase)
- Produces: 4 new `FindingCategory` values, 4 new detector methods following existing pattern

- [ ] **Step 1: Add enum values**

In `FindingCategory.java`, add:

```java
public enum FindingCategory {
    ORPHANED_NODE,
    NOISE_NODE,
    KNOWLEDGE_GAP,
    UNRESOLVED_CONTRADICTION,
    WEAK_EDGE,
    CONFIDENCE_CLUSTERING,
    MISSING_REFERENCE,
    STRUCTURAL_ANOMALY,
    THIN_INNER_LIFE,
    MISSING_AFFECT,
    PERIOD_SKEW,
    COGNITIVE_TYPE_GAP
}
```

- [ ] **Step 2: Write failing test for THIN_INNER_LIFE**

An entity with 3+ relationships but zero cognitive-kind nodes (belief, fear, reflection, etc.) about it should be flagged:

```java
@Test
void detectsThinInnerLife() {
    // Create an entity with relationships but no cognitive nodes
    String entityId = addNodeWithEdges("Charles Darwin", "person", 3);
    // No belief/fear/reflection nodes about this entity
    var report = phase.inspect(TENANT);
    var findings = report.findings().stream()
        .filter(f -> f.category() == FindingCategory.THIN_INNER_LIFE)
        .toList();
    assertFalse(findings.isEmpty(), "Entity with relationships but no inner life should be flagged");
}
```

- [ ] **Step 3: Run test to verify it fails**

Run: `mvn test -pl mindmap-intelligence -Dtest=QualityInspectionPhaseTest#detectsThinInnerLife`
Expected: FAIL

- [ ] **Step 4: Implement detectThinInnerLife()**

Add to `QualityInspectionPhase`:

```java
List<InspectionFinding> detectThinInnerLife(List<MindMapSubgraph> subgraphs, String tenantId) {
    List<InspectionFinding> findings = new ArrayList<>();
    Set<String> cognitiveNodeSubjects = new HashSet<>();

    // Collect all entities that are subjects of cognitive-kind nodes
    for (var sg : subgraphs) {
        if (!SubgraphTypes.COGNITIVE.equals(sg.type())) continue;
        for (var node : store.nodesIn(sg.id(), tenantId)) {
            String kind = node.property("cognitiveKind").orElse(null);
            if (kind != null) {
                // Find the holder via edges
                for (var edge : store.neighbors(node.id(), tenantId)) {
                    if (edge.edgeType().startsWith("holds-")) {
                        String holderId = edge.sourceNodeId().equals(node.id())
                            ? edge.targetNodeId() : edge.sourceNodeId();
                        cognitiveNodeSubjects.add(holderId);
                    }
                }
            }
        }
    }

    // Check non-cognitive entities with 3+ edges but no cognitive nodes about them
    for (var sg : subgraphs) {
        if (SubgraphTypes.COGNITIVE.equals(sg.type())) continue;
        if (SubgraphTypes.BEHAVIORAL.equals(sg.type())) continue;
        for (var node : store.nodesIn(sg.id(), tenantId)) {
            int edges = store.neighbors(node.id(), tenantId).size();
            if (edges >= 3 && !cognitiveNodeSubjects.contains(node.id())) {
                findings.add(new InspectionFinding(
                    FindingCategory.THIN_INNER_LIFE,
                    InspectionSeverity.MEDIUM,
                    "Entity '" + node.name() + "' has " + edges
                        + " relationships but no beliefs, fears, or reflections",
                    List.of(node.id()),
                    "What does the subject believe, fear, or reflect about " + node.name() + "?",
                    Map.of("entityName", node.name(), "edgeCount", String.valueOf(edges))));
                if (findings.size() >= config.maxFindingsPerCategory()) break;
            }
        }
        if (findings.size() >= config.maxFindingsPerCategory()) break;
    }
    return findings;
}
```

- [ ] **Step 5: Run test to verify it passes**

Run: `mvn test -pl mindmap-intelligence -Dtest=QualityInspectionPhaseTest#detectsThinInnerLife`
Expected: PASS

- [ ] **Step 6: Write failing test for PERIOD_SKEW**

```java
@Test
void detectsPeriodSkew() {
    // Create 10 cognitive nodes, 8 from one subgraph, 2 from another
    addCognitiveNodes("beagle-period", 8);
    addCognitiveNodes("childhood", 2);
    var report = phase.inspect(TENANT);
    var findings = report.findings().stream()
        .filter(f -> f.category() == FindingCategory.PERIOD_SKEW)
        .toList();
    assertFalse(findings.isEmpty(), "Should detect >70% concentration in one subgraph");
}
```

- [ ] **Step 7: Implement detectPeriodSkew()**

Count graduated cognitive nodes per subgraph. Flag if any single subgraph contains >70% of the total.

- [ ] **Step 8: Run test to verify it passes**

- [ ] **Step 9: Write failing test for COGNITIVE_TYPE_GAP**

```java
@Test
void detectsCognitiveTypeGap() {
    // Create beliefs and goals but no fears or reflections
    addCognitiveNode("belief", "gradualism-confirmed");
    addCognitiveNode("goal", "geological-reputation");
    // No fear or reflection nodes
    var report = phase.inspect(TENANT);
    var findings = report.findings().stream()
        .filter(f -> f.category() == FindingCategory.COGNITIVE_TYPE_GAP)
        .toList();
    assertFalse(findings.isEmpty(), "Should detect missing cognitive types");
}
```

- [ ] **Step 10: Implement detectCognitiveTypeGap()**

Count nodes by `cognitiveKind` property. Flag any of the expected kinds (belief, fear, goal, reflection, desire) that have zero entries.

- [ ] **Step 11: Run test to verify it passes**

- [ ] **Step 12: Write failing test for MISSING_AFFECT**

```java
@Test
void detectsMissingAffect() {
    // Entity with 3+ event participations but no PAD values
    String entityId = addEntityInMultipleEvents("Charles Darwin", 4);
    // No PAD values set
    var report = phase.inspect(TENANT);
    var findings = report.findings().stream()
        .filter(f -> f.category() == FindingCategory.MISSING_AFFECT)
        .toList();
    assertFalse(findings.isEmpty(), "Entity in multiple events without PAD should be flagged");
}
```

- [ ] **Step 13: Implement detectMissingAffect()**

Find entities that appear in 3+ edges (suggesting event participation) but have null/zero PAD values.

- [ ] **Step 14: Run test to verify it passes**

- [ ] **Step 15: Wire all 4 detectors into the inspect() method**

Add the 4 new detector calls to `inspect()` in `QualityInspectionPhase`, incrementing the detector count from 8 to 12:

```java
try (var detect = scope.beginSubStage("detect", "Running detectors", 12)) {
    // ... existing 8 detectors ...
    
    allFindings.addAll(detectThinInnerLife(subgraphs, tenantId));
    detect.item(9, 9, 0, "thin-inner-life");
    
    allFindings.addAll(detectMissingAffect(subgraphs, tenantId));
    detect.item(10, 10, 0, "missing-affect");
    
    allFindings.addAll(detectPeriodSkew(subgraphs, tenantId));
    detect.item(11, 11, 0, "period-skew");
    
    allFindings.addAll(detectCognitiveTypeGap(tenantId));
    detect.item(12, 12, 0, "cognitive-type-gap");
}
```

- [ ] **Step 16: Run full module tests**

Run: `mvn test -pl mindmap-intelligence`
Expected: All tests pass. Check that existing `DarwinGestationTest` and `DarwinQualityGateTest` still pass with the new categories.

- [ ] **Step 17: Commit**

```bash
git add cognition-api/src/main/java/io/casehub/neocortex/cognition/inspection/FindingCategory.java
git add mindmap-intelligence/src/main/java/io/casehub/neocortex/mindmap/intelligence/consolidation/QualityInspectionPhase.java
git add mindmap-intelligence/src/test/java/io/casehub/neocortex/mindmap/intelligence/consolidation/QualityInspectionPhaseTest.java
git commit -m "feat: add psychological richness quality categories (Goal 9) Refs #1414"
```

---

## Batch 3: Pre-Run Analysis Documents

### Task 4: Trace CAPS/BDI consumption — coverage matrix (Goal 8)

**Files:**
- Create: `docs/specs/issue-1414-pipeline-design-audit/caps-bdi-coverage-matrix.md`

**Interfaces:**
- Consumes: prompt section source files (read-only)
- Produces: coverage matrix document

- [ ] **Step 1: Trace what each prompt section reads from the MindMap**

Read each prompt section class and document what node types, properties, edge types, and subgraph types it queries. Key sections to trace:
- `BehavioralPromptSection` — reads BEHAVIORAL subgraph, `CapsGenerated` trait, `strength`, `dominant-input`, `caps-node-id`, `source-count`, `context-outcome-ema`, `prompt-eligible`, `situation-fingerprint`
- `EmergentGoalPromptSection` — reads GOAL subgraph, `priority`, `urgency`, `status`, `target-date`
- `CharacterDrivePromptSection` — reads `drive-intensity` nodes, `personality-facet` nodes
- `NeedsPyramidPromptSection` — reads drive levels
- `MoodPromptSection` — reads mood state
- `CuriosityPromptSection` — reads curiosity signals
- `EntityKnowledgePromptSection` — reads entity nodes
- `NarrativePromptSection` — reads narrative context
- `ReflectionPromptSection` — reads reflection content
- `MentalModelPromptSection` — reads mental model nodes

- [ ] **Step 2: Trace what BehavioralSynthesisPhase reads**

Document what `BehavioralSynthesisPhase` reads from the COGNITIVE subgraph (graduated experience nodes) and what it writes to BEHAVIORAL subgraph.

- [ ] **Step 3: Trace what CAPS topology consumes**

Document the CAPS input node types and what graph content maps to them via `SituationClassifier`.

- [ ] **Step 4: Build the coverage matrix**

Create `caps-bdi-coverage-matrix.md` with a table:

| Consumed by | Node type/property | Subgraph | Produced by pipeline? | Gap? |
|---|---|---|---|---|

- [ ] **Step 5: Commit**

```bash
git add docs/specs/issue-1414-pipeline-design-audit/caps-bdi-coverage-matrix.md
git commit -m "docs: CAPS/BDI coverage matrix — downstream utility analysis (Goal 8) Refs #1414"
```

---

### Task 5: Write psychologically important events list for F4 observation

**Files:**
- Create: `docs/specs/issue-1414-pipeline-design-audit/darwin-f4-observation-list.md`

**Interfaces:**
- Consumes: Darwin biography text (`biographies/darwin/biography.md`)
- Produces: hand-curated list of 5 formative events for graduation observation

- [ ] **Step 1: Identify 5 formative but rarely-mentioned events**

Read the Darwin biography passages. Select 5 events that are:
- Psychologically formative (shaped personality, attachment, coping patterns)
- Mentioned in only 1-2 passages (low corroboration potential)
- Not the famous set pieces (not the Galápagos, not Origin publication)

Candidates from the biography:
1. Mother's death when Darwin was 8 — mentioned once, shaped attachment and emotional suppression
2. Father's "disgrace" speech — mentioned once, lifelong wound about self-worth
3. Fanny Owen's silent departure — mentioned once, pattern of loss through passivity
4. McCormick rivalry and Darwin's guilt about relief — mentioned once, conflict-avoidance pattern
5. The "confessing a murder" letter to Hooker — mentioned once, the moment the secret became shared

- [ ] **Step 2: Write the observation document**

Create `darwin-f4-observation-list.md` with each event, why it's formative, which passage mentions it, and what to check in the Darwin run output (did it graduate? if not, why not?).

- [ ] **Step 3: Commit**

```bash
git add docs/specs/issue-1414-pipeline-design-audit/darwin-f4-observation-list.md
git commit -m "docs: psychologically important events list for F4 graduation observation Refs #1414"
```

---

## References

- `docs/specs/issue-1414-pipeline-design-audit/2026-12-21-pipeline-design-audit.md` — design spec this plan implements
- `mindmap-intelligence/src/main/java/io/casehub/neocortex/mindmap/intelligence/MindMapExtractor.java:121-145` — synthesis prompt (F2)
- `mindmap-intelligence/src/main/java/io/casehub/neocortex/mindmap/intelligence/consolidation/KnowledgeEnrichmentPhase.java:172-183` — forceInferred (F5)
- `mindmap-intelligence/src/main/java/io/casehub/neocortex/mindmap/intelligence/consolidation/DefaultGraduationScorer.java` — graduation scorer
- `cognition-api/src/main/java/io/casehub/neocortex/cognition/inspection/FindingCategory.java` — quality categories enum
- `mindmap-intelligence/src/main/java/io/casehub/neocortex/mindmap/intelligence/consolidation/QualityInspectionPhase.java` — quality inspection
- `cognition/src/main/java/io/casehub/neocortex/cognition/prompt/BehavioralPromptSection.java` — downstream consumer
- `biographies/darwin/biography.md` — Darwin biography source
- casehubio/neocortex#1414

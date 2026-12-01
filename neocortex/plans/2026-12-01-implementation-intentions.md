# Implementation Intentions: Goal-Directed Habit Overrides — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use
> subagent-driven-development (recommended) or executing-plans to
> implement this plan task-by-task. Each task follows TDD
> (test-driven-development) and uses ide-tooling for structural
> editing. Steps use checkbox (`- [ ]`) syntax for tracking.

**Focal issue:** #1260 — Implementation intentions: goal-directed habit overrides
**Issue group:** #1260

**Goal:** Add implementation intention support to BehavioralPromptSection so that active goals can override habitual responses with graded tension framing.

**Architecture:** Extend BehavioralPromptSection's habit rendering path with an intention-matching step. When a habit fires (reliability ≥ pullBand), query active GOAL nodes for matching `intention-suppress` / `intention-trigger` properties. If found, render override framing instead of habit framing, graded by reliability. Two formation paths: explicit goal properties and graph-derived via `blocks` edges.

**Tech Stack:** Java 21, Quarkus 3.32.2, MindMap API (InMemoryMindMapStore for tests)

## Global Constraints

- Java 21 source (running on Java 26 JVM)
- No new modules, SPIs, or node types
- Changes confined to `cognition` module (BehavioralPromptSection + tests)
- Follow existing test patterns in BehavioralPromptSectionTest (InMemoryMindMapStore, NodeInput, SubgraphInput)
- TDD: failing test first, then implementation
- Commit after each task

---

## Batch 1: Core intention matching and override rendering

### Task 1: Explicit intention override — high reliability (automatic band)

**Files:**
- Modify: `cognition/src/main/java/io/casehub/neocortex/cognition/prompt/BehavioralPromptSection.java`
- Modify: `cognition/src/test/java/io/casehub/neocortex/cognition/prompt/BehavioralPromptSectionTest.java`

**Interfaces:**
- Consumes: `MindMapStore.search(MindMapQuery)`, `MindMapQuery.withPropertyFilter()`, `SubgraphTypes.GOAL`
- Produces: `findMatchingIntention(CognitionRenderContext, String capsNodeId, List<String> dominantInputs)` → `Optional<IntentionMatch>`, `renderIntentionOverride(String capsNodeId, double reliability, IntentionMatch match)` → `String`

- [ ] **Step 1: Write failing test — explicit intention overrides automatic habit**

Add to `BehavioralPromptSectionTest.java`:

```java
@Test
void intentionOverride_automaticBand_replacesHabitFraming() {
    var behavioralSgId = store.createSubgraph(
        new SubgraphInput("Behavioral", SubgraphTypes.BEHAVIORAL, null), "t1");
    store.addNode(NodeInput.of("withdraw-social_evaluation", behavioralSgId)
        .withTraits(Set.of("CapsGenerated"))
        .withProperties(Map.of(
            "caps-node-id", "withdraw", "category", "approach_avoidance",
            "strength", "0.85", "agent-id", "agent1",
            "source-count", "15", "dominant-input", "social_evaluation",
            "situation-fingerprint", "social_evaluation:0.80|rejection:0.40")),
        "t1");

    var goalSgId = store.createSubgraph(
        new SubgraphInput("Goals", SubgraphTypes.GOAL, null), "t1");
    store.addNode(NodeInput.of("be-more-assertive", goalSgId)
        .withProperties(Map.of(
            "status", "active",
            "intention-trigger", "social_evaluation",
            "intention-suppress", "withdraw",
            "intention-replace", "address the concern directly")),
        "t1");

    var habitSection = new BehavioralPromptSection(store, null, null,
        (a, t) -> Optional.of(Map.of("social_evaluation", 0.80, "rejection", 0.45)),
        (a, t) -> Optional.of(new io.casehub.neocortex.cognition.habit.ArousalContext(0.1, 0.1)),
        () -> Map.of(),
        new io.casehub.neocortex.cognition.habit.HabitConfig(true, 10, 0.3, 0.3, 0.7, 0.3));

    var rendered = habitSection.render(context);
    assertThat(rendered).isNotNull();
    assertThat(rendered).containsIgnoringCase("strong automatic pull");
    assertThat(rendered).containsIgnoringCase("withdraw");
    assertThat(rendered).containsIgnoringCase("address the concern directly");
    assertThat(rendered).containsIgnoringCase("takes effort");
    assertThat(rendered).doesNotContainIgnoringCase("without thinking");
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl cognition -Dtest=BehavioralPromptSectionTest#intentionOverride_automaticBand_replacesHabitFraming -DfailIfNoTests=false`
Expected: FAIL — no intention matching logic exists yet.

- [ ] **Step 3: Add IntentionMatch record and intention methods to BehavioralPromptSection**

Add a package-private record and three methods to `BehavioralPromptSection.java`:

```java
record IntentionMatch(String replacementBehavior, String sourceGoalId) {}

private Optional<IntentionMatch> findMatchingIntention(
        CognitionRenderContext context, String capsNodeId, List<String> dominantInputs) {
    var goals = mindMapStore.search(
        MindMapQuery.of(context.tenantId(), 50)
            .withType(SubgraphTypes.GOAL)
            .withPropertyFilter("intention-suppress", capsNodeId));

    for (MindMapNode goal : goals) {
        if (!isActiveGoal(goal)) continue;
        String trigger = goal.property("intention-trigger").orElse(null);
        String replace = goal.property("intention-replace").orElse(null);
        if (trigger == null || replace == null || replace.isBlank()) continue;
        if (triggerMatches(trigger, dominantInputs)) {
            return Optional.of(new IntentionMatch(replace, goal.id()));
        }
    }
    return Optional.empty();
}

private static boolean isActiveGoal(MindMapNode goal) {
    String status = goal.property("status").orElse("active");
    return !status.equals("completed") && !status.equals("abandoned") && !status.equals("dormant");
}

private static boolean triggerMatches(String trigger, List<String> dominantInputs) {
    for (String part : trigger.split("\\|")) {
        if (dominantInputs.contains(part)) return true;
    }
    return false;
}

private String renderIntentionOverride(String capsNodeId, double reliability, IntentionMatch match) {
    String response = capsNodeId.replace('_', ' ');
    if (reliability >= habitConfig.automaticBand()) {
        return "You feel a strong automatic pull to " + response
               + ", but you've committed to " + match.replacementBehavior() + " — it takes effort.";
    }
    return "You feel the pull to " + response
           + ", but your commitment to " + match.replacementBehavior() + " kicks in.";
}
```

Insert the intention check into `renderHabitPath()`, in the loop over `bestByOutput.entrySet()` (line ~127), before the existing `renderHabitEntry` call:

```java
for (var entry : bestByOutput.entrySet()) {
    String capsNodeId  = entry.getKey();
    double reliability = reliabilities.get(capsNodeId);

    boolean capped = isCompetitionCapped(capsNodeId, groups, tendencyNodes);
    if (capped) {
        reliability = Math.min(reliability, habitConfig.automaticBand() - 0.01);
    }

    // NEW: check for implementation intention override
    Optional<IntentionMatch> intention = findMatchingIntention(context, capsNodeId, dominantInputs);
    if (intention.isPresent()) {
        if (!sb.isEmpty()) {sb.append(" ");}
        sb.append(renderIntentionOverride(capsNodeId, reliability, intention.get()));
        renderedCapsNodeIds.add(capsNodeId);
        continue;
    }

    if (!sb.isEmpty()) {sb.append(" ");}
    sb.append(renderHabitEntry(capsNodeId, reliability, capped, groups, tendencyNodes));
    renderedCapsNodeIds.add(capsNodeId);
}
```

- [ ] **Step 4: Run test to verify it passes**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl cognition -Dtest=BehavioralPromptSectionTest#intentionOverride_automaticBand_replacesHabitFraming -DfailIfNoTests=false`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add cognition/src/main/java/io/casehub/neocortex/cognition/prompt/BehavioralPromptSection.java cognition/src/test/java/io/casehub/neocortex/cognition/prompt/BehavioralPromptSectionTest.java
git commit -m "feat(cognition): add implementation intention override in BehavioralPromptSection

Explicit intention properties on GOAL nodes override automatic habit
framing with graded tension: 'strong automatic pull... takes effort.'

Refs #1260"
```

### Task 2: Pull-toward band + inactive goal + missing properties

**Files:**
- Modify: `cognition/src/test/java/io/casehub/neocortex/cognition/prompt/BehavioralPromptSectionTest.java`

**Interfaces:**
- Consumes: Task 1's `findMatchingIntention()`, `renderIntentionOverride()`, `isActiveGoal()`

- [ ] **Step 1: Write failing test — moderate reliability override**

```java
@Test
void intentionOverride_pullBand_usesModerateFraming() {
    var behavioralSgId = store.createSubgraph(
        new SubgraphInput("Behavioral", SubgraphTypes.BEHAVIORAL, null), "t1");
    store.addNode(NodeInput.of("withdraw-social_evaluation", behavioralSgId)
        .withTraits(Set.of("CapsGenerated"))
        .withProperties(Map.of(
            "caps-node-id", "withdraw", "category", "approach_avoidance",
            "strength", "0.75", "agent-id", "agent1",
            "source-count", "8", "dominant-input", "social_evaluation",
            "situation-fingerprint", "social_evaluation:0.80|rejection:0.40")),
        "t1");

    var goalSgId = store.createSubgraph(
        new SubgraphInput("Goals", SubgraphTypes.GOAL, null), "t1");
    store.addNode(NodeInput.of("be-more-assertive", goalSgId)
        .withProperties(Map.of(
            "status", "active",
            "intention-trigger", "social_evaluation",
            "intention-suppress", "withdraw",
            "intention-replace", "address the concern directly")),
        "t1");

    var habitSection = new BehavioralPromptSection(store, null, null,
        (a, t) -> Optional.of(Map.of("social_evaluation", 0.75, "rejection", 0.40)),
        (a, t) -> Optional.of(new io.casehub.neocortex.cognition.habit.ArousalContext(0.1, 0.1)),
        () -> Map.of(),
        new io.casehub.neocortex.cognition.habit.HabitConfig(true, 10, 0.3, 0.3, 0.7, 0.3));

    var rendered = habitSection.render(context);
    assertThat(rendered).isNotNull();
    assertThat(rendered).containsIgnoringCase("kicks in");
    assertThat(rendered).doesNotContainIgnoringCase("takes effort");
    assertThat(rendered).doesNotContainIgnoringCase("without thinking");
}
```

- [ ] **Step 2: Run test — expected PASS (implementation from Task 1 covers this)**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl cognition -Dtest=BehavioralPromptSectionTest#intentionOverride_pullBand_usesModerateFraming -DfailIfNoTests=false`

- [ ] **Step 3: Write test — completed goal does not override habit**

```java
@Test
void intentionNotApplied_whenGoalCompleted() {
    var behavioralSgId = store.createSubgraph(
        new SubgraphInput("Behavioral", SubgraphTypes.BEHAVIORAL, null), "t1");
    store.addNode(NodeInput.of("withdraw-social_evaluation", behavioralSgId)
        .withTraits(Set.of("CapsGenerated"))
        .withProperties(Map.of(
            "caps-node-id", "withdraw", "category", "approach_avoidance",
            "strength", "0.85", "agent-id", "agent1",
            "source-count", "15", "dominant-input", "social_evaluation",
            "situation-fingerprint", "social_evaluation:0.80|rejection:0.40")),
        "t1");

    var goalSgId = store.createSubgraph(
        new SubgraphInput("Goals", SubgraphTypes.GOAL, null), "t1");
    store.addNode(NodeInput.of("be-more-assertive", goalSgId)
        .withProperties(Map.of(
            "status", "completed",
            "intention-trigger", "social_evaluation",
            "intention-suppress", "withdraw",
            "intention-replace", "address the concern directly")),
        "t1");

    var habitSection = new BehavioralPromptSection(store, null, null,
        (a, t) -> Optional.of(Map.of("social_evaluation", 0.80, "rejection", 0.45)),
        (a, t) -> Optional.of(new io.casehub.neocortex.cognition.habit.ArousalContext(0.1, 0.1)),
        () -> Map.of(),
        new io.casehub.neocortex.cognition.habit.HabitConfig(true, 10, 0.3, 0.3, 0.7, 0.3));

    var rendered = habitSection.render(context);
    assertThat(rendered).isNotNull();
    assertThat(rendered).containsIgnoringCase("without thinking");
    assertThat(rendered).doesNotContainIgnoringCase("committed");
}
```

- [ ] **Step 4: Run test — expected PASS (isActiveGoal filters completed)**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl cognition -Dtest=BehavioralPromptSectionTest#intentionNotApplied_whenGoalCompleted -DfailIfNoTests=false`

- [ ] **Step 5: Write test — missing intention-replace skips intention**

```java
@Test
void intentionSkipped_whenReplaceMissing() {
    var behavioralSgId = store.createSubgraph(
        new SubgraphInput("Behavioral", SubgraphTypes.BEHAVIORAL, null), "t1");
    store.addNode(NodeInput.of("withdraw-social_evaluation", behavioralSgId)
        .withTraits(Set.of("CapsGenerated"))
        .withProperties(Map.of(
            "caps-node-id", "withdraw", "category", "approach_avoidance",
            "strength", "0.85", "agent-id", "agent1",
            "source-count", "15", "dominant-input", "social_evaluation",
            "situation-fingerprint", "social_evaluation:0.80")),
        "t1");

    var goalSgId = store.createSubgraph(
        new SubgraphInput("Goals", SubgraphTypes.GOAL, null), "t1");
    store.addNode(NodeInput.of("incomplete-goal", goalSgId)
        .withProperties(Map.of(
            "status", "active",
            "intention-trigger", "social_evaluation",
            "intention-suppress", "withdraw")),
        "t1");

    var habitSection = new BehavioralPromptSection(store, null, null,
        (a, t) -> Optional.of(Map.of("social_evaluation", 0.80)),
        (a, t) -> Optional.of(new io.casehub.neocortex.cognition.habit.ArousalContext(0.1, 0.1)),
        () -> Map.of(),
        new io.casehub.neocortex.cognition.habit.HabitConfig(true, 10, 0.3, 0.3, 0.7, 0.3));

    var rendered = habitSection.render(context);
    assertThat(rendered).isNotNull();
    assertThat(rendered).containsIgnoringCase("without thinking");
    assertThat(rendered).doesNotContainIgnoringCase("committed");
}
```

- [ ] **Step 6: Run test — expected PASS**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl cognition -Dtest=BehavioralPromptSectionTest#intentionSkipped_whenReplaceMissing -DfailIfNoTests=false`

- [ ] **Step 7: Write test — multi-trigger matching**

```java
@Test
void intentionMatches_withPipeDelimitedTrigger() {
    var behavioralSgId = store.createSubgraph(
        new SubgraphInput("Behavioral", SubgraphTypes.BEHAVIORAL, null), "t1");
    store.addNode(NodeInput.of("withdraw-rejection", behavioralSgId)
        .withTraits(Set.of("CapsGenerated"))
        .withProperties(Map.of(
            "caps-node-id", "withdraw", "category", "approach_avoidance",
            "strength", "0.85", "agent-id", "agent1",
            "source-count", "15", "dominant-input", "rejection",
            "situation-fingerprint", "rejection:0.80")),
        "t1");

    var goalSgId = store.createSubgraph(
        new SubgraphInput("Goals", SubgraphTypes.GOAL, null), "t1");
    store.addNode(NodeInput.of("stay-engaged", goalSgId)
        .withProperties(Map.of(
            "status", "active",
            "intention-trigger", "social_evaluation|rejection|criticism",
            "intention-suppress", "withdraw",
            "intention-replace", "stay present and listen")),
        "t1");

    var habitSection = new BehavioralPromptSection(store, null, null,
        (a, t) -> Optional.of(Map.of("rejection", 0.80)),
        (a, t) -> Optional.of(new io.casehub.neocortex.cognition.habit.ArousalContext(0.1, 0.1)),
        () -> Map.of(),
        new io.casehub.neocortex.cognition.habit.HabitConfig(true, 10, 0.3, 0.3, 0.7, 0.3));

    var rendered = habitSection.render(context);
    assertThat(rendered).isNotNull();
    assertThat(rendered).containsIgnoringCase("stay present and listen");
}
```

- [ ] **Step 8: Run test — expected PASS**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl cognition -Dtest=BehavioralPromptSectionTest#intentionMatches_withPipeDelimitedTrigger -DfailIfNoTests=false`

- [ ] **Step 9: Run all BehavioralPromptSectionTest to verify no regressions**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl cognition -Dtest=BehavioralPromptSectionTest -DfailIfNoTests=false`
Expected: ALL PASS

- [ ] **Step 10: Commit**

```bash
git add cognition/src/test/java/io/casehub/neocortex/cognition/prompt/BehavioralPromptSectionTest.java
git commit -m "test(cognition): edge cases for implementation intention override

Pull-toward band framing, completed-goal filtering, missing-property
skip, pipe-delimited multi-trigger matching.

Refs #1260"
```

## Batch 2: Graph-derived intentions via blocks edges

### Task 3: Graph-derived intention from GOAL blocks BEHAVIORAL edge

**Files:**
- Modify: `cognition/src/main/java/io/casehub/neocortex/cognition/prompt/BehavioralPromptSection.java`
- Modify: `cognition/src/test/java/io/casehub/neocortex/cognition/prompt/BehavioralPromptSectionTest.java`

**Interfaces:**
- Consumes: `MindMapStore.neighbors(nodeId, edgeType, tenantId)`, `MindMapEdge.sourceNodeId()`, `MindMapEdge.targetNodeId()`, `MindMapNode.subgraphType()`, `SubgraphTypes.GOAL`
- Produces: Extended `findMatchingIntention()` with graph-derived path after explicit property check

- [ ] **Step 1: Write failing test — blocks edge derives intention**

```java
@Test
void intentionDerived_fromBlocksEdge() {
    var behavioralSgId = store.createSubgraph(
        new SubgraphInput("Behavioral", SubgraphTypes.BEHAVIORAL, null), "t1");
    var behavioralNodeId = store.addNode(NodeInput.of("withdraw-social_evaluation", behavioralSgId)
        .withTraits(Set.of("CapsGenerated"))
        .withProperties(Map.of(
            "caps-node-id", "withdraw", "category", "approach_avoidance",
            "strength", "0.85", "agent-id", "agent1",
            "source-count", "15", "dominant-input", "social_evaluation",
            "situation-fingerprint", "social_evaluation:0.80|rejection:0.40")),
        "t1");

    var goalSgId = store.createSubgraph(
        new SubgraphInput("Goals", SubgraphTypes.GOAL, null), "t1");
    var goalNodeId = store.addNode(NodeInput.of("respond constructively to criticism", goalSgId)
        .withProperties(Map.of("status", "active")),
        "t1");

    store.addEdge(EdgeInput.of(goalNodeId, behavioralNodeId, "blocks"), "t1");

    var habitSection = new BehavioralPromptSection(store, null, null,
        (a, t) -> Optional.of(Map.of("social_evaluation", 0.80, "rejection", 0.45)),
        (a, t) -> Optional.of(new io.casehub.neocortex.cognition.habit.ArousalContext(0.1, 0.1)),
        () -> Map.of(),
        new io.casehub.neocortex.cognition.habit.HabitConfig(true, 10, 0.3, 0.3, 0.7, 0.3));

    var rendered = habitSection.render(context);
    assertThat(rendered).isNotNull();
    assertThat(rendered).containsIgnoringCase("respond constructively to criticism");
    assertThat(rendered).containsIgnoringCase("withdraw");
    assertThat(rendered).doesNotContainIgnoringCase("without thinking");
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl cognition -Dtest=BehavioralPromptSectionTest#intentionDerived_fromBlocksEdge -DfailIfNoTests=false`
Expected: FAIL — graph-derived path not implemented yet.

- [ ] **Step 3: Extend findMatchingIntention with graph-derived path**

After the explicit property loop in `findMatchingIntention()`, add the graph-derived fallback. This queries neighbors of the BEHAVIORAL node being rendered. The BEHAVIORAL node's ID is needed — pass it from `renderHabitPath()`.

Update `findMatchingIntention` signature to accept the BEHAVIORAL node:

```java
private Optional<IntentionMatch> findMatchingIntention(
        CognitionRenderContext context, String capsNodeId,
        List<String> dominantInputs, MindMapNode behavioralNode) {

    // Path 1: explicit properties (unchanged)
    var goals = mindMapStore.search(
        MindMapQuery.of(context.tenantId(), 50)
            .withType(SubgraphTypes.GOAL)
            .withPropertyFilter("intention-suppress", capsNodeId));

    for (MindMapNode goal : goals) {
        if (!isActiveGoal(goal)) continue;
        String trigger = goal.property("intention-trigger").orElse(null);
        String replace = goal.property("intention-replace").orElse(null);
        if (trigger == null || replace == null || replace.isBlank()) continue;
        if (triggerMatches(trigger, dominantInputs)) {
            return Optional.of(new IntentionMatch(replace, goal.id()));
        }
    }

    // Path 2: graph-derived via blocks edges
    var edges = mindMapStore.neighbors(behavioralNode.id(), "blocks", context.tenantId());
    for (var edge : edges) {
        if (!edge.targetNodeId().equals(behavioralNode.id())) continue;
        var sourceNode = mindMapStore.getNode(edge.sourceNodeId(), context.tenantId());
        if (sourceNode == null) continue;
        if (!SubgraphTypes.GOAL.equals(sourceNode.subgraphType())) continue;
        if (!isActiveGoal(sourceNode)) continue;
        String replace = sourceNode.name();
        if (replace == null || replace.isBlank()) continue;
        return Optional.of(new IntentionMatch(replace, sourceNode.id()));
    }

    return Optional.empty();
}
```

Update the call site in `renderHabitPath()` to pass the behavioral node:

```java
Optional<IntentionMatch> intention = findMatchingIntention(
    context, capsNodeId, dominantInputs, entry.getValue());
```

- [ ] **Step 4: Run test to verify it passes**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl cognition -Dtest=BehavioralPromptSectionTest#intentionDerived_fromBlocksEdge -DfailIfNoTests=false`
Expected: PASS

- [ ] **Step 5: Write test — explicit properties override graph-derived**

```java
@Test
void explicitIntention_overridesGraphDerived() {
    var behavioralSgId = store.createSubgraph(
        new SubgraphInput("Behavioral", SubgraphTypes.BEHAVIORAL, null), "t1");
    var behavioralNodeId = store.addNode(NodeInput.of("withdraw-social_evaluation", behavioralSgId)
        .withTraits(Set.of("CapsGenerated"))
        .withProperties(Map.of(
            "caps-node-id", "withdraw", "category", "approach_avoidance",
            "strength", "0.85", "agent-id", "agent1",
            "source-count", "15", "dominant-input", "social_evaluation",
            "situation-fingerprint", "social_evaluation:0.80")),
        "t1");

    var goalSgId = store.createSubgraph(
        new SubgraphInput("Goals", SubgraphTypes.GOAL, null), "t1");

    // Goal with explicit intention properties
    store.addNode(NodeInput.of("explicit-goal", goalSgId)
        .withProperties(Map.of(
            "status", "active",
            "intention-trigger", "social_evaluation",
            "intention-suppress", "withdraw",
            "intention-replace", "speak up clearly")),
        "t1");

    // Different goal with blocks edge (graph-derived)
    var blockerGoalId = store.addNode(NodeInput.of("graph-derived goal description", goalSgId)
        .withProperties(Map.of("status", "active")),
        "t1");
    store.addEdge(EdgeInput.of(blockerGoalId, behavioralNodeId, "blocks"), "t1");

    var habitSection = new BehavioralPromptSection(store, null, null,
        (a, t) -> Optional.of(Map.of("social_evaluation", 0.80)),
        (a, t) -> Optional.of(new io.casehub.neocortex.cognition.habit.ArousalContext(0.1, 0.1)),
        () -> Map.of(),
        new io.casehub.neocortex.cognition.habit.HabitConfig(true, 10, 0.3, 0.3, 0.7, 0.3));

    var rendered = habitSection.render(context);
    assertThat(rendered).isNotNull();
    assertThat(rendered).containsIgnoringCase("speak up clearly");
    assertThat(rendered).doesNotContain("graph-derived goal description");
}
```

- [ ] **Step 6: Run test — expected PASS (explicit path runs first)**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl cognition -Dtest=BehavioralPromptSectionTest#explicitIntention_overridesGraphDerived -DfailIfNoTests=false`

- [ ] **Step 7: Run all BehavioralPromptSectionTest to verify no regressions**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl cognition -Dtest=BehavioralPromptSectionTest -DfailIfNoTests=false`
Expected: ALL PASS

- [ ] **Step 8: Commit**

```bash
git add cognition/src/main/java/io/casehub/neocortex/cognition/prompt/BehavioralPromptSection.java cognition/src/test/java/io/casehub/neocortex/cognition/prompt/BehavioralPromptSectionTest.java
git commit -m "feat(cognition): graph-derived implementation intentions via blocks edges

GOAL nodes with 'blocks' edges to BEHAVIORAL nodes automatically
derive intention overrides using the goal's name as replacement text.
Explicit intention properties take precedence over graph-derived.

Refs #1260"
```

## Batch 3: Full module build verification and CLAUDE.md update

### Task 4: Full build + CLAUDE.md update

**Files:**
- Modify: `CLAUDE.md` (update cognition section with implementation intention mention)

- [ ] **Step 1: Run full cognition module test suite**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl cognition -DfailIfNoTests=false`
Expected: ALL PASS

- [ ] **Step 2: Run full project build (skip tests for compile check)**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn compile -pl cognition -DfailIfNoTests=false`
Expected: BUILD SUCCESS

- [ ] **Step 3: Update CLAUDE.md**

In the `cognition` module description, after the mention of `BehavioralPromptSection (crystallized attractor rendering...)`, add implementation intention support. Find the existing `BehavioralPromptSection` description in CLAUDE.md and append: `, implementation intention override framing when active GOAL nodes carry intention-trigger/intention-suppress/intention-replace properties or blocks edges to BEHAVIORAL nodes (Adriaanse et al. 2011)`.

- [ ] **Step 4: Commit**

```bash
git add CLAUDE.md
git commit -m "docs: update CLAUDE.md with implementation intention support

Refs #1260"
```

## References

- [docs/specs/issue-1260-implementation-intentions/2026-12-01-implementation-intentions-design.md] — design spec this plan implements
- [specs/issue-597-habit-deliberation-dual-process/decisions.md] — parent habit system decisions
- [cognition/src/main/java/.../prompt/BehavioralPromptSection.java] — main file being modified
- [cognition/src/test/java/.../prompt/BehavioralPromptSectionTest.java] — test file being extended
- [mindmap-api/src/main/java/.../GoalVocabulary.java] — blocks edge type definition
- [mindmap-api/src/main/java/.../MindMapStore.java:70-79] — neighbors() API for graph-derived path
- [mindmap-api/src/main/java/.../EdgeInput.java:35] — EdgeInput.of() factory
- [GitHub #1260] — implementation intentions issue
- [GitHub #597] — parent habit/deliberation issue

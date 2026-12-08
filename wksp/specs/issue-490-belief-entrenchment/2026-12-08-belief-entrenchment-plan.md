# Belief Entrenchment Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use
> subagent-driven-development (recommended) or executing-plans to
> implement this plan task-by-task. Each task follows TDD
> (test-driven-development) and uses ide-tooling for structural
> editing. Steps use checkbox (`- [ ]`) syntax for tracking.

**Spec:** `docs/specs/issue-490-belief-entrenchment/2026-12-08-belief-entrenchment-design.md`
**Focal issue:** #490 — Belief entrenchment — repeated revision cycles should increase resistance
**Issue group:** #490

**Goal:** Make belief revision resistance grow with revision count, mediated by personality.

**Architecture:** Modify `BeliefRevisionPhase` to track revision count on belief nodes (via node properties, inherited across supersession chains) and divide the decay formula by `(1 + revisionCount * resistanceFactor)`. The resistance factor is derived from PID-5 facets (Rigid Perfectionism, Perseveration, Suspiciousness) in `CognitiveDerivationEngine` and stored on `CognitiveDefaults`. Reinforcement scales with revision count via a configurable multiplier.

**Tech Stack:** Java 21, Quarkus CDI, MindMap node properties, CognitiveDerivationEngine PID-5 derivation

## Global Constraints

- Java 21 source, Java 26 JVM
- All new config values are design choices — document as such
- Resistance factor range [0.1, 0.6], clamped
- Neutral baseline 0.3 (no PID-5 facets → 0.3)
- BeliefRevisionConfig defaults preserved for backward compatibility (existing 4-arg and 6-arg constructors)

---

## Batch 1: Config and Derivation Foundation

### Task 1: Extend config records and add personality-mediated resistance derivation

**Files:**
- Modify: `cognition-api/src/main/java/io/casehub/neocortex/cognition/belief/BeliefRevisionConfig.java`
- Modify: `cognitive-index/src/main/java/io/casehub/neocortex/cognitive/index/CognitiveDefaults.java`
- Modify: `cognitive-index/src/main/java/io/casehub/neocortex/cognitive/index/CognitiveDerivationEngine.java`
- Modify: `cognition/src/main/java/io/casehub/neocortex/cognition/CognitionDefaultBeans.java`
- Test: `cognitive-index/src/test/java/io/casehub/neocortex/cognitive/index/CognitiveDerivationEngineTest.java`

**Interfaces:**
- Produces: `BeliefRevisionConfig.defaultResistanceFactor()` → `double` (default 0.3)
- Produces: `BeliefRevisionConfig.reinforcementScale()` → `double` (default 0.1)
- Produces: `CognitiveDefaults.beliefResistanceFactor()` → `Double` (nullable, null = use config default)
- Produces: `CognitiveDerivationEngine.deriveBeliefResistanceFactor(List<PersonalityFacet>, Ctx)` → `double`

- [ ] **Step 1: Write failing tests for deriveBeliefResistanceFactor**

Add three tests to `CognitiveDerivationEngineTest.java`. Follow the existing pattern for facet-dependent derivations (see `deriveAppraisalWeights` test family around line 542 for how facets are constructed and passed).

```java
@Test
void deriveBeliefResistanceFactor_noFacets_returnsBaseline() {
    var descriptor = DescriptorView.of("agent1", null, List.of(), List.of());
    var defaults = CognitiveDerivationEngine.derive(descriptor);
    assertThat(defaults.beliefResistanceFactor()).isCloseTo(0.3, within(0.01));
}

@Test
void deriveBeliefResistanceFactor_highRigidity_returnsHighResistance() {
    // High Rigid Perfectionism (0.9) + Perseveration (0.8) + Suspiciousness (0.7)
    // value = 0.3 + (0.9-0.5)*0.4 + (0.8-0.5)*0.3 + (0.7-0.5)*0.2
    //       = 0.3 + 0.16 + 0.09 + 0.04 = 0.59
    // Build descriptor with PID-5 facets — follow the existing pattern for how
    // facets are threaded through derive(). The appraisal weights tests show the way.
    // ... construct descriptor with facets ...
    var defaults = CognitiveDerivationEngine.derive(descriptor);
    assertThat(defaults.beliefResistanceFactor()).isCloseTo(0.59, within(0.01));
}

@Test
void deriveBeliefResistanceFactor_lowRigidity_clampsToFloor() {
    // All three facets at 0.0:
    // value = 0.3 + (0.0-0.5)*0.4 + (0.0-0.5)*0.3 + (0.0-0.5)*0.2
    //       = 0.3 - 0.20 - 0.15 - 0.10 = -0.15 → clamped to 0.1
    // ... construct descriptor with low facets ...
    var defaults = CognitiveDerivationEngine.derive(descriptor);
    assertThat(defaults.beliefResistanceFactor()).isCloseTo(0.1, within(0.01));
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl cognitive-index -Dtest=CognitiveDerivationEngineTest -Dsurefire.failIfNoSpecifiedTests=false`
Expected: compilation failure — `beliefResistanceFactor()` does not exist on `CognitiveDefaults`.

- [ ] **Step 3: Extend BeliefRevisionConfig with two new fields**

Add `defaultResistanceFactor` and `reinforcementScale` to the record. Preserve existing constructors for backward compatibility.

```java
public record BeliefRevisionConfig(
        boolean enabled,
        double beliefDecayPerContradiction,
        double beliefSupersessionThreshold,
        double revisedBeliefInitialConfidence,
        double beliefReinforcementStep,
        int schemaMinContradictions,
        double defaultResistanceFactor,
        double reinforcementScale
) {
    public BeliefRevisionConfig(boolean enabled, double beliefDecayPerContradiction,
                                double beliefSupersessionThreshold, double revisedBeliefInitialConfidence) {
        this(enabled, beliefDecayPerContradiction, beliefSupersessionThreshold,
             revisedBeliefInitialConfidence, 0.05, 3, 0.3, 0.1);
    }

    public BeliefRevisionConfig(boolean enabled, double beliefDecayPerContradiction,
                                double beliefSupersessionThreshold, double revisedBeliefInitialConfidence,
                                double beliefReinforcementStep, int schemaMinContradictions) {
        this(enabled, beliefDecayPerContradiction, beliefSupersessionThreshold,
             revisedBeliefInitialConfidence, beliefReinforcementStep, schemaMinContradictions, 0.3, 0.1);
    }

    public static BeliefRevisionConfig defaults() {
        return new BeliefRevisionConfig(true, 0.15, 0.3, 0.6, 0.05, 3, 0.3, 0.1);
    }
}
```

- [ ] **Step 4: Add beliefResistanceFactor to CognitiveDefaults**

Add a `beliefResistanceFactor` field to the `BehavioralDefaults` sub-record (alongside `cbrStrategy`, `socialCognition`, `habitDefaults`, `affinityProfile`). Add a delegate accessor on `CognitiveDefaults`:

```java
public Double beliefResistanceFactor() {
    return behavioralDefaults != null ? behavioralDefaults.beliefResistanceFactor() : null;
}
```

Add `withBeliefResistanceFactor(Double)` immutable copy method following the existing `withX()` pattern.

- [ ] **Step 5: Implement deriveBeliefResistanceFactor in CognitiveDerivationEngine**

Add a new derivation method following the exact pattern of `deriveAppraisalWeights` (line 947). Use the existing `term()` helper and `facetScore()`.

```java
static double deriveBeliefResistanceFactor(List<PersonalityFacet> facets, Ctx ctx) {
    double value = 0.3;
    value = term(facets, RIGID_PERFECTIONISM, +0.4, "beliefResistanceFactor", value, ctx);
    value = term(facets, PERSEVERATION,       +0.3, "beliefResistanceFactor", value, ctx);
    value = term(facets, SUSPICIOUSNESS,      +0.2, "beliefResistanceFactor", value, ctx);
    return Math.max(0.1, Math.min(0.6, value));
}
```

Wire it into the main `derive()` method. Store the result in the `BehavioralDefaults` sub-record of the returned `CognitiveDefaults`.

- [ ] **Step 6: Run tests to verify they pass**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl cognitive-index -Dtest=CognitiveDerivationEngineTest`
Expected: all 3 new tests pass, all existing tests still pass.

- [ ] **Step 7: Update CognitionDefaultBeans bean producer**

Modify the `beliefRevisionConfig` producer (line 72 of `CognitionDefaultBeans.java`) to use the new canonical constructor:

```java
@Produces @DefaultBean @Singleton
BeliefRevisionConfig beliefRevisionConfig(
        @ConfigProperty(name = "casehub.cognition.belief-revision.enabled", defaultValue = "true") boolean enabled) {
    return new BeliefRevisionConfig(enabled, 0.15, 0.3, 0.6, 0.05, 3, 0.3, 0.1);
}
```

- [ ] **Step 8: Commit**

```bash
git add cognition-api/src/main/java/io/casehub/neocortex/cognition/belief/BeliefRevisionConfig.java \
       cognitive-index/src/main/java/io/casehub/neocortex/cognitive/index/CognitiveDefaults.java \
       cognitive-index/src/main/java/io/casehub/neocortex/cognitive/index/CognitiveDerivationEngine.java \
       cognitive-index/src/test/java/io/casehub/neocortex/cognitive/index/CognitiveDerivationEngineTest.java \
       cognition/src/main/java/io/casehub/neocortex/cognition/CognitionDefaultBeans.java
git commit -m "feat: add belief resistance factor derivation from PID-5 facets

Three-facet derivation (Rigid Perfectionism +0.4, Perseveration +0.3,
Suspiciousness +0.2) produces a resistance factor in [0.1, 0.6] with
neutral baseline 0.3. Stored on CognitiveDefaults.BehavioralDefaults.

BeliefRevisionConfig gains defaultResistanceFactor (0.3) and
reinforcementScale (0.1) fields. Existing constructors preserved.

Refs #490"
```

---

## Batch 2: BeliefRevisionPhase Entrenchment

### Task 2: Modify decay, reinforcement, and revision count tracking in BeliefRevisionPhase

**Files:**
- Modify: `cognition/src/main/java/io/casehub/neocortex/cognition/belief/BeliefRevisionPhase.java`
- Test: `cognition/src/test/java/io/casehub/neocortex/cognition/belief/BeliefRevisionPhaseTest.java`

**Interfaces:**
- Consumes: `BeliefRevisionConfig.defaultResistanceFactor()` → `double`
- Consumes: `BeliefRevisionConfig.reinforcementScale()` → `double`
- Consumes: `CognitiveDefaultsRegistry.forAgent(String)` → `Optional<CognitiveDefaults>`
- Consumes: `CognitiveDefaults.beliefResistanceFactor()` → `Double` (nullable)

- [ ] **Step 1: Write failing tests for entrenchment behavior**

Add three tests to `BeliefRevisionPhaseTest.java`. Follow the existing test pattern: `InMemoryMindMapStore`, package-private constructors, `StubPipelines.create()`, `addBelief()`/`addEvidence()` helpers.

```java
@Test
void contradictionDecay_reducedByRevisionCount() {
    // A belief with revision-count=5 should resist decay.
    // With default resistanceFactor=0.3:
    //   effectiveDecay = 0.15 * 1.0 / (1 + 5 * 0.3) = 0.15 / 2.5 = 0.06
    //   newConfidence = 0.8 - 0.06 = 0.74
    // vs original: 0.8 - 0.15 = 0.65
    var beliefId = addBelief("Alice is untrustworthy", "agent1");
    // Set revision-count=5 on the belief node
    store.updateNode(beliefId, NodeUpdate.empty().withProperty("revision-count", "5"), TENANT);

    addEvidence("Alice helped a stranger", "agent1");
    response.set(contradictionJson(beliefId, "Alice is untrustworthy",
            "Alice helped a stranger", 1.0, "Alice might be trustworthy"));
    phase.run(TENANT, List.of());

    var node = store.getNode(beliefId, TENANT).orElseThrow();
    // Entrenched decay: 0.8 - 0.06 = 0.74 (not superseded, stays above 0.3)
    assertThat(node.confidence().value()).isCloseTo(0.74, within(0.01));
}

@Test
void revisionCountInherited_acrossSupersession() {
    // When a belief with revision-count=2 is superseded, the new belief gets count=3.
    var beliefId = addBeliefWithConfidence("Trust is foolish", "agent1", 0.4);
    store.updateNode(beliefId, NodeUpdate.empty().withProperty("revision-count", "2"), TENANT);

    addEvidence("Evidence of trustworthiness", "agent1");
    response.set(contradictionJson(beliefId, "Trust is foolish",
            "Evidence of trustworthiness", 1.0, "Trust can be earned"));
    phase.run(TENANT, List.of());

    // Old belief superseded (0.4 - decay < 0.3 threshold)
    // Find the new revised belief node
    var revisedNodes = store.search(MindMapQuery.builder(TENANT)
            .withText("Trust can be earned")
            .withTrait("Belieflike").build());
    assertThat(revisedNodes).hasSize(1);
    var revised = revisedNodes.get(0);
    assertThat(revised.property("revision-count")).hasValue("3");
}

@Test
void reinforcementScaling_increaseWithRevisionCount() {
    // A belief with revision-count=5 should reinforce faster.
    // scaledStep = 0.05 * (1 + 5 * 0.1) = 0.05 * 1.5 = 0.075
    // newConfidence = 0.7 + 0.075 = 0.775
    var beliefId = addBeliefWithConfidence("People betray trust", "agent1", 0.7);
    store.updateNode(beliefId, NodeUpdate.empty()
            .withProperty("revision-count", "5")
            .withProperty("subject", "betrayal"), TENANT);

    addEvidence("betrayal observed again", "agent1");
    response.set("{\"contradictions\": []}");
    phase.run(TENANT, List.of());

    var node = store.getNode(beliefId, TENANT).orElseThrow();
    assertThat(node.confidence().value()).isCloseTo(0.775, within(0.01));
}
```

The `contradictionJson` helper may need to be added if it doesn't exist — follow the pattern of the existing `beliefOscillation_trustRevisedThenRebuilt` test (line 164) for JSON response format.

- [ ] **Step 2: Run tests to verify they fail**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl cognition -Dtest=BeliefRevisionPhaseTest`
Expected: tests fail — decay and reinforcement formulas don't account for revision count.

- [ ] **Step 3: Add CognitiveDefaultsRegistry injection and helper methods**

Modify the CDI constructor (line 67) to accept `Instance<CognitiveDefaultsRegistry>`:

```java
@Inject
BeliefRevisionPhase(MindMapStore mindMapStore,
                    Instance<BeliefRevisionConfig> config,
                    Instance<DispositionSignalWriter> signalWriterInstance,
                    Instance<CognitiveDefaultsRegistry> registryInstance) {
    this(mindMapStore,
         config.isResolvable() ? config.get() : BeliefRevisionConfig.defaults(),
         signalWriterInstance.isResolvable() ? signalWriterInstance.get() : null,
         registryInstance.isResolvable() ? registryInstance.get() : null);
}
```

Add a 4-arg package-private constructor:

```java
BeliefRevisionPhase(MindMapStore mindMapStore, BeliefRevisionConfig config,
                    DispositionSignalWriter signalWriter, CognitiveDefaultsRegistry registry) {
    this.mindMapStore = mindMapStore;
    this.config = config;
    this.signalWriter = signalWriter;
    this.registry = registry;
}
```

Preserve existing 2-arg and 3-arg constructors, delegating to 4-arg with `null` registry.

Add two private helpers:

```java
private static int readRevisionCount(MindMapNode node) {
    return node.property("revision-count")
            .map(Integer::parseInt)
            .orElse(0);
}

private double resolveResistanceFactor(String agentId) {
    if (registry == null) {
        return config.defaultResistanceFactor();
    }
    return registry.forAgent(agentId)
            .map(CognitiveDefaults::beliefResistanceFactor)
            .filter(Objects::nonNull)
            .orElse(config.defaultResistanceFactor());
}
```

- [ ] **Step 4: Modify processAgent() decay and reinforcement formulas**

In `processAgent()`, resolve the resistance factor once at method entry:

```java
double resistanceFactor = resolveResistanceFactor(agentId);
```

**Decay (line 238)** — change from:
```java
double effectiveDecay = config.beliefDecayPerContradiction() * c.contradictionStrength;
```
to:
```java
int revisionCount = readRevisionCount(beliefNode);
double effectiveDecay = config.beliefDecayPerContradiction() * c.contradictionStrength
        / (1.0 + revisionCount * resistanceFactor);
```

**Supersession (around line 244)** — when creating the revised belief node, copy the incremented revision count:

```java
int inheritedCount = readRevisionCount(beliefNode) + 1;
// ... existing NodeInput construction ...
.withProperty("revision-count", String.valueOf(inheritedCount))
```

**Reinforcement (line 269)** — change from:
```java
double reinforced = Math.min(currentConfidence + config.beliefReinforcementStep(), 1.0);
```
to:
```java
int revisionCount = readRevisionCount(beliefNode);
double scaledStep = config.beliefReinforcementStep()
        * (1.0 + revisionCount * config.reinforcementScale());
double reinforced = Math.min(currentConfidence + scaledStep, 1.0);
```

- [ ] **Step 5: Modify processAgentSchemas() for schema entrenchment**

Apply the same resistance formula to schema contradiction decay. In `processAgentSchemas()`, after the `schemaMinContradictions` threshold check:

```java
int revisionCount = readRevisionCount(schemaNode);
double resistanceFactor = resolveResistanceFactor(agentId);
```

Use these when computing the effective decay for the schema's confidence. When superseding the schema, copy `revision-count + 1` to the new node (same pattern as beliefs).

- [ ] **Step 6: Run tests to verify they pass**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl cognition -Dtest=BeliefRevisionPhaseTest`
Expected: all 3 new tests pass, all 10 existing tests still pass.

- [ ] **Step 7: Run full belief module test suite**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl cognition`
Expected: all tests pass. Existing tests are unaffected because: (1) they don't set `revision-count` on nodes, so `readRevisionCount` returns 0; (2) at `revisionCount=0` the formula degenerates to the original (`1 / (1 + 0) = 1`).

- [ ] **Step 8: Commit**

```bash
git add cognition/src/main/java/io/casehub/neocortex/cognition/belief/BeliefRevisionPhase.java \
       cognition/src/test/java/io/casehub/neocortex/cognition/belief/BeliefRevisionPhaseTest.java
git commit -m "feat: belief entrenchment — revision count reduces decay and scales reinforcement

Beliefs track revision-count as a node property, inherited across
supersession chains (+1 on each revision). The decay formula divides
by (1 + revisionCount * resistanceFactor), making entrenched beliefs
harder to revise. Reinforcement scales by (1 + revisionCount *
reinforcementScale), so pattern-confirmed beliefs harden faster.

Schema entrenchment follows the same mechanism, independent of the
existing schemaMinContradictions threshold.

resistanceFactor resolves per-agent from CognitiveDefaultsRegistry,
falling back to config.defaultResistanceFactor (0.3) when unavailable.

Closes #490"
```

---

## References

- `docs/specs/issue-490-belief-entrenchment/2026-12-08-belief-entrenchment-design.md` — design spec
- `cognition/src/main/java/io/casehub/neocortex/cognition/belief/BeliefRevisionPhase.java` — decay (line 238), reinforcement (line 269), supersession (line 244)
- `cognition-api/src/main/java/io/casehub/neocortex/cognition/belief/BeliefRevisionConfig.java` — 6-field record with 4-arg secondary constructor
- `cognitive-index/src/main/java/io/casehub/neocortex/cognitive/index/CognitiveDerivationEngine.java` — PID-5 derivation pattern (deriveAppraisalWeights line 947)
- `cognitive-index/src/main/java/io/casehub/neocortex/cognitive/index/CognitiveDefaults.java` — 9-field record with sub-record grouping
- `cognition/src/main/java/io/casehub/neocortex/cognition/CognitionDefaultBeans.java` — bean producer (line 72)
- `cognition/src/test/java/io/casehub/neocortex/cognition/belief/BeliefRevisionPhaseTest.java` — InMemoryMindMapStore test pattern
- `cognitive-index/src/test/java/io/casehub/neocortex/cognitive/index/CognitiveDerivationEngineTest.java` — DescriptorView + AssertJ test pattern
- GitHub #490 — focal issue
- GitHub #489 — belief revision caching (cursor-based evidence filtering)

# Affinity Profile YAML Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use
> subagent-driven-development (recommended) or executing-plans to
> implement this plan task-by-task. Each task follows TDD
> (test-driven-development) and uses ide-tooling for structural
> editing. Steps use checkbox (`- [ ]`) syntax for tracking.

**Spec:** docs/specs/issue-543-affinity-profile-yaml/2026-12-07-affinity-profile-design.md
**Focal issue:** #543 — Affinity profile YAML for synthetic cognitive agents
**Issue group:** #543

**Goal:** Wire RewardProfile derivation from disposition into CognitiveDerivationEngine, add authored affinity profiles to production YAMLs, and connect affinity goal seeding in CognitiveGraphGenerator.

**Architecture:** Add a `deriveRewardProfile()` static method to `CognitiveDerivationEngine` following the existing derivation pattern (canonicalise axes, map from axis tables, apply PID-5 facet modifications, clamp, threshold into enum). Wire the derived `AffinityProfile` into `BehavioralDefaults` in the `derive()` method. In `CognitiveGraphGenerator.generate()`, call the orphaned `SyntheticGraphWriter.writeAffinityGoals()` with the request's affinity profile.

**Tech Stack:** Java 21, JUnit 5, Jackson YAML (existing deserialization)

## Global Constraints

- All disposition axis values canonicalised via `DispositionVocabulary` before map lookup
- Enum thresholds: >0.67 HIGH/FAST, 0.33–0.67 MODERATE, <0.33 LOW/SLOW
- Clamp continuous scores to [0, 1] before thresholding
- PID-5 facet modifications use `facetScore()` with 0.5 default
- Coefficients and thresholds are design choices (no cited effect sizes)

---

## Batch 1: RewardProfile derivation pathway

### Task 1: deriveRewardProfile in CognitiveDerivationEngine

**Files:**
- Modify: `cognitive-index/src/main/java/io/casehub/neocortex/cognitive/index/CognitiveDerivationEngine.java:277-322` (derive method + new static method)
- Test: `cognitive-index/src/test/java/io/casehub/neocortex/cognitive/index/CognitiveDerivationEngineRewardProfileTest.java`

**Interfaces:**
- Consumes: `DispositionAxes` (from `DescriptorView`), `List<PersonalityFacet>` (from descriptor), `Ctx` (observability)
- Produces: `RewardProfile deriveRewardProfile(DispositionAxes axes, List<PersonalityFacet> facets)` — returns `RewardProfile(FeedbackSpeed, NoveltyDemand, MasterySatisfaction)` or null when axes is null

- [ ] **Step 1: Write failing tests for deriveRewardProfile**

Create `CognitiveDerivationEngineRewardProfileTest.java`:

```java
package io.casehub.neocortex.cognitive.index;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class CognitiveDerivationEngineRewardProfileTest {

    @Test
    void boldFlexible_fastFeedback_highNovelty_moderateMastery() {
        var axes = new DispositionAxes("collaborative", "flexible",
                "bold", "autonomous", "competing");
        var rp = CognitiveDerivationEngine.deriveRewardProfile(axes, List.of());
        assertEquals(FeedbackSpeed.FAST, rp.feedbackSpeed());
        assertEquals(NoveltyDemand.HIGH, rp.noveltyDemand());
        assertEquals(MasterySatisfaction.MODERATE, rp.masterySatisfaction());
    }

    @Test
    void conservativeStrict_slowFeedback_lowNovelty_highMastery() {
        var axes = new DispositionAxes("facilitative", "strict",
                "conservative", "autonomous", "collaborating");
        var rp = CognitiveDerivationEngine.deriveRewardProfile(axes, List.of());
        assertEquals(FeedbackSpeed.SLOW, rp.feedbackSpeed());
        assertEquals(NoveltyDemand.LOW, rp.noveltyDemand());
        assertEquals(MasterySatisfaction.HIGH, rp.masterySatisfaction());
    }

    @Test
    void measuredPrincipled_allModerate() {
        var axes = new DispositionAxes("collaborative", "principled",
                "measured", "semi-autonomous", "accommodating");
        var rp = CognitiveDerivationEngine.deriveRewardProfile(axes, List.of());
        assertEquals(FeedbackSpeed.MODERATE, rp.feedbackSpeed());
        assertEquals(NoveltyDemand.MODERATE, rp.noveltyDemand());
        assertEquals(MasterySatisfaction.MODERATE, rp.masterySatisfaction());
    }

    @Test
    void nullAxes_returnsNull() {
        assertNull(CognitiveDerivationEngine.deriveRewardProfile(null, List.of()));
    }

    @Test
    void impulsivityShiftsFeedbackSpeedUp() {
        var axes = new DispositionAxes("collaborative", "principled",
                "measured", "semi-autonomous", "accommodating");
        var facets = List.of(new PersonalityFacet(PersonalityFacet.IMPULSIVITY, 0.9));
        var rp = CognitiveDerivationEngine.deriveRewardProfile(axes, facets);
        assertEquals(FeedbackSpeed.FAST, rp.feedbackSpeed());
    }

    @Test
    void rigidPerfectionismShiftsMasterySatisfactionUp() {
        var axes = new DispositionAxes("collaborative", "flexible",
                "bold", "autonomous", "competing");
        var facets = List.of(
                new PersonalityFacet(PersonalityFacet.RIGID_PERFECTIONISM, 0.9));
        var rp = CognitiveDerivationEngine.deriveRewardProfile(axes, facets);
        assertEquals(MasterySatisfaction.HIGH, rp.masterySatisfaction());
    }

    @Test
    void withdrawalShiftsNoveltyDemandDown() {
        var axes = new DispositionAxes("collaborative", "principled",
                "measured", "semi-autonomous", "accommodating");
        var facets = List.of(new PersonalityFacet(PersonalityFacet.WITHDRAWAL, 0.9));
        var rp = CognitiveDerivationEngine.deriveRewardProfile(axes, facets);
        assertEquals(NoveltyDemand.LOW, rp.noveltyDemand());
    }
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl cognitive-index -Dtest=CognitiveDerivationEngineRewardProfileTest -DfailIfNoTests=false`
Expected: compilation failure — `deriveRewardProfile` does not exist

- [ ] **Step 3: Add axis maps and implement deriveRewardProfile**

Add to `CognitiveDerivationEngine.java` — three axis maps (before `canon()`) and the derivation method (after `deriveHabitDefaults`):

```java
// --- Reward profile axis maps ---
private static final Map<String, Double> RISK_FEEDBACK_SPEED = Map.of(
        "bold", 0.8, "measured", 0.5, "conservative", 0.2);

private static final Map<String, Double> RULE_FEEDBACK_SPEED = Map.of(
        "flexible", 0.15, "principled", 0.0, "strict", -0.15);

private static final Map<String, Double> RISK_NOVELTY_DEMAND = Map.of(
        "bold", 0.8, "measured", 0.5, "conservative", 0.2);

private static final Map<String, Double> RULE_MASTERY_SATISFACTION = Map.of(
        "strict", 0.8, "principled", 0.6, "flexible", 0.3);
```

```java
static RewardProfile deriveRewardProfile(DispositionAxes axes,
                                         List<PersonalityFacet> facets) {
    return deriveRewardProfile(axes, facets, Ctx.NOOP);
}

static RewardProfile deriveRewardProfile(DispositionAxes axes,
                                         List<PersonalityFacet> facets,
                                         Ctx ctx) {
    axes = canon(axes);
    if (axes == null) { return null; }
    ctx.stageStart("deriveRewardProfile");

    // feedbackSpeed
    double fs = RISK_FEEDBACK_SPEED.getOrDefault(lower(axes.riskAppetite()), 0.5)
              + RULE_FEEDBACK_SPEED.getOrDefault(lower(axes.ruleFollowing()), 0.0);
    ctx.base("feedbackSpeed", fs);
    if (facets != null && !facets.isEmpty()) {
        double im = facetScore(facets, PersonalityFacet.IMPULSIVITY, 0.5);
        double rp = facetScore(facets, PersonalityFacet.RIGID_PERFECTIONISM, 0.5);
        double rt = facetScore(facets, PersonalityFacet.RISK_TAKING, 0.5);
        double fs0 = fs;
        fs += (im - 0.5) * 0.15;
        ctx.mod(PersonalityFacet.IMPULSIVITY, im, "feedbackSpeed", fs0, fs);
        fs0 = fs; fs -= (rp - 0.5) * 0.10;
        ctx.mod(PersonalityFacet.RIGID_PERFECTIONISM, rp, "feedbackSpeed", fs0, fs);
        fs0 = fs; fs += (rt - 0.5) * 0.10;
        ctx.mod(PersonalityFacet.RISK_TAKING, rt, "feedbackSpeed", fs0, fs);
    }
    fs = clamp01(fs);
    ctx.output("feedbackSpeed", fs);

    // noveltyDemand
    double nd = RISK_NOVELTY_DEMAND.getOrDefault(lower(axes.riskAppetite()), 0.5);
    ctx.base("noveltyDemand", nd);
    if (facets != null && !facets.isEmpty()) {
        double rt = facetScore(facets, PersonalityFacet.RISK_TAKING, 0.5);
        double im = facetScore(facets, PersonalityFacet.IMPULSIVITY, 0.5);
        double wd = facetScore(facets, PersonalityFacet.WITHDRAWAL, 0.5);
        double ax = facetScore(facets, PersonalityFacet.ANXIOUSNESS, 0.5);
        double nd0 = nd;
        nd += (rt - 0.5) * 0.15;
        ctx.mod(PersonalityFacet.RISK_TAKING, rt, "noveltyDemand", nd0, nd);
        nd0 = nd; nd += (im - 0.5) * 0.10;
        ctx.mod(PersonalityFacet.IMPULSIVITY, im, "noveltyDemand", nd0, nd);
        nd0 = nd; nd -= (wd - 0.5) * 0.15;
        ctx.mod(PersonalityFacet.WITHDRAWAL, wd, "noveltyDemand", nd0, nd);
        nd0 = nd; nd -= (ax - 0.5) * 0.10;
        ctx.mod(PersonalityFacet.ANXIOUSNESS, ax, "noveltyDemand", nd0, nd);
    }
    nd = clamp01(nd);
    ctx.output("noveltyDemand", nd);

    // masterySatisfaction
    double ms = RULE_MASTERY_SATISFACTION.getOrDefault(
            lower(axes.ruleFollowing()), 0.5);
    ctx.base("masterySatisfaction", ms);
    if (facets != null && !facets.isEmpty()) {
        double rp = facetScore(facets, PersonalityFacet.RIGID_PERFECTIONISM, 0.5);
        double pe = facetScore(facets, PersonalityFacet.PERSEVERATION, 0.5);
        double im = facetScore(facets, PersonalityFacet.IMPULSIVITY, 0.5);
        double ms0 = ms;
        ms += (rp - 0.5) * 0.15;
        ctx.mod(PersonalityFacet.RIGID_PERFECTIONISM, rp, "masterySatisfaction", ms0, ms);
        ms0 = ms; ms += (pe - 0.5) * 0.10;
        ctx.mod(PersonalityFacet.PERSEVERATION, pe, "masterySatisfaction", ms0, ms);
        ms0 = ms; ms -= (im - 0.5) * 0.10;
        ctx.mod(PersonalityFacet.IMPULSIVITY, im, "masterySatisfaction", ms0, ms);
    }
    ms = clamp01(ms);
    ctx.output("masterySatisfaction", ms);

    ctx.stageEnd();

    return new RewardProfile(
            fs > 0.67 ? FeedbackSpeed.FAST
                    : fs < 0.33 ? FeedbackSpeed.SLOW : FeedbackSpeed.MODERATE,
            nd > 0.67 ? NoveltyDemand.HIGH
                    : nd < 0.33 ? NoveltyDemand.LOW : NoveltyDemand.MODERATE,
            ms > 0.67 ? MasterySatisfaction.HIGH
                    : ms < 0.33 ? MasterySatisfaction.LOW
                    : MasterySatisfaction.MODERATE);
}
```

- [ ] **Step 4: Wire into derive() method**

In the `derive()` method (line 277), after `HabitDefaults` derivation (line 300) and before the `BehavioralDefaults` construction (line 316):

Add:
```java
RewardProfile           rewardProfile = deriveRewardProfile(axes, facets, ctx);
```

Change line 316 from:
```java
var behavioralDefaults = new BehavioralDefaults(curiosity, temporalFocus, socialCognition, cbrStrategy, habitDefaults, null);
```
to:
```java
var behavioralDefaults = new BehavioralDefaults(curiosity, temporalFocus, socialCognition, cbrStrategy, habitDefaults,
        rewardProfile != null ? new AffinityProfile(List.of(), rewardProfile) : null);
```

- [ ] **Step 5: Run tests to verify they pass**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl cognitive-index -Dtest=CognitiveDerivationEngineRewardProfileTest`
Expected: all 7 tests pass

- [ ] **Step 6: Run full cognitive-index test suite**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl cognitive-index`
Expected: all tests pass, including existing `AffinityProfileTest` and `AffinityProfileYamlTest`

- [ ] **Step 7: Commit**

```bash
git add cognitive-index/src/main/java/io/casehub/neocortex/cognitive/index/CognitiveDerivationEngine.java
git add cognitive-index/src/test/java/io/casehub/neocortex/cognitive/index/CognitiveDerivationEngineRewardProfileTest.java
git commit -m "feat: derive RewardProfile from disposition in CognitiveDerivationEngine

Adds deriveRewardProfile() with three outputs:
- feedbackSpeed from riskAppetite + ruleFollowing + Impulsivity/RigidPerfectionism/RiskTaking
- noveltyDemand from riskAppetite + RiskTaking/Impulsivity/Withdrawal/Anxiousness
- masterySatisfaction from ruleFollowing + RigidPerfectionism/Perseveration/Impulsivity

Wired into derive() so every agent gets a RewardProfile from disposition.

Refs #543"
```

---

## Batch 2: Production profile authoring + generator wiring

### Task 2: Add affinity profiles to production YAMLs

**Files:**
- Modify: `cognitive-runtime/src/main/resources/cognitive-profiles/bold-strategist.yaml`
- Modify: `cognitive-runtime/src/main/resources/cognitive-profiles/stoic-mentor.yaml`
- Modify: `cognitive-runtime/src/main/resources/cognitive-profiles/thorough-planner.yaml`
- Modify: `cognitive-runtime/src/main/resources/cognitive-profiles/pragmatic-assistant.yaml`
- Test: `cognitive-index/src/test/java/io/casehub/neocortex/cognitive/index/AffinityProfileYamlTest.java` (extend existing)

**Interfaces:**
- Consumes: Existing YAML parsing via `CognitiveDefaultsRegistry`
- Produces: Each profile's `defaults.affinityProfile()` returns non-null `AffinityProfile` with seeded affinities

- [ ] **Step 1: Write failing tests for production profile affinities**

Add to `AffinityProfileYamlTest.java`:

```java
@Test
void boldStrategistHasAffinities() throws Exception {
    var registry = CognitiveDefaultsRegistry.loadFromClasspath(
            "cognitive-profiles/", getClass().getClassLoader());
    var defaults = registry.forAgent("bold-strategist").orElseThrow();
    var ap = defaults.affinityProfile();
    assertNotNull(ap);
    assertEquals(2, ap.seeded().size());
    assertEquals("strategic-analysis", ap.seeded().get(0).domain());
    assertEquals(0.8, ap.seeded().get(0).strength());
    assertEquals("innovation", ap.seeded().get(1).domain());
    assertEquals(0.7, ap.seeded().get(1).strength());
    assertNotNull(ap.seeded().get(1).content());
}

@Test
void stoicMentorHasAffinities() throws Exception {
    var registry = CognitiveDefaultsRegistry.loadFromClasspath(
            "cognitive-profiles/", getClass().getClassLoader());
    var defaults = registry.forAgent("stoic-mentor").orElseThrow();
    var ap = defaults.affinityProfile();
    assertNotNull(ap);
    assertEquals(2, ap.seeded().size());
    assertEquals("mastery-and-competence", ap.seeded().get(0).domain());
    assertEquals("intellectual-competence", ap.seeded().get(0).subdomain());
}

@Test
void thoroughPlannerHasAffinities() throws Exception {
    var registry = CognitiveDefaultsRegistry.loadFromClasspath(
            "cognitive-profiles/", getClass().getClassLoader());
    var defaults = registry.forAgent("thorough-planner").orElseThrow();
    var ap = defaults.affinityProfile();
    assertNotNull(ap);
    assertEquals(2, ap.seeded().size());
    assertEquals("systematic-analysis", ap.seeded().get(0).domain());
}

@Test
void pragmaticAssistantHasAffinities() throws Exception {
    var registry = CognitiveDefaultsRegistry.loadFromClasspath(
            "cognitive-profiles/", getClass().getClassLoader());
    var defaults = registry.forAgent("pragmatic-assistant").orElseThrow();
    var ap = defaults.affinityProfile();
    assertNotNull(ap);
    assertEquals(2, ap.seeded().size());
    assertEquals("practical-problem-solving", ap.seeded().get(0).domain());
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl cognitive-index -Dtest=AffinityProfileYamlTest`
Expected: 4 new tests fail (affinityProfile is null for production profiles)

- [ ] **Step 3: Add affinity sections to bold-strategist.yaml**

Append to end of file:

```yaml

  affinityProfile:
    seeded:
      - domain: strategic-analysis
        strength: 0.8
      - domain: innovation
        strength: 0.7
        content: "Find unconventional approaches to hard problems"
```

Note: indented under `behavioralDefaults:` (same level as `curiosity:`)

- [ ] **Step 4: Add affinity sections to stoic-mentor.yaml**

Append to end of file:

```yaml

  affinityProfile:
    seeded:
      - domain: mastery-and-competence
        subdomain: intellectual-competence
        strength: 0.8
      - domain: philosophical-reflection
        strength: 0.6
        content: "Understand principles that govern effective action"
```

- [ ] **Step 5: Add affinity sections to thorough-planner.yaml**

Append to end of file:

```yaml

  affinityProfile:
    seeded:
      - domain: systematic-analysis
        strength: 0.8
      - domain: mastery-and-competence
        subdomain: methodological-competence
        strength: 0.7
```

- [ ] **Step 6: Add affinity sections to pragmatic-assistant.yaml**

Append to end of file:

```yaml

  affinityProfile:
    seeded:
      - domain: practical-problem-solving
        strength: 0.7
      - domain: interpersonal-effectiveness
        strength: 0.6
        content: "Help people get what they need"
```

- [ ] **Step 7: Run tests to verify they pass**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl cognitive-index -Dtest=AffinityProfileYamlTest`
Expected: all tests pass (existing + 4 new)

- [ ] **Step 8: Commit**

```bash
git add cognitive-runtime/src/main/resources/cognitive-profiles/bold-strategist.yaml
git add cognitive-runtime/src/main/resources/cognitive-profiles/stoic-mentor.yaml
git add cognitive-runtime/src/main/resources/cognitive-profiles/thorough-planner.yaml
git add cognitive-runtime/src/main/resources/cognitive-profiles/pragmatic-assistant.yaml
git add cognitive-index/src/test/java/io/casehub/neocortex/cognitive/index/AffinityProfileYamlTest.java
git commit -m "feat: add authored affinity profiles to production cognitive profiles

Each profile gets domain affinities grounded in its character concept:
- bold-strategist: strategic-analysis, innovation
- stoic-mentor: mastery-and-competence (intellectual), philosophical-reflection
- thorough-planner: systematic-analysis, mastery-and-competence (methodological)
- pragmatic-assistant: practical-problem-solving, interpersonal-effectiveness

Refs #543"
```

### Task 3: Wire writeAffinityGoals into CognitiveGraphGenerator

**Files:**
- Modify: `memory-seeding/src/main/java/io/casehub/neocortex/memory/seeding/synthetic/CognitiveGraphGenerator.java:18-56`
- Modify: `memory-seeding/src/test/java/io/casehub/neocortex/memory/seeding/synthetic/CognitiveGraphGeneratorTest.java`

**Interfaces:**
- Consumes: `SyntheticGraphWriter.writeAffinityGoals(String, String, AffinityProfile, MindMapStore)` returns `int`
- Consumes: `GenerationRequest.defaults().affinityProfile()` returns `AffinityProfile` or null
- Produces: `GenerationResult.affinityGoalsCreated()` reflects actual count

- [ ] **Step 1: Write failing test for affinity goal generation**

Add to `CognitiveGraphGeneratorTest.java`:

```java
@Test
void generateCreatesAffinityGoalsWhenProfilePresent() {
    var affinityProfile = new AffinityProfile(List.of(
            new SeededAffinity("strategic-analysis", null, 0.8, null),
            new SeededAffinity("innovation", null, 0.7,
                    "Find unconventional approaches")),
            null);
    var defaults = CognitiveDefaults.empty(AGENT_ID)
            .withBehavioralDefaults(new BehavioralDefaults(
                    null, null, null, null, null, affinityProfile));
    var request = new GenerationRequest(AGENT_ID, TENANT_ID, defaults,
            disposition, mindMapStore, memoryStore, capsEngine, null, config);
    var result = generator.generate(request);
    assertEquals(2, result.affinityGoalsCreated());
}

@Test
void generateSkipsAffinityGoalsWhenNoProfile() {
    var defaults = CognitiveDefaults.empty(AGENT_ID);
    var request = new GenerationRequest(AGENT_ID, TENANT_ID, defaults,
            disposition, mindMapStore, memoryStore, capsEngine, null, config);
    var result = generator.generate(request);
    assertEquals(0, result.affinityGoalsCreated());
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl memory-seeding -Dtest=CognitiveGraphGeneratorTest#generateCreatesAffinityGoalsWhenProfilePresent`
Expected: FAIL — affinityGoalsCreated is 0

- [ ] **Step 3: Wire writeAffinityGoals into generate()**

In `CognitiveGraphGenerator.generate()`, after the `SyntheticGraphWriter.write()` call (line 40-43) and before the return (line 45):

```java
int affinityGoals = 0;
var affinityProfile = request.defaults().affinityProfile();
if (affinityProfile != null && !affinityProfile.seeded().isEmpty()) {
    affinityGoals = SyntheticGraphWriter.writeAffinityGoals(
            request.agentId(), request.tenantId(),
            affinityProfile, request.mindMapStore());
}
```

Update the return statement to use `affinityGoals` instead of hardcoded `0`:

```java
return new GenerationResult(
        request.agentId(), request.tenantId(),
        writeResult.memoriesCreated(),
        writeResult.cognitiveNodesCreated(),
        writeResult.behaviouralNodesCreated(),
        writeResult.affectPointsCreated(),
        writeResult.driveSeedsCreated(),
        affinityGoals,
        situations.stream().map(ArchetypalSituation::inputNodeId).toList(),
        false
);
```

- [ ] **Step 4: Add import for AffinityProfile**

Add to imports in `CognitiveGraphGenerator.java`:

```java
import io.casehub.neocortex.cognitive.index.AffinityProfile;
```

(Note: `SyntheticGraphWriter` is already in the same package, no import needed for it.)

- [ ] **Step 5: Run tests to verify they pass**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl memory-seeding -Dtest=CognitiveGraphGeneratorTest`
Expected: all tests pass

- [ ] **Step 6: Run full memory-seeding test suite**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl memory-seeding`
Expected: all tests pass, including existing `AffinityGoalSeedingTest`

- [ ] **Step 7: Commit**

```bash
git add memory-seeding/src/main/java/io/casehub/neocortex/memory/seeding/synthetic/CognitiveGraphGenerator.java
git add memory-seeding/src/test/java/io/casehub/neocortex/memory/seeding/synthetic/CognitiveGraphGeneratorTest.java
git commit -m "feat: wire writeAffinityGoals into CognitiveGraphGenerator

generate() now calls SyntheticGraphWriter.writeAffinityGoals() when
the request's CognitiveDefaults has a non-empty AffinityProfile.
affinityGoalsCreated in GenerationResult reflects the actual count.

Closes #543"
```

- [ ] **Step 8: Run full build**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn clean install -DskipTests=false`
Expected: BUILD SUCCESS

## References

- docs/specs/issue-543-affinity-profile-yaml/2026-12-07-affinity-profile-design.md — design spec
- cognitive-index/src/main/java/io/casehub/neocortex/cognitive/index/CognitiveDerivationEngine.java:277-322 — derive() method
- cognitive-index/src/main/java/io/casehub/neocortex/cognitive/index/CognitiveDerivationEngine.java:578-619 — deriveCbrStrategy pattern
- cognitive-index/src/main/java/io/casehub/neocortex/cognitive/index/AffinityProfile.java — data model
- cognitive-index/src/main/java/io/casehub/neocortex/cognitive/index/RewardProfile.java — target type
- memory-seeding/src/main/java/io/casehub/neocortex/memory/seeding/synthetic/CognitiveGraphGenerator.java:18-56 — generate() method
- memory-seeding/src/main/java/io/casehub/neocortex/memory/seeding/synthetic/SyntheticGraphWriter.java:195-226 — writeAffinityGoals()
- memory-seeding/src/main/java/io/casehub/neocortex/memory/seeding/synthetic/GenerationResult.java:13 — affinityGoalsCreated field
- GitHub #543 — focal issue
- GitHub #538 — parent epic

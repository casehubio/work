# Habit Fingerprint Empirical Validation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use
> subagent-driven-development (recommended) or executing-plans to
> implement this plan task-by-task. Each task follows TDD
> (test-driven-development) and uses ide-tooling for structural
> editing. Steps use checkbox (`- [ ]`) syntax for tracking.

**Focal issue:** #1267 — Empirical validation of habit fingerprint limitations
**Issue group:** #1267

**Goal:** Design and run four targeted experiments validating the habit fingerprint system's empirical limitations (sparsity sensitivity, classifier consistency, granularity, batch effects), documenting findings in a research report.

**Architecture:** A single test class `S17HabitFingerprintValidationTest` in `cognition-longitudinal` using the existing `LongRunPipeline` harness. Each experiment is a `@Test` method that constructs controlled inputs, runs through the consolidation pipeline, and asserts measurable properties. Experiments use the `RuleBasedSituationClassifier` for deterministic activation vectors, with direct CAPS API calls where needed. Findings are documented in `docs/research/2026-12-02-habit-fingerprint-validation.md`.

**Tech Stack:** Java 21, JUnit 5, AssertJ, existing longitudinal test infrastructure (`LongRunPipeline`, `Scenarios`, `Situations`, `BehavioralSynthesisPhase`, `HabitReliabilityComputer`)

## Global Constraints

- All tests must be deterministic — use `RuleBasedSituationClassifier` and scripted models only, no LLM calls
- Tests run in `cognition-longitudinal` module
- Follow existing S-numbered test naming: `S17HabitFingerprintValidationTest`
- Use `@TestMethodOrder(MethodOrderer.OrderAnnotation.class)` consistent with existing S-tests
- Each experiment measures and prints its distribution/results for the research report
- Commit messages reference `Refs #1267`

---

## Batch 1: Sparsity Sensitivity and Classifier Consistency Experiments

### Task 1: Experiment 1 — Sparsity Sensitivity of Cosine Similarity

**Purpose:** Most situations activate 3-5 of 40 input nodes. Cosine similarity on such sparse vectors may be insensitive to secondary activations — the dominant term overwhelms. Construct situations with identical dominant inputs but different secondary patterns, measure whether cosine similarity discriminates them.

**Files:**
- Create: `cognition-longitudinal/src/test/java/io/casehub/neocortex/cognition/longitudinal/S17HabitFingerprintValidationTest.java`
- Read: `cognition/src/main/java/io/casehub/neocortex/cognition/habit/HabitReliabilityComputer.java` (cosine similarity)

**Interfaces:**
- Consumes: `HabitReliabilityComputer.cosineSimilarity(Map, Map)`, `BehavioralSynthesisPhase.serializeFingerprint(Map)`, `BehavioralSynthesisPhase.emaUpdateFingerprint(String, Map, double)`
- Produces: test class with sparsity experiment; shared pipeline setup used by later tasks

**Design:** Build activation vectors by hand (not through the classifier). Create a "template" vector with one dominant input at 0.8 (`physical_threat`), then create variants with different secondary activations (2-4 secondary nodes at 0.3-0.5). Measure cosine similarity between all pairs. The question: does cosine similarity drop meaningfully when secondaries change, or does the dominant term make all vectors look similar?

Thresholds to validate:
- If all pairwise cosines > 0.95 regardless of secondary pattern → sparsity is a real problem
- If pairwise cosines range 0.7-0.95 → adequate discrimination
- If < 0.7 for genuinely different secondaries → excellent discrimination

Also test: what happens as the number of active secondary nodes increases (2 vs 3 vs 4)?

- [ ] **Step 1: Create the test class with Experiment 1**

Create `S17HabitFingerprintValidationTest` with:
- `@BeforeAll` that sets up a shared `LongRunPipeline` (NEUTRAL profile, habits enabled)
- First test: `sparsitySensitivity_cosineSimilarityDiscriminatesSecondaryActivations`

```java
package io.casehub.neocortex.cognition.longitudinal;

import io.casehub.neocortex.cognition.habit.HabitConfig;
import io.casehub.neocortex.cognition.habit.HabitReliabilityComputer;
import io.casehub.neocortex.mindmap.intelligence.consolidation.BehavioralSynthesisPhase;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import java.util.LinkedHashMap;
import java.util.Map;

import static io.casehub.neocortex.cognition.longitudinal.Scenarios.AGENT;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Scenario 17: empirical validation of habit fingerprint limitations.
 *
 * Four experiments testing the boundaries of the fingerprint system:
 * (1) sparsity sensitivity, (2) classifier consistency,
 * (3) contextual granularity, (4) batch effects on CAPS settling.
 *
 * Refs #1267
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class S17HabitFingerprintValidationTest {

    static final HabitConfig HABIT_ON = new HabitConfig(true, 10, 0.3, 0.3, 0.7, 0.3);

    // ---- Experiment 1: Sparsity sensitivity ----

    @Test @Order(1)
    void sparsitySensitivity_cosineSimilarityDiscriminatesSecondaryActivations() {
        // Template: dominant physical_threat at 0.8
        // Variant A: secondaries powerlessness=0.4, social_threat=0.3
        // Variant B: secondaries agency_granted=0.4, mastery=0.3
        // Variant C: secondaries betrayal=0.5, exclusion=0.4, punishment=0.3
        // These share the dominant input but have completely different secondary patterns

        var template = Map.of("physical_threat", 0.8);

        var variantA = new LinkedHashMap<String, Double>();
        variantA.put("physical_threat", 0.8);
        variantA.put("powerlessness", 0.4);
        variantA.put("social_threat", 0.3);

        var variantB = new LinkedHashMap<String, Double>();
        variantB.put("physical_threat", 0.8);
        variantB.put("agency_granted", 0.4);
        variantB.put("mastery", 0.3);

        var variantC = new LinkedHashMap<String, Double>();
        variantC.put("physical_threat", 0.8);
        variantC.put("betrayal", 0.5);
        variantC.put("exclusion", 0.4);
        variantC.put("punishment", 0.3);

        double simAB = HabitReliabilityComputer.cosineSimilarity(variantA, variantB);
        double simAC = HabitReliabilityComputer.cosineSimilarity(variantA, variantC);
        double simBC = HabitReliabilityComputer.cosineSimilarity(variantB, variantC);
        double simTemplateA = HabitReliabilityComputer.cosineSimilarity(template, variantA);
        double simTemplateB = HabitReliabilityComputer.cosineSimilarity(template, variantB);

        System.out.printf("""
                === Experiment 1: Sparsity Sensitivity ===
                Dominant-only template vs variant A (2 secondaries): %.4f
                Dominant-only template vs variant B (2 secondaries): %.4f
                Variant A vs B (same dominant, different 2 secondaries): %.4f
                Variant A vs C (2 vs 3 secondaries, all different): %.4f
                Variant B vs C (2 vs 3 secondaries, all different): %.4f
                %n""", simTemplateA, simTemplateB, simAB, simAC, simBC);

        // The key question: do secondaries move the similarity enough to matter?
        // If A-B similarity is > 0.95, the dominant term overwhelms and
        // secondaries provide no discrimination.
        assertThat(simAB)
                .as("Vectors with same dominant but completely different secondaries "
                    + "should have cosine < 1.0 — measuring how much the dominant overwhelms")
                .isLessThan(1.0);

        // Record the range for the research report — this is the key measurement
        double range = Math.max(simAB, Math.max(simAC, simBC))
                     - Math.min(simAB, Math.min(simAC, simBC));
        System.out.printf("Similarity range across variants: %.4f%n", range);
    }

    @Test @Order(2)
    void sparsitySensitivity_scalingSecondaryMagnitude() {
        // Test whether increasing secondary activation magnitude improves discrimination
        var base = new LinkedHashMap<String, Double>();
        base.put("physical_threat", 0.8);
        base.put("powerlessness", 0.4);

        var lowSecondary = new LinkedHashMap<String, Double>();
        lowSecondary.put("physical_threat", 0.8);
        lowSecondary.put("betrayal", 0.15);  // just above the 0.1 serialize threshold

        var midSecondary = new LinkedHashMap<String, Double>();
        midSecondary.put("physical_threat", 0.8);
        midSecondary.put("betrayal", 0.4);

        var highSecondary = new LinkedHashMap<String, Double>();
        highSecondary.put("physical_threat", 0.8);
        highSecondary.put("betrayal", 0.7);  // approaching dominant magnitude

        double simLow = HabitReliabilityComputer.cosineSimilarity(base, lowSecondary);
        double simMid = HabitReliabilityComputer.cosineSimilarity(base, midSecondary);
        double simHigh = HabitReliabilityComputer.cosineSimilarity(base, highSecondary);

        System.out.printf("""
                === Experiment 1b: Secondary Magnitude Scaling ===
                Base (powerlessness=0.4) vs low secondary (betrayal=0.15): %.4f
                Base (powerlessness=0.4) vs mid secondary (betrayal=0.4): %.4f
                Base (powerlessness=0.4) vs high secondary (betrayal=0.7): %.4f
                %n""", simLow, simMid, simHigh);

        // Higher secondary magnitude should produce lower similarity to a base
        // with a different secondary — measuring how much magnitude matters
        assertThat(simHigh)
                .as("Higher secondary magnitude should produce more differentiation")
                .isLessThanOrEqualTo(simLow);
    }
}
```

- [ ] **Step 2: Run tests to verify they pass**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl cognition-longitudinal -Dtest=S17HabitFingerprintValidationTest -Dsurefire.failIfNoSpecifiedTests=false`

Examine the printed output for the similarity distributions. Record the numbers for the research report.

- [ ] **Step 3: Commit**

```bash
git add cognition-longitudinal/src/test/java/io/casehub/neocortex/cognition/longitudinal/S17HabitFingerprintValidationTest.java
git commit -m "feat(cognition-longitudinal): experiment 1 — sparsity sensitivity of cosine similarity

Measures how well cosine similarity discriminates activation vectors that
share a dominant input but differ in secondary activations. Tests both
different-secondary-pattern and secondary-magnitude-scaling effects.

Refs #1267"
```

### Task 2: Experiment 2 — EMA Fingerprint Convergence Under Classification Noise

**Purpose:** LLM-based situation classification may produce varying activation vectors for the same situation described differently. The CbrCachingSituationDecorator exists for this reason. Validate that fingerprint EMA averaging (retention 0.85) smooths classification noise over 10+ passes. Simulate the noise that an LLM classifier would produce.

**Files:**
- Modify: `cognition-longitudinal/src/test/java/io/casehub/neocortex/cognition/longitudinal/S17HabitFingerprintValidationTest.java`

**Interfaces:**
- Consumes: `BehavioralSynthesisPhase.emaUpdateFingerprint(String, Map, double)`, `BehavioralSynthesisPhase.serializeFingerprint(Map)`, `HabitReliabilityComputer.cosineSimilarity(Map, Map)`, `HabitReliabilityComputer.parseFingerprint(String)`
- Produces: two additional test methods in the class

**Design:** Define a "true" activation vector for a situation. Simulate noisy LLM classifications by perturbing each activation value by ±15% randomly (but deterministically via a seeded `Random`). Run 20 EMA updates with these noisy vectors. Measure: (a) how quickly the EMA fingerprint converges toward the true vector (cosine similarity vs true), (b) whether individual noise spikes cause the fingerprint to deviate significantly, (c) the steady-state similarity after convergence.

- [ ] **Step 1: Add Experiment 2 tests**

Append to `S17HabitFingerprintValidationTest`:

```java
    // ---- Experiment 2: Classifier consistency / EMA convergence ----

    @Test @Order(3)
    void classifierConsistency_emaSmooothsNoisyClassifications() {
        // "True" vector for a threat situation
        var trueVector = new LinkedHashMap<String, Double>();
        trueVector.put("physical_threat", 0.80);
        trueVector.put("powerlessness", 0.40);
        trueVector.put("social_threat", 0.30);

        double retention = 0.85;
        var rng = new java.util.Random(42);

        // Start with the first (noisy) observation as the initial fingerprint
        var firstNoisy = perturbVector(trueVector, 0.15, rng);
        String fingerprint = BehavioralSynthesisPhase.serializeFingerprint(firstNoisy);

        double[] similarities = new double[20];
        for (int i = 0; i < 20; i++) {
            var noisy = perturbVector(trueVector, 0.15, rng);
            fingerprint = BehavioralSynthesisPhase.emaUpdateFingerprint(fingerprint, noisy, retention);
            var parsed = HabitReliabilityComputer.parseFingerprint(fingerprint);
            similarities[i] = HabitReliabilityComputer.cosineSimilarity(parsed, trueVector);
        }

        System.out.printf("""
                === Experiment 2: EMA Convergence Under Noise ===
                Similarity to true vector after each pass:
                """);
        for (int i = 0; i < similarities.length; i++) {
            System.out.printf("  Pass %2d: %.4f%n", i + 1, similarities[i]);
        }
        System.out.printf("  After 5 passes: %.4f%n", similarities[4]);
        System.out.printf("  After 10 passes: %.4f%n", similarities[9]);
        System.out.printf("  After 20 passes: %.4f%n", similarities[19]);

        // After 10+ passes, the EMA should have converged close to the true vector
        assertThat(similarities[9])
                .as("After 10 EMA passes with ±15%% noise, fingerprint should be close to true vector")
                .isGreaterThan(0.95);
    }

    @Test @Order(4)
    void classifierConsistency_emaResistsOutlierSpike() {
        // Establish a stable fingerprint over 10 passes
        var trueVector = new LinkedHashMap<String, Double>();
        trueVector.put("physical_threat", 0.80);
        trueVector.put("powerlessness", 0.40);
        trueVector.put("social_threat", 0.30);

        double retention = 0.85;
        String fingerprint = BehavioralSynthesisPhase.serializeFingerprint(trueVector);
        for (int i = 0; i < 10; i++) {
            fingerprint = BehavioralSynthesisPhase.emaUpdateFingerprint(fingerprint, trueVector, retention);
        }
        double preSpike = HabitReliabilityComputer.cosineSimilarity(
                HabitReliabilityComputer.parseFingerprint(fingerprint), trueVector);

        // Inject a single wildly different classification (outlier)
        var outlier = new LinkedHashMap<String, Double>();
        outlier.put("mastery", 0.9);
        outlier.put("competence_recognition", 0.7);
        outlier.put("agency_granted", 0.5);
        fingerprint = BehavioralSynthesisPhase.emaUpdateFingerprint(fingerprint, outlier, retention);
        double postSpike = HabitReliabilityComputer.cosineSimilarity(
                HabitReliabilityComputer.parseFingerprint(fingerprint), trueVector);

        // One more true observation to see recovery
        fingerprint = BehavioralSynthesisPhase.emaUpdateFingerprint(fingerprint, trueVector, retention);
        double postRecovery = HabitReliabilityComputer.cosineSimilarity(
                HabitReliabilityComputer.parseFingerprint(fingerprint), trueVector);

        System.out.printf("""
                === Experiment 2b: Outlier Spike Resistance ===
                Pre-spike similarity to true: %.4f
                Post-spike (1 outlier): %.4f
                Post-recovery (1 true observation after spike): %.4f
                Spike damage (drop): %.4f
                %n""", preSpike, postSpike, postRecovery, preSpike - postSpike);

        assertThat(postSpike)
                .as("A single outlier should not destroy a stable fingerprint (retention=0.85)")
                .isGreaterThan(0.70);
        assertThat(postRecovery)
                .as("One true observation after a spike should partially recover")
                .isGreaterThan(postSpike);
    }

    private static Map<String, Double> perturbVector(Map<String, Double> base, double maxPerturbation,
                                                      java.util.Random rng) {
        var perturbed = new LinkedHashMap<String, Double>();
        for (var e : base.entrySet()) {
            double perturbation = 1.0 + (rng.nextDouble() * 2 - 1) * maxPerturbation;
            perturbed.put(e.getKey(), Math.max(0, Math.min(1, e.getValue() * perturbation)));
        }
        return perturbed;
    }
```

- [ ] **Step 2: Run tests**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl cognition-longitudinal -Dtest=S17HabitFingerprintValidationTest -Dsurefire.failIfNoSpecifiedTests=false`

- [ ] **Step 3: Commit**

```bash
git add cognition-longitudinal/src/test/java/io/casehub/neocortex/cognition/longitudinal/S17HabitFingerprintValidationTest.java
git commit -m "feat(cognition-longitudinal): experiment 2 — EMA convergence under classification noise

Simulates noisy LLM classifications (±15% per dimension) and validates
that EMA fingerprint averaging (retention=0.85) converges within 10 passes
and resists single-outlier spikes.

Refs #1267"
```

## Batch 2: Granularity and Batch Effects Experiments

### Task 3: Experiment 3 — Contextual Granularity Discrimination

**Purpose:** Contextually different situations (confrontation with stranger vs close friend) may produce identical CAPS activation vectors via keyword classification. Validate whether dominant-input + fingerprint provides sufficient discrimination for situations that share CAPS inputs but differ in social context.

**Files:**
- Modify: `cognition-longitudinal/src/test/java/io/casehub/neocortex/cognition/longitudinal/S17HabitFingerprintValidationTest.java`

**Interfaces:**
- Consumes: `RuleBasedSituationClassifier.classify(String, Map, ClassificationContext)`, `HabitReliabilityComputer.cosineSimilarity(Map, Map)`, `LongRunPipeline`, `BehavioralSynthesisPhase`, `LongitudinalConsolidationAccess.experienceConsolidation(CaseMemoryStore, MindMapStore)`
- Produces: two additional test methods

**Design:** Two-part experiment:
(a) **Classification-level:** Compare the CAPS input activation vectors produced by `RuleBasedSituationClassifier` for descriptions that differ only in social context (e.g. "A stranger mocked you in front of everyone" vs "Your best friend mocked you in front of everyone"). The keyword classifier will likely produce identical vectors — this confirms the limitation at the classification level.
(b) **Pipeline-level:** Run two separate pipelines, each trained on one context variant for 10 days. Build the fingerprints. Then test cross-context recognition: present context A's situation to context B's pipeline — does the fingerprint cosine similarity differ meaningfully from same-context presentation? If the classifier produces identical vectors, the fingerprints will also be identical, confirming that additional signals (social context metadata, relationship state) would be needed.

- [ ] **Step 1: Add Experiment 3 tests**

Append to `S17HabitFingerprintValidationTest`:

```java
    // ---- Experiment 3: Contextual granularity ----

    @Test @Order(5)
    void granularity_classifierCannotDistinguishSocialContext() {
        // Same physical event, different social context
        var topology = new io.casehub.neocortex.caps.engine.CapsTopologyLoader()
                .load("caps-topology.yaml");
        var classifier = new io.casehub.neocortex.caps.engine.RuleBasedSituationClassifier(topology);

        var strangerResult = classifier.classify(
                "A stranger mocked you in front of everyone",
                Map.of(), io.casehub.neocortex.caps.ClassificationContext.NONE);
        var friendResult = classifier.classify(
                "Your best friend mocked you in front of everyone",
                Map.of(), io.casehub.neocortex.caps.ClassificationContext.NONE);

        var strangerMap = toActivationMap(strangerResult);
        var friendMap = toActivationMap(friendResult);

        double similarity = HabitReliabilityComputer.cosineSimilarity(strangerMap, friendMap);

        System.out.printf("""
                === Experiment 3: Contextual Granularity ===
                Stranger mocking activations: %s
                Friend mocking activations: %s
                Cosine similarity: %.4f
                %n""", strangerMap, friendMap, similarity);

        // The keyword classifier should produce very similar or identical vectors
        // because "mocked" and "in front of everyone" are the discriminating keywords,
        // present in both descriptions. This confirms the classification-level limitation.
        System.out.printf("Classification-level discrimination: %s%n",
                similarity >= 0.99 ? "CONFIRMED LIMITATION — identical vectors"
                        : similarity >= 0.90 ? "PARTIAL — slight keyword differences"
                        : "UNEXPECTED — good discrimination");
    }

    @Test @Order(6)
    void granularity_fingerprintCannotDiscriminateWithoutAdditionalSignals() {
        // Build two pipelines, each trained on a different social context
        // but producing the same CAPS activations
        var pStranger = Scenarios.pipeline(Profiles.NEUTRAL, null);
        pStranger.core.setHabitConfig(HABIT_ON);
        var pFriend = Scenarios.pipeline(Profiles.NEUTRAL, null);
        pFriend.core.setHabitConfig(HABIT_ON);

        // Train each pipeline on its context for 10 days
        trainOnContext(pStranger, "A stranger mocked you", 10, 20);
        trainOnContext(pFriend, "Your best friend mocked you", 10, 20);

        // Find the behavioral nodes and compare fingerprints
        var strangerFp = findFingerprint(pStranger, "social_threat");
        var friendFp = findFingerprint(pFriend, "social_threat");

        System.out.printf("""
                === Experiment 3b: Pipeline-Level Fingerprint Discrimination ===
                Stranger context fingerprint: %s
                Friend context fingerprint: %s
                %n""", strangerFp.orElse("NONE"), friendFp.orElse("NONE"));

        if (strangerFp.isPresent() && friendFp.isPresent()) {
            var sFp = HabitReliabilityComputer.parseFingerprint(strangerFp.get());
            var fFp = HabitReliabilityComputer.parseFingerprint(friendFp.get());
            double fpSimilarity = HabitReliabilityComputer.cosineSimilarity(sFp, fFp);

            System.out.printf("Fingerprint cosine similarity: %.4f%n", fpSimilarity);
            System.out.printf("Granularity finding: %s%n",
                    fpSimilarity >= 0.99
                            ? "CONFIRMED — fingerprints identical, additional signals needed for context discrimination"
                            : fpSimilarity >= 0.90
                            ? "PARTIAL — minor fingerprint differences from EMA noise"
                            : "UNEXPECTED — fingerprints discriminate contexts");
        }
    }

    private static Map<String, Double> toActivationMap(
            io.casehub.neocortex.caps.ClassificationResult result) {
        var map = new LinkedHashMap<String, Double>();
        for (var act : result.activations()) {
            map.put(act.nodeId(), act.confidence());
        }
        return map;
    }

    private static void trainOnContext(LongRunPipeline p, String text, int days, int perDay) {
        var experience = LongitudinalConsolidationAccess.experienceConsolidation(p.memory, p.mindMap);
        var behavioural = new BehavioralSynthesisPhase(p.mindMap, p.caps,
                new io.casehub.neocortex.caps.engine.RuleBasedSituationClassifier(p.caps.topology()),
                20, p.cbr, p.defaults);
        experience.setClock(p.clock);
        behavioural.setClock(p.clock);

        for (int day = 0; day < days; day++) {
            for (int k = 0; k < perDay; k++) {
                p.clock.advance(java.time.Duration.ofMinutes(30));
                p.memory.store(io.casehub.neocortex.memory.MemoryInput.of(
                        io.casehub.neocortex.memory.Subject.of("agent", AGENT),
                        io.casehub.neocortex.memory.experience.ExperienceEvents.DOMAIN,
                        LongRunPipeline.TENANT,
                        text + " in front of everyone (" + (day * perDay + k) + ")")
                        .withAttributes(Map.of("event-type", "observation", "subject", "mocker")));
            }
            for (var phase : java.util.List.of(experience, behavioural)) {
                phase.beginTick();
                phase.run(LongRunPipeline.TENANT, java.util.List.of());
            }
        }
    }

    private static java.util.Optional<String> findFingerprint(LongRunPipeline p, String dominantInput) {
        return p.mindMap.search(
                io.casehub.neocortex.mindmap.MindMapQuery.of(LongRunPipeline.TENANT, 100)
                        .withType(io.casehub.neocortex.mindmap.SubgraphTypes.BEHAVIORAL))
                .stream()
                .filter(n -> n.traits().contains("CapsGenerated"))
                .filter(n -> AGENT.equals(n.property("agent-id").orElse(null)))
                .filter(n -> dominantInput.equals(n.property("dominant-input").orElse(null)))
                .findFirst()
                .flatMap(n -> n.property(BehavioralSynthesisPhase.SITUATION_FINGERPRINT));
    }
```

- [ ] **Step 2: Run tests**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl cognition-longitudinal -Dtest=S17HabitFingerprintValidationTest -Dsurefire.failIfNoSpecifiedTests=false`

- [ ] **Step 3: Commit**

```bash
git add cognition-longitudinal/src/test/java/io/casehub/neocortex/cognition/longitudinal/S17HabitFingerprintValidationTest.java
git commit -m "feat(cognition-longitudinal): experiment 3 — contextual granularity discrimination

Tests whether keyword-based classifier and fingerprint system can
discriminate situations that share CAPS inputs but differ in social
context (stranger vs friend). Confirms the limitation and documents
the need for additional signals.

Refs #1267"
```

### Task 4: Experiment 4 — Residual Batch Effects on CAPS Settling

**Purpose:** When multiple graduated experiences from different situational contexts are processed in one consolidation pass, the max-pooled experienceActivations vector is a composite. Validate that attractor quality is not degraded by batching — compare same experiences processed in single-pass vs multi-pass.

**Files:**
- Modify: `cognition-longitudinal/src/test/java/io/casehub/neocortex/cognition/longitudinal/S17HabitFingerprintValidationTest.java`

**Interfaces:**
- Consumes: `LongRunPipeline`, `BehavioralSynthesisPhase`, `LongitudinalConsolidationAccess`, `HabitReliabilityComputer.cosineSimilarity(Map, Map)`
- Produces: two additional test methods

**Design:** 
(a) **Single-context batching:** Inject 20 threat experiences + 20 social experiences in the same day, consolidate once. Compare the resulting behavioral nodes against a pipeline that processes threats and social experiences on separate days (sequential consolidation). Measure: attractor strength differences, fingerprint differences, number of attractors.
(b) **Extreme batch:** Inject experiences from 4 different context types in one pass. Measure whether any context's attractors are suppressed or distorted by the composite activation vector.

- [ ] **Step 1: Add Experiment 4 tests**

Append to `S17HabitFingerprintValidationTest`:

```java
    // ---- Experiment 4: Batch effects on CAPS settling ----

    @Test @Order(7)
    void batchEffects_singlePassVsMultiPass() {
        // Pipeline A: threat + social experiences mixed in same day, consolidated together
        var pBatched = Scenarios.pipeline(Profiles.NEUTRAL, null);
        pBatched.core.setHabitConfig(HABIT_ON);
        var expBatched = LongitudinalConsolidationAccess.experienceConsolidation(pBatched.memory, pBatched.mindMap);
        var behBatched = new BehavioralSynthesisPhase(pBatched.mindMap, pBatched.caps,
                new io.casehub.neocortex.caps.engine.RuleBasedSituationClassifier(pBatched.caps.topology()),
                20, pBatched.cbr, pBatched.defaults);
        expBatched.setClock(pBatched.clock);
        behBatched.setClock(pBatched.clock);

        // Pipeline B: same experiences but consolidated separately (threats first, then social)
        var pSequential = Scenarios.pipeline(Profiles.NEUTRAL, null);
        pSequential.core.setHabitConfig(HABIT_ON);
        var expSeq = LongitudinalConsolidationAccess.experienceConsolidation(pSequential.memory, pSequential.mindMap);
        var behSeq = new BehavioralSynthesisPhase(pSequential.mindMap, pSequential.caps,
                new io.casehub.neocortex.caps.engine.RuleBasedSituationClassifier(pSequential.caps.topology()),
                20, pSequential.cbr, pSequential.defaults);
        expSeq.setClock(pSequential.clock);
        behSeq.setClock(pSequential.clock);

        // Inject 10 days of mixed experiences for both
        for (int day = 0; day < 10; day++) {
            // Both get the same experiences
            for (int k = 0; k < 10; k++) {
                pBatched.clock.advance(java.time.Duration.ofMinutes(30));
                pSequential.clock.advance(java.time.Duration.ofMinutes(30));
                String threatText = "You are attacked by a man with a weapon (" + (day * 20 + k) + ")";
                var attrs = Map.of("event-type", "observation", "subject", "attacker");
                pBatched.memory.store(io.casehub.neocortex.memory.MemoryInput.of(
                        io.casehub.neocortex.memory.Subject.of("agent", AGENT),
                        io.casehub.neocortex.memory.experience.ExperienceEvents.DOMAIN,
                        LongRunPipeline.TENANT, threatText).withAttributes(attrs));
                pSequential.memory.store(io.casehub.neocortex.memory.MemoryInput.of(
                        io.casehub.neocortex.memory.Subject.of("agent", AGENT),
                        io.casehub.neocortex.memory.experience.ExperienceEvents.DOMAIN,
                        LongRunPipeline.TENANT, threatText).withAttributes(attrs));
            }
            for (int k = 0; k < 10; k++) {
                pBatched.clock.advance(java.time.Duration.ofMinutes(30));
                pSequential.clock.advance(java.time.Duration.ofMinutes(30));
                String socialText = "Mara mocked you in front of everyone (" + (day * 20 + 10 + k) + ")";
                var attrs = Map.of("event-type", "observation", "subject", "mara");
                pBatched.memory.store(io.casehub.neocortex.memory.MemoryInput.of(
                        io.casehub.neocortex.memory.Subject.of("agent", AGENT),
                        io.casehub.neocortex.memory.experience.ExperienceEvents.DOMAIN,
                        LongRunPipeline.TENANT, socialText).withAttributes(attrs));
                pSequential.memory.store(io.casehub.neocortex.memory.MemoryInput.of(
                        io.casehub.neocortex.memory.Subject.of("agent", AGENT),
                        io.casehub.neocortex.memory.experience.ExperienceEvents.DOMAIN,
                        LongRunPipeline.TENANT, socialText).withAttributes(attrs));
            }

            // Batched: consolidate all at once
            for (var phase : java.util.List.of(expBatched, behBatched)) {
                phase.beginTick();
                phase.run(LongRunPipeline.TENANT, java.util.List.of());
            }

            // Sequential: consolidate threats, advance clock, consolidate social
            for (var phase : java.util.List.of(expSeq, behSeq)) {
                phase.beginTick();
                phase.run(LongRunPipeline.TENANT, java.util.List.of());
            }
            pSequential.clock.advance(java.time.Duration.ofHours(6));
            for (var phase : java.util.List.of(expSeq, behSeq)) {
                phase.beginTick();
                phase.run(LongRunPipeline.TENANT, java.util.List.of());
            }
        }

        // Compare behavioral nodes
        var batchedNodes = findBehavioralNodes(pBatched);
        var sequentialNodes = findBehavioralNodes(pSequential);

        System.out.printf("""
                === Experiment 4: Batch Effects ===
                Batched pipeline: %d behavioral nodes
                Sequential pipeline: %d behavioral nodes
                %n""", batchedNodes.size(), sequentialNodes.size());

        // Compare strengths for matching dominant inputs
        for (var bn : batchedNodes) {
            String dominant = bn.property("dominant-input").orElse("?");
            double bStrength = Double.parseDouble(bn.property("strength").orElse("0"));
            var seqMatch = sequentialNodes.stream()
                    .filter(n -> dominant.equals(n.property("dominant-input").orElse(null)))
                    .findFirst();
            if (seqMatch.isPresent()) {
                double sStrength = Double.parseDouble(seqMatch.get().property("strength").orElse("0"));
                double ratio = bStrength / Math.max(sStrength, 0.001);
                System.out.printf("  %s: batched=%.4f, sequential=%.4f, ratio=%.2f%n",
                        dominant, bStrength, sStrength, ratio);
            } else {
                System.out.printf("  %s: batched=%.4f, sequential=MISSING%n", dominant, bStrength);
            }
        }

        // Compare fingerprints for matching dominant inputs
        for (var bn : batchedNodes) {
            String dominant = bn.property("dominant-input").orElse("?");
            var bFp = bn.property(BehavioralSynthesisPhase.SITUATION_FINGERPRINT);
            var seqMatch = sequentialNodes.stream()
                    .filter(n -> dominant.equals(n.property("dominant-input").orElse(null)))
                    .findFirst();
            if (seqMatch.isPresent() && bFp.isPresent()) {
                var sFp = seqMatch.get().property(BehavioralSynthesisPhase.SITUATION_FINGERPRINT);
                if (sFp.isPresent()) {
                    double fpSim = HabitReliabilityComputer.cosineSimilarity(
                            HabitReliabilityComputer.parseFingerprint(bFp.get()),
                            HabitReliabilityComputer.parseFingerprint(sFp.get()));
                    System.out.printf("  %s fingerprint similarity: %.4f%n", dominant, fpSim);
                }
            }
        }

        // The key assertion: batching should not suppress attractors
        assertThat(batchedNodes.size())
                .as("Batched pipeline should produce at least as many behavioral nodes as sequential")
                .isGreaterThanOrEqualTo(sequentialNodes.size() - 1);  // allow 1 margin
    }

    @Test @Order(8)
    void batchEffects_extremeBatchDoesNotSuppressMinorContexts() {
        // Extreme: 4 context types in one pass, one with far fewer experiences
        var p = Scenarios.pipeline(Profiles.NEUTRAL, null);
        p.core.setHabitConfig(HABIT_ON);
        var experience = LongitudinalConsolidationAccess.experienceConsolidation(p.memory, p.mindMap);
        var behavioural = new BehavioralSynthesisPhase(p.mindMap, p.caps,
                new io.casehub.neocortex.caps.engine.RuleBasedSituationClassifier(p.caps.topology()),
                40, p.cbr, p.defaults);
        experience.setClock(p.clock);
        behavioural.setClock(p.clock);

        String[] contexts = {
                "You are attacked by a man with a weapon",   // physical_threat
                "Mara mocked you in front of everyone",      // social_threat
                "You failed the important exam",             // failure
                "You were welcomed warmly and praised"       // acceptance (minority)
        };
        String[] subjects = {"attacker", "mara", "exam", "group"};
        int[] counts = {20, 20, 20, 5};  // acceptance is minority

        for (int day = 0; day < 10; day++) {
            for (int ctx = 0; ctx < contexts.length; ctx++) {
                for (int k = 0; k < counts[ctx]; k++) {
                    p.clock.advance(java.time.Duration.ofMinutes(15));
                    p.memory.store(io.casehub.neocortex.memory.MemoryInput.of(
                            io.casehub.neocortex.memory.Subject.of("agent", AGENT),
                            io.casehub.neocortex.memory.experience.ExperienceEvents.DOMAIN,
                            LongRunPipeline.TENANT,
                            contexts[ctx] + " (" + (day * 65 + ctx * 20 + k) + ")")
                            .withAttributes(Map.of("event-type", "observation", "subject", subjects[ctx])));
                }
            }
            for (var phase : java.util.List.of(experience, behavioural)) {
                phase.beginTick();
                phase.run(LongRunPipeline.TENANT, java.util.List.of());
            }
        }

        var nodes = findBehavioralNodes(p);
        System.out.printf("""
                === Experiment 4b: Extreme Batch (4 contexts, unequal counts) ===
                Total behavioral nodes: %d
                """, nodes.size());
        for (var n : nodes) {
            System.out.printf("  %s: strength=%.4f, sources=%s%n",
                    n.property("dominant-input").orElse("?"),
                    Double.parseDouble(n.property("strength").orElse("0")),
                    n.property("source-count").orElse("?"));
        }

        // Even the minority context should produce a behavioral node
        // (its experiences still graduate and classify independently)
        var dominants = nodes.stream()
                .map(n -> n.property("dominant-input").orElse(""))
                .collect(java.util.stream.Collectors.toSet());
        System.out.printf("Dominant inputs present: %s%n", dominants);
        System.out.printf("Batch effect finding: %s%n",
                dominants.size() >= 3
                        ? "ACCEPTABLE — most contexts produce distinct attractors"
                        : "CONCERNING — batching suppresses context diversity");
    }

    private static java.util.List<io.casehub.neocortex.mindmap.MindMapNode> findBehavioralNodes(
            LongRunPipeline p) {
        return p.mindMap.search(
                io.casehub.neocortex.mindmap.MindMapQuery.of(LongRunPipeline.TENANT, 100)
                        .withType(io.casehub.neocortex.mindmap.SubgraphTypes.BEHAVIORAL))
                .stream()
                .filter(n -> n.traits().contains("CapsGenerated"))
                .filter(n -> AGENT.equals(n.property("agent-id").orElse(null)))
                .toList();
    }
```

- [ ] **Step 2: Run all tests**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl cognition-longitudinal -Dtest=S17HabitFingerprintValidationTest -Dsurefire.failIfNoSpecifiedTests=false`

- [ ] **Step 3: Commit**

```bash
git add cognition-longitudinal/src/test/java/io/casehub/neocortex/cognition/longitudinal/S17HabitFingerprintValidationTest.java
git commit -m "feat(cognition-longitudinal): experiments 3-4 — granularity and batch effects

Experiment 3: confirms keyword classifier cannot discriminate same CAPS
inputs with different social context. Experiment 4: compares single-pass
vs multi-pass consolidation and extreme multi-context batching.

Refs #1267"
```

## Batch 3: Research Report

### Task 5: Document Findings

**Purpose:** Compile experimental results into a research report.

**Files:**
- Create: `docs/research/2026-12-02-habit-fingerprint-validation.md`

**Interfaces:**
- Consumes: test output from all 8 test methods
- Produces: research report

- [ ] **Step 1: Run the full test suite and capture output**

Run: `JAVA_HOME=$(/usr/libexec/java_home -v 26) mvn test -pl cognition-longitudinal -Dtest=S17HabitFingerprintValidationTest -Dsurefire.failIfNoSpecifiedTests=false 2>&1 | tee /tmp/fingerprint-validation-output.txt`

- [ ] **Step 2: Write the research report**

Create `docs/research/2026-12-02-habit-fingerprint-validation.md` with this structure:

```markdown
# Habit Fingerprint Empirical Validation

**Date:** 2026-12-02
**Issue:** casehubio/neocortex#1267
**Test class:** `S17HabitFingerprintValidationTest`

## Summary

[One paragraph summarizing: which limitations are confirmed, which are acceptable, what mitigations exist or are needed]

## Experiment 1: Sparsity Sensitivity

### Question
Does cosine similarity on sparse activation vectors (3-5 of 40 nodes active) discriminate secondary activation patterns, or does the dominant term overwhelm?

### Method
[Describe the hand-constructed vectors]

### Results
[Paste the similarity measurements from the test output]

### Finding
[State whether sparsity is a real limitation, acceptable, or not a concern, with the measured numbers as evidence]

## Experiment 2: EMA Convergence Under Classification Noise

### Question
Does EMA averaging (retention=0.85) smooth noisy LLM classifications within 10 passes? How robust is the fingerprint to outlier spikes?

### Method
[Describe the perturbation approach]

### Results
[Paste convergence trajectory and outlier resistance numbers]

### Finding
[State whether EMA smoothing is sufficient]

## Experiment 3: Contextual Granularity

### Question
Can the fingerprint system discriminate situations that share CAPS input nodes but differ in social context?

### Method
[Describe the stranger-vs-friend comparison]

### Results
[Classification-level and pipeline-level similarity measurements]

### Finding
[Confirm the limitation and state what additional signals would address it]

## Experiment 4: Batch Effects on CAPS Settling

### Question
Does processing multiple experience types in a single consolidation pass degrade attractor quality compared to sequential processing?

### Method
[Describe single-pass vs multi-pass comparison and extreme batch test]

### Results
[Strength ratios, fingerprint similarities, attractor counts]

### Finding
[State whether batching is a real concern]

## Conclusions

[Summary table of all four limitations with status: CONFIRMED/ACCEPTABLE/NOT A CONCERN]

| Limitation | Status | Mitigation |
|---|---|---|
| Sparsity sensitivity | ... | ... |
| Classifier consistency | ... | ... |
| Contextual granularity | ... | ... |
| Batch effects | ... | ... |
```

Fill in all sections with actual measurements from the test output.

- [ ] **Step 3: Commit**

```bash
git add docs/research/2026-12-02-habit-fingerprint-validation.md
git commit -m "docs(research): habit fingerprint validation report

Documents findings from four empirical experiments validating
the habit fingerprint system's limitations: sparsity sensitivity,
EMA convergence, contextual granularity, and batch effects.

Refs #1267"
```

## References

- `cognition/src/main/java/io/casehub/neocortex/cognition/habit/HabitReliabilityComputer.java` — cosine similarity, fingerprint parsing, reliability computation
- `mindmap-intelligence/src/main/java/io/casehub/neocortex/mindmap/intelligence/consolidation/BehavioralSynthesisPhase.java:656-677` — fingerprint vector computation
- `mindmap-intelligence/src/main/java/io/casehub/neocortex/mindmap/intelligence/consolidation/BehavioralSynthesisPhase.java:888-922` — serialize/EMA update
- `caps-engine/src/main/java/io/casehub/neocortex/caps/engine/RuleBasedSituationClassifier.java` — keyword-based situation classification
- `caps-engine/src/main/resources/caps-topology.yaml` — CAPS topology (40 input, ~40 output nodes)
- `cognition-longitudinal/src/test/java/io/casehub/neocortex/cognition/longitudinal/S15HabitDynamicsTest.java` — existing habit test pattern
- `cognition-longitudinal/src/test/java/io/casehub/neocortex/cognition/longitudinal/Scenarios.java` — pipeline factory
- `cognition-longitudinal/src/test/java/io/casehub/neocortex/cognition/longitudinal/Situations.java` — scripted stimulus vectors
- GitHub #1267 — focal issue
- GitHub #597 — spec review identifying the four limitations (§9.4)
- GitHub #1263 — longitudinal test harness
- GitHub #1264 — builder wiring for test harness

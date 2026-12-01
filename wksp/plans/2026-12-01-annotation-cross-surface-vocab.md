# Annotation Cross-Surface Vocabulary Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use
> subagent-driven-development (recommended) or executing-plans to
> implement this plan task-by-task. Each task follows TDD
> (test-driven-development) and uses ide-tooling for structural
> editing. Steps use checkbox (`- [ ]`) syntax for tracking.

**Focal issue:** #263 — Explore #@ YAML annotations: cross-surface vocabulary with classpath-activated engine planning
**Issue group:** #263

**Goal:** Wire platform's `#@` annotation system into every desiredstate YAML surface, add GOAP planning metadata annotations, five extension annotations, and a DomainAnnotationHandler SPI.

**Architecture:** Two platform additions (`extractSection()`, `DomainAnnotationHandler` SPI) enable desiredstate's `GoalYamlParser` and `PluginParser` to extract and pass annotations to Walker. GOAP annotations flow through `GoalDefinition.metadata()` to `EngineGoalPlanner` via classpath activation. Extension annotations map to existing infrastructure (fault policy, human gating, variable resolver, step pipeline).

**Tech Stack:** Java 21, Quarkus (CDI), platform yaml-core, platform yaml-step-runtime, desiredstate goal/*, desiredstate plugin/*, engine goal-adapter

## Global Constraints

- **Build order:** platform → `mvn install` → desiredstate → `mvn install` → engine
- **Build command:** `./mvn clean install` from each repo dir (uses slot-local `.m2`)
- **Pre-release:** no backward compatibility needed. Breaking changes to records/constructors are acceptable.
- **AnnotationMap.forDocument()** returns `Optional<Annotation>`, not nullable
- **Walker** is a final class with static methods — no instance state, no CDI injection
- **AnnotationExtractor.extract()** enters step mode only on `steps:` or `---` — does NOT work for `achieve:` or multi-section documents
- All new code uses ide-tooling for structural editing (ide_insert_member, ide_replace_member, ide_edit_member)

---

## Batch 1: Platform Foundation

Platform changes must land and be `mvn install`ed before desiredstate can use them. Two independent tasks.

### Task 1: AnnotationExtractor.extractSection()

**Files:**
- Modify: `platform/yaml-core/src/main/java/io/casehub/yaml/core/annotation/AnnotationExtractor.java`
- Test: `platform/yaml-core/src/test/java/io/casehub/yaml/core/annotation/AnnotationExtractorTest.java`

**Interfaces:**
- Produces: `AnnotationExtractor.extractSection(String sectionText) → AnnotationMap` — enters step mode immediately, all `- ` items are steps, `#@` before first `- ` are document-level

- [ ] **Step 1: Write failing test — extractSection enters step mode immediately**

```java
@Test
void extractSectionEntersStepModeImmediately() {
    String section = """
            #@timeout(30s)
            - rest-request:
                url: http://example.com
            """;
    AnnotationMap map = AnnotationExtractor.extractSection(section);
    assertThat(map.forStep(0)).hasSize(1);
    assertThat(map.forStep(0).getFirst().name()).isEqualTo("timeout");
    assertThat(map.forStep(0).getFirst().stringArg(0)).isEqualTo("30s");
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./mvn test -pl yaml-core -Dtest=AnnotationExtractorTest#extractSectionEntersStepModeImmediately -f platform/pom.xml`
Expected: FAIL — `extractSection` does not exist

- [ ] **Step 3: Implement extractSection()**

Add to `AnnotationExtractor.java`:

```java
public static AnnotationMap extractSection(String sectionText) {
    // Same logic as extract() but inSteps = true from the start
    // Document-level annotations: #@ lines before the first "- " item
    // Step-level annotations: #@ lines before each "- " item
}
```

The implementation mirrors `extract()` but initializes `inSteps = true` instead of waiting for a `steps:` or `---` trigger.

- [ ] **Step 4: Run test to verify it passes**

Run: `./mvn test -pl yaml-core -Dtest=AnnotationExtractorTest#extractSectionEntersStepModeImmediately -f platform/pom.xml`
Expected: PASS

- [ ] **Step 5: Write test — document-level annotations before first step**

```java
@Test
void extractSectionDocumentLevelBeforeFirstStep() {
    String section = """
            #@description(provision steps)
            #@timeout(30s)
            - rest-request:
                url: http://example.com
            """;
    AnnotationMap map = AnnotationExtractor.extractSection(section);
    assertThat(map.forDocument("description")).isPresent();
    assertThat(map.forStep(0)).hasSize(1);
    assertThat(map.forStep(0).getFirst().name()).isEqualTo("timeout");
}
```

- [ ] **Step 6: Run test — should pass with existing implementation**

Run: `./mvn test -pl yaml-core -Dtest=AnnotationExtractorTest#extractSectionDocumentLevelBeforeFirstStep -f platform/pom.xml`
Expected: PASS (document-level annotations are `#@` lines not followed by `- `)

- [ ] **Step 7: Write test — multiple steps with independent indices**

```java
@Test
void extractSectionMultipleStepsIndexedFromZero() {
    String section = """
            #@timeout(10s)
            - step-one:
                url: http://one.com
            #@retry(3)
            - step-two:
                url: http://two.com
            """;
    AnnotationMap map = AnnotationExtractor.extractSection(section);
    assertThat(map.forStep(0)).hasSize(1);
    assertThat(map.forStep(0).getFirst().name()).isEqualTo("timeout");
    assertThat(map.forStep(1)).hasSize(1);
    assertThat(map.forStep(1).getFirst().name()).isEqualTo("retry");
}
```

- [ ] **Step 8: Run test — should pass**

Run: `./mvn test -pl yaml-core -Dtest=AnnotationExtractorTest#extractSectionMultipleStepsIndexedFromZero -f platform/pom.xml`
Expected: PASS

- [ ] **Step 9: Write test — hierarchical keys for nested blocks**

```java
@Test
void extractSectionNestedBlocksProduceHierarchicalKeys() {
    String section = """
            - block:
                #@timeout(5s)
                - inner-step:
                    value: test
            """;
    AnnotationMap map = AnnotationExtractor.extractSection(section);
    assertThat(map.forStep("0.0")).hasSize(1);
    assertThat(map.forStep("0.0").getFirst().name()).isEqualTo("timeout");
}
```

- [ ] **Step 10: Run test — should pass**

Run: `./mvn test -pl yaml-core -Dtest=AnnotationExtractorTest#extractSectionNestedBlocksProduceHierarchicalKeys -f platform/pom.xml`
Expected: PASS

- [ ] **Step 11: Run all AnnotationExtractor tests**

Run: `./mvn test -pl yaml-core -Dtest=AnnotationExtractorTest -f platform/pom.xml`
Expected: ALL PASS (existing tests unchanged, new tests pass)

- [ ] **Step 12: Commit**

```bash
git -C platform add yaml-core/src/main/java/io/casehub/yaml/core/annotation/AnnotationExtractor.java yaml-core/src/test/java/io/casehub/yaml/core/annotation/AnnotationExtractorTest.java
git -C platform commit -m "feat: add AnnotationExtractor.extractSection() for non-playbook YAML surfaces

extractSection() enters step mode immediately — designed for callers
that know their text fragment contains a step list (goal achieve blocks,
plugin provision/deprovision sections). Existing extract() is unchanged.

Refs casehubio/casehub-desiredstate#263"
```

### Task 2: DomainAnnotationHandler SPI + Walker 4-arg resolve

**Files:**
- Create: `platform/yaml-step-runtime/src/main/java/io/casehub/yaml/step/catalog/DomainAnnotationHandler.java`
- Create: `platform/yaml-step-runtime/src/main/java/io/casehub/yaml/step/catalog/AnnotationContext.java`
- Modify: `platform/yaml-step-runtime/src/main/java/io/casehub/yaml/step/catalog/Walker.java`
- Test: `platform/yaml-step-runtime/src/test/java/io/casehub/yaml/step/DomainAnnotationHandlerTest.java`

**Interfaces:**
- Produces: `DomainAnnotationHandler` interface (`handledAnnotations()`, `process(step, annotations, ctx)`)
- Produces: `AnnotationContext` record (`documentType`, `documentMetadata`)
- Produces: `Walker.resolve(steps, registry, annotations, handlers)` — 4-arg overload

- [ ] **Step 1: Create DomainAnnotationHandler interface**

```java
package io.casehub.yaml.step.catalog;

import io.casehub.yaml.core.annotation.Annotation;
import java.util.List;
import java.util.Set;

public interface DomainAnnotationHandler {
    Set<String> handledAnnotations();
    void process(ResolvedStep step, List<Annotation> annotations, AnnotationContext ctx);
}
```

- [ ] **Step 2: Create AnnotationContext record**

```java
package io.casehub.yaml.step.catalog;

import java.util.Map;

public record AnnotationContext(
    String documentType,
    Map<String, Object> documentMetadata
) {}
```

- [ ] **Step 3: Write failing test — Walker 4-arg resolve calls handler**

```java
@Test
void walkerCallsDomainAnnotationHandler() {
    var handler = new TestAnnotationHandler("audit");
    String yaml = """
            #@audit(step-1)
            - echo:
                message: hello
            """;
    AnnotationMap annotations = AnnotationExtractor.extractSection(yaml);
    List<Map<String, Object>> steps = List.of(Map.of("echo", Map.of("message", "hello")));
    var registry = new MapServiceRegistry();
    // register echo plugin...
    Walker.resolve(steps, registry, annotations, List.of(handler));
    assertThat(handler.receivedAnnotations).hasSize(1);
    assertThat(handler.receivedAnnotations.getFirst().name()).isEqualTo("audit");
}
```

- [ ] **Step 4: Run test to verify it fails**

Run: `./mvn test -pl yaml-step-runtime -Dtest=DomainAnnotationHandlerTest#walkerCallsDomainAnnotationHandler -f platform/pom.xml`
Expected: FAIL — 4-arg `resolve()` does not exist

- [ ] **Step 5: Implement Walker 4-arg resolve**

Add a new overload to `Walker.java` that accepts `List<DomainAnnotationHandler>`. After merging migrated decorators and attaching annotations to each step, iterate handlers and call `process()` for matching annotations. Existing 2-arg and 3-arg overloads delegate to 4-arg with `List.of()`.

Add deduplicated unknown annotation warning: track seen unknown names in a `Set<String>`, log warning once per name.

- [ ] **Step 6: Run test to verify it passes**

Run: `./mvn test -pl yaml-step-runtime -Dtest=DomainAnnotationHandlerTest#walkerCallsDomainAnnotationHandler -f platform/pom.xml`
Expected: PASS

- [ ] **Step 7: Write test — unknown annotation produces deduplicated warning**

```java
@Test
void unknownAnnotationProducesWarningOncePerName() {
    // Set up steps with #@unknownThing on two different steps
    // Verify only one warning logged (not per-step)
}
```

- [ ] **Step 8: Run all Walker tests + annotation integration tests**

Run: `./mvn test -pl yaml-step-runtime -f platform/pom.xml`
Expected: ALL PASS

- [ ] **Step 9: Commit**

```bash
git -C platform add yaml-step-runtime/src/
git -C platform commit -m "feat: add DomainAnnotationHandler SPI and Walker 4-arg resolve

Walker.resolve(steps, registry, annotations, handlers) calls domain
annotation handlers after merging migrated decorators. Existing overloads
delegate with empty handler list. Unknown annotation warnings are
deduplicated per annotation name.

Refs casehubio/casehub-desiredstate#263"
```

- [ ] **Step 10: Install platform to slot .m2**

Run: `./mvn clean install -f platform/pom.xml`
Expected: BUILD SUCCESS

---

## Batch 2: Goal YAML Annotation Wiring + GOAP Metadata

Core desiredstate changes — GoalDefinition record, GoalYamlParser overhaul, GoalParseResult.

### Task 3: GoalDefinition + GoalYamlParser annotation wiring

**Files:**
- Modify: `desiredstate/goal/core/src/main/java/io/casehub/desiredstate/goal/GoalDefinition.java`
- Modify: `desiredstate/goal/yaml/src/main/java/io/casehub/desiredstate/goal/yaml/GoalYamlParser.java`
- Create: `desiredstate/goal/yaml/src/main/java/io/casehub/desiredstate/goal/yaml/GoalParseResult.java`
- Modify: `desiredstate/goal/yaml/src/test/java/io/casehub/desiredstate/goal/yaml/GoalYamlParserTest.java`
- Modify: all tests/callers that construct `GoalDefinition` (update to 10-arg constructor)

**Interfaces:**
- Consumes: `AnnotationExtractor.extractSection()` (Task 1), `Walker.resolve(4-arg)` (Task 2)
- Produces: `GoalParseResult(GoalDefinition goal, AnnotationMap annotations)`
- Produces: `GoalDefinition` with `humanGating` field (10th component)
- Produces: `GoalYamlParser.parse(String rawYaml)` returns `GoalParseResult`

- [ ] **Step 1: Add humanGating field to GoalDefinition**

Add `HumanGating humanGating` as 10th component (after `forEach`). Add secondary constructor that defaults `humanGating` to `HumanGating.NONE` for existing callers. Import `io.casehub.desiredstate.api.HumanGating`.

- [ ] **Step 2: Fix all compilation errors from GoalDefinition change**

Update every test and caller that constructs GoalDefinition directly — add `HumanGating.NONE` argument. Search with `ide_find_references` on `GoalDefinition` constructor.

- [ ] **Step 3: Run goal/core tests**

Run: `./mvn test -pl goal/core -f desiredstate/pom.xml`
Expected: ALL PASS

- [ ] **Step 4: Create GoalParseResult record**

```java
package io.casehub.desiredstate.goal.yaml;

import io.casehub.desiredstate.goal.GoalDefinition;
import io.casehub.yaml.core.annotation.AnnotationMap;

public record GoalParseResult(GoalDefinition goal, AnnotationMap annotations) {}
```

- [ ] **Step 5: Write failing test — GoalYamlParser extracts GOAP annotations**

```java
@Test
void parseCostAnnotation() {
    String yaml = """
            #@goal(test-goal)
            #@cost(5)
            achieve:
              - echo:
                  message: hello
            """;
    GoalParseResult result = parser.parse(yaml);
    assertThat(result.goal().metadata().get("cost")).isEqualTo(5.0);
}
```

- [ ] **Step 6: Run test to verify it fails**

Expected: FAIL — `parse()` doesn't return `GoalParseResult`, metadata not populated from annotations

- [ ] **Step 7: Implement GoalYamlParser overhaul**

Major changes:
1. `parse(String rawYaml)` returns `GoalParseResult` instead of `GoalDefinition`
2. Two-pass extraction: `AnnotationExtractor.extract(rawYaml)` for document-level, `AnnotationExtractor.extractSection(achieveRawText)` for step-level
3. New `parseMetadata(AnnotationMap)` replaces `parseMetadata(JsonNode)` — reads `#@cost`, `#@benefit`, `#@effect`, `#@precondition` from document annotations via `Optional<Annotation>`
4. Add `annotationArgsToMap(Annotation)` and `parseBooleanValue(String)` utilities
5. Read `#@on-failure` → fault-policy metadata, `#@approval-required` → humanGating
6. Pass step `AnnotationMap` to `Walker.resolve(steps, registry, stepAnnotations)`
7. Add `PluginRegistry` constructor parameter
8. Add `extractAchieveSection(String rawYaml)` helper — line scanning for `achieve:` section text
9. Remove `parseMetadata(JsonNode)` — delete `effect:`, `cost:`, `benefit:`, `fault-policy:` YAML key reading

- [ ] **Step 8: Run test to verify it passes**

Run: `./mvn test -pl goal/yaml -Dtest=GoalYamlParserTest#parseCostAnnotation -f desiredstate/pom.xml`
Expected: PASS

- [ ] **Step 9: Write tests for all GOAP annotations**

```java
@Test
void parseEffectAnnotation() {
    String yaml = """
            #@goal(test-goal)
            #@effect(database=present)
            achieve:
              - echo:
                  message: hello
            """;
    GoalParseResult result = parser.parse(yaml);
    @SuppressWarnings("unchecked")
    Map<String, Boolean> effect = (Map<String, Boolean>) result.goal().metadata().get("effect");
    assertThat(effect).containsEntry("database", true);
}

@Test
void parseBenefitAnnotation() { /* #@benefit(3) → metadata.benefit = 3.0 */ }

@Test
void parsePreconditionAnnotation() { /* #@precondition(database=absent) → metadata.precondition = {database: false} */ }

@Test
void parseOnFailureAnnotation() { /* #@on-failure(retry) → metadata.fault-policy */ }

@Test
void parseApprovalRequired() { /* #@approval-required → goal.humanGating() == PROVISION_ONLY */ }

@Test
void achieveStepAnnotationsPassedToWalker() {
    // #@timeout(30s) on an achieve step → ResolvedStep.decorators().get("timeout") == "30s"
}
```

- [ ] **Step 10: Run all GoalYamlParser tests**

Run: `./mvn test -pl goal/yaml -f desiredstate/pom.xml`
Expected: ALL PASS (fix any broken existing tests — they may reference old parseMetadata)

- [ ] **Step 11: Update existing goal YAML files**

Migrate all goal YAML files in `META-INF/desiredstate/goals/` from YAML keys (`cost:`, `effect:`, `benefit:`) to `#@` annotations (`#@cost`, `#@effect`, `#@benefit`). Files in connectors and ops repos.

- [ ] **Step 12: Commit**

```bash
git -C desiredstate add goal/
git -C desiredstate commit -m "feat: wire #@ annotations into GoalYamlParser with GOAP metadata

Two-pass extraction: document-level for goal metadata (#@cost, #@effect,
#@benefit, #@precondition, #@on-failure, #@approval-required), section-level
via extractSection() for achieve step decorators (#@timeout, #@retry).
GoalDefinition gains humanGating field. GoalParseResult exposes AnnotationMap
for downstream condition evaluation.

Refs casehubio/casehub-desiredstate#263"
```

---

## Batch 3: Plugin YAML + GoalDiscovery + Engine

PluginParser wiring, GoalDiscovery infrastructure, and engine GOAP integration.

### Task 4: PluginParser per-section annotation extraction

**Files:**
- Modify: `desiredstate/plugin/runtime/src/main/java/io/casehub/desiredstate/plugin/model/PluginParser.java`
- Modify: `desiredstate/plugin/runtime/src/test/java/io/casehub/desiredstate/plugin/model/PluginParserWalkerTest.java` (or new test class)

**Interfaces:**
- Consumes: `AnnotationExtractor.extractSection()` (Task 1), `Walker.resolve(4-arg)` (Task 2)

- [ ] **Step 1: Write failing test — plugin provision step annotation**

```java
@Test
void provisionStepAnnotationExtracted() {
    String yaml = """
            plugin: test-plugin
            spec:
              url:
                type: string
            provisioner:
              provision:
                #@timeout(30s)
                - rest-request:
                    url: ${spec.url}/register
            """;
    PluginModel model = PluginParser.parse(yaml, registry);
    var provisionSteps = model.provisioner().provisionSteps();
    assertThat(provisionSteps.getFirst().decorators()).containsEntry("timeout", "30s");
}
```

- [ ] **Step 2: Run test to verify it fails**

Expected: FAIL — PluginParser doesn't extract annotations

- [ ] **Step 3: Implement PluginParser per-section extraction**

Add `extractSectionText(String rawYaml, String sectionPath)` helper — line scanning for each section's raw text. For each step-containing section (actual-state, provision, deprovision, suspend, resume):
1. Extract section raw text
2. `AnnotationExtractor.extractSection(sectionText)` for step annotations
3. Pass to `Walker.resolve(steps, registry, sectionAnnotations)` (or 4-arg with handler list)

PluginParser needs access to the raw YAML text. If `parse()` currently takes a `JsonNode`, add a `parse(String rawYaml, PluginRegistry registry)` overload.

- [ ] **Step 4: Run test to verify it passes**

- [ ] **Step 5: Write tests for each section independently**

```java
@Test
void deprovisionStepAnnotationExtracted() { /* #@timeout on deprovision → decorators */ }

@Test
void actualStateStepAnnotationExtracted() { /* #@timeout on actual-state → decorators */ }

@Test
void multiSectionAnnotationsIndependent() {
    // #@timeout(10s) on actual-state step and #@timeout(30s) on provision step
    // Each section gets correct annotation, no cross-contamination
}
```

- [ ] **Step 6: Run all PluginParser tests**

Run: `./mvn test -pl plugin/runtime -f desiredstate/pom.xml`
Expected: ALL PASS

- [ ] **Step 7: Commit**

```bash
git -C desiredstate add plugin/
git -C desiredstate commit -m "feat: wire #@ annotations into PluginParser via per-section extraction

Each step-containing section (actual-state, provision, deprovision, suspend,
resume) gets independent extractSection() call with indices starting from 0.
No cross-section annotation contamination.

Refs casehubio/casehub-desiredstate#263"
```

### Task 5: GoalDiscovery #@condition infrastructure

**Files:**
- Modify: `desiredstate/goal/yaml/src/main/java/io/casehub/desiredstate/goal/yaml/GoalDiscovery.java`
- Modify: `desiredstate/goal/yaml/src/test/java/io/casehub/desiredstate/goal/yaml/GoalDiscoveryTest.java`

**Interfaces:**
- Consumes: `GoalParseResult` (Task 3), `VariableResolver` (platform), `Truthiness` (platform)
- Produces: `GoalDiscovery(PluginRegistry, VariableResolver)` constructor

- [ ] **Step 1: Write failing test — condition true registers goal**

```java
@Test
void conditionTrueRegistersGoal() {
    String yaml = """
            #@goal(optional-feature)
            #@condition(${config.enabled})
            achieve:
              - echo:
                  message: enabled
            """;
    VariableResolver resolver = new VariableResolver(
        Map.of("config", (VariableSource) name -> "enabled".equals(name) ? "true" : null),
        Set.of());
    GoalDiscovery discovery = new GoalDiscovery(registry, resolver);
    List<GoalDefinition> goals = discovery.discover(List.of(yaml));
    assertThat(goals).hasSize(1);
}
```

- [ ] **Step 2: Write test — condition false skips goal**

```java
@Test
void conditionFalseSkipsGoal() {
    String yaml = /* same but config.enabled = "false" */;
    // ...
    assertThat(goals).isEmpty();
}
```

- [ ] **Step 3: Run tests to verify they fail**

- [ ] **Step 4: Implement GoalDiscovery changes**

1. Add `PluginRegistry` and `VariableResolver` constructor parameters
2. Use `GoalYamlParser(pluginRegistry)` instead of no-arg constructor
3. Call `parser.parse(yamlText)` → `GoalParseResult`
4. Check `result.annotations().forDocument("condition")` — if present, evaluate with `variableResolver.resolve()` + `Truthiness.isTrue()`
5. If condition is false, skip the goal

- [ ] **Step 5: Run tests to verify they pass**

- [ ] **Step 6: Run all goal/yaml tests**

Run: `./mvn test -pl goal/yaml -f desiredstate/pom.xml`
Expected: ALL PASS

- [ ] **Step 7: Commit**

```bash
git -C desiredstate add goal/yaml/
git -C desiredstate commit -m "feat: GoalDiscovery evaluates #@condition for conditional goal inclusion

GoalDiscovery gains PluginRegistry + VariableResolver constructor params.
Goals with #@condition(${expr}) are filtered at discovery time — false
conditions exclude the goal from registration.

Refs casehubio/casehub-desiredstate#263"
```

### Task 6: EngineGoalPlanner precondition + classpath-activated test

**Files:**
- Modify: `engine/goal-adapter/src/main/java/io/casehub/engine/goal/EngineGoalPlanner.java`
- Modify: `engine/goal-adapter/src/test/java/io/casehub/engine/goal/EngineGoalPlannerTest.java`

**Interfaces:**
- Consumes: `GoalDefinition.metadata()` with `precondition` key (Task 3)

- [ ] **Step 1: Install desiredstate to slot .m2**

Run: `./mvn clean install -f desiredstate/pom.xml`
Expected: BUILD SUCCESS

- [ ] **Step 2: Write failing test — precondition from metadata**

```java
@Test
void preconditionFromMetadataFeedsGoapAction() {
    GoalDefinition goal = new GoalDefinition("install-db", "", Set.of(),
        List.of(), List.of(), List.of(),
        Map.of("precondition", Map.of("database", false), "cost", 5.0),
        0, null, HumanGating.NONE);
    // ... verify toGoapAction produces preconditions including database=false
}
```

- [ ] **Step 3: Run test to verify it fails**

- [ ] **Step 4: Implement hasGoapMetadata() and toGoapAction() changes**

1. `hasGoapMetadata()` — add `|| metadata.containsKey("precondition")`
2. `toGoapAction()` — read `metadata.get("precondition")` as `Map<String, Boolean>`, merge into preconditions map

- [ ] **Step 5: Run test to verify it passes**

- [ ] **Step 6: Write classpath-activated semantics test**

```java
@Test
void sameGoalDifferentPlannersDifferentPlans() {
    // Goal with #@cost(5), #@effect(database=present)
    // Under BackwardChainingGoalPlanner: plans by dependency order, ignores cost
    // Under EngineGoalPlanner: plans by A* cost optimization
}
```

- [ ] **Step 7: Run all engine goal-adapter tests**

Run: `./mvn test -pl goal-adapter -f engine/pom.xml`
Expected: ALL PASS

- [ ] **Step 8: Commit**

```bash
git -C engine add goal-adapter/
git -C engine commit -m "feat: EngineGoalPlanner reads #@precondition from metadata

hasGoapMetadata() now includes precondition check. toGoapAction()
merges annotation-based preconditions with requirement-based ones.

Refs casehubio/casehub-desiredstate#263"
```

---

## Batch 4: Adapter Wiring + Audit + Documentation

GoalGraphCompiler reads fault-policy/humanGating, audit CloudEvent enrichment, documentation and blog.

### Task 7: GoalGraphCompiler fault-policy + humanGating propagation

**Files:**
- Modify: `desiredstate/goal/adapter-ds/src/main/java/.../GoalGraphCompiler.java`
- Modify: `desiredstate/goal/adapter-ds/src/test/java/.../GoalGraphCompilerTest.java`

**Interfaces:**
- Consumes: `GoalDefinition.humanGating()`, `GoalDefinition.metadata().get("fault-policy")`

- [ ] **Step 1: Write failing test — humanGating propagated to DesiredNode**

```java
@Test
void approvalRequiredPropagatedToDesiredNode() {
    GoalDefinition goal = /* with humanGating = HumanGating.PROVISION_ONLY */;
    CompilationResult result = compiler.compile(/*...*/);
    // Extract DesiredNode, verify humanGating == PROVISION_ONLY
}
```

- [ ] **Step 2: Implement GoalGraphCompiler changes**

1. Read `goal.humanGating()` and pass to `DesiredNode` constructor (currently hardcodes `HumanGating.NONE`)
2. Read `goal.metadata().get("fault-policy")` — if present, create `ThresholdFaultPolicy` using convention-based mapping from the `#@on-failure` annotation data

- [ ] **Step 3: Write test for fault-policy from on-failure metadata**

- [ ] **Step 4: Run all adapter-ds tests**

Run: `./mvn test -pl goal/adapter-ds -f desiredstate/pom.xml`
Expected: ALL PASS

- [ ] **Step 5: Commit**

```bash
git -C desiredstate add goal/adapter-ds/
git -C desiredstate commit -m "feat: GoalGraphCompiler reads humanGating and fault-policy from goals

#@approval-required → DesiredNode.humanGating.
#@on-failure(retry|abort|skip) → ThresholdFaultPolicy on the goal's node.

Refs casehubio/casehub-desiredstate#263"
```

### Task 8: #@audit CloudEvent enrichment + Documentation + Blog

**Files:**
- Modify: `desiredstate/plugin/runtime/src/main/java/.../StructuralStepEvaluator.java` or `CatalogStepRunner.java`
- Modify: docs and blog files

**Interfaces:**
- Consumes: `ResolvedStep.annotations()` (already available from Walker)

- [ ] **Step 1: Write failing test — audit annotation in CloudEvent data**

```java
@Test
void auditAnnotationIncludedInStepExecutionEvent() {
    // Execute a step with #@audit(provision-step-1)
    // Verify the emitted CloudEvent data includes auditName = "provision-step-1"
}
```

- [ ] **Step 2: Implement CatalogStepRunner/StructuralStepEvaluator audit enrichment**

Read `audit` annotation from `step.annotations()`, include in CloudEvent data when present.

- [ ] **Step 3: Run test to verify it passes**

- [ ] **Step 4: Write annotation reference doc**

Create `desiredstate/docs/guides/annotation-reference.md` listing all `#@` annotations, their scope, surface, behavior, and examples.

- [ ] **Step 5: Update existing goal YAML examples with #@ annotations**

Update plugin authoring guide and goal YAML examples.

- [ ] **Step 6: Update four blog entries**

Add `#@` annotation mentions to:
1. "Stop Maintaining Your Own Step Parser"
2. "Write a Record, Get a Runtime"
3. "Declare the Goal, Not the Steps"
4. "Three Surfaces, One Planner"

- [ ] **Step 7: Run full desiredstate test suite**

Run: `./mvn clean install -f desiredstate/pom.xml`
Expected: BUILD SUCCESS, all tests pass

- [ ] **Step 8: Commit**

```bash
git -C desiredstate add .
git -C desiredstate commit -m "feat: #@audit CloudEvent enrichment + annotation documentation + blog updates

CatalogStepRunner reads #@audit from step annotations for CloudEvent data.
Annotation reference doc covers all 27 annotations. Blog entries updated
with #@ annotation examples.

Refs casehubio/casehub-desiredstate#263"
```

---

## References

- [2026-12-01-annotation-cross-surface-vocab-design.md] — design spec this plan implements
- [platform/yaml-core/src/main/java/io/casehub/yaml/core/annotation/AnnotationExtractor.java] — annotation infrastructure
- [platform/yaml-step-runtime/src/main/java/io/casehub/yaml/step/catalog/Walker.java] — step resolution
- [desiredstate/goal/yaml/src/main/java/io/casehub/desiredstate/goal/yaml/GoalYamlParser.java] — goal parsing
- [desiredstate/goal/core/src/main/java/io/casehub/desiredstate/goal/GoalDefinition.java] — goal model
- [desiredstate/plugin/runtime/src/main/java/io/casehub/desiredstate/plugin/model/PluginParser.java] — plugin parsing
- [engine/goal-adapter/src/main/java/io/casehub/engine/goal/EngineGoalPlanner.java] — GOAP integration
- [workspace specs/issue-263-annotation-cross-surface-vocab/decisions.md] — D1-D4 design decisions
- [GitHub #263] — focal issue

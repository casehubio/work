## D1: Annotation extraction wiring — parser-level extraction

**Choice:** Each parser (GoalYamlParser, PluginParser) reads raw YAML text, calls AnnotationExtractor.extract(rawText), then passes the AnnotationMap to Walker.resolve(steps, registry, annotationMap)
**Alternatives:**
- Walker-level extraction — Walker takes raw YAML and extracts annotations itself. Doesn't work: Walker receives parsed step lists, not raw text, and doesn't know about document-level annotations (#@cost, #@goal).
- Discovery-time extraction — build extensions extract annotations during classpath scan. Couples to framework lifecycle, duplicates across Quarkus/Spring.
**Rationale:** Each parser already reads raw YAML and knows its document structure. GoalYamlParser can interpret goal-level annotations (#@cost, #@effect), PluginParser can interpret plugin-level annotations. Walker handles step-level annotations (#@timeout, #@retry) automatically via MIGRATED_DECORATORS.
**Trade-offs:** None significant — this is the designed pattern, demonstrated by AnnotationIntegrationTest.
**Sources:** platform AnnotationExtractor.java, Walker.java:70-77 (3-arg resolve), AnnotationIntegrationTest.java:33-73, desiredstate GoalYamlParser.java:134, PluginParser.java:138
**Exploration:** quick
**Status:** captured

## D2: GOAP annotation mapping — document-level annotations into metadata map

**Choice:** GoalYamlParser extracts #@cost, #@effect, #@benefit, #@precondition from AnnotationMap document-level annotations and populates GoalDefinition.metadata() map. Replace parseMetadata(JsonNode) with parseMetadata(AnnotationMap). Remove old YAML key approach (cost:, effect:, benefit: as top-level fields). EngineGoalPlanner reads the same metadata keys unchanged.
**Alternatives:**
- Typed GoalDefinition fields — add cost, effect, benefit, precondition as explicit record fields. Stronger typing but couples goal-core to GOAP concepts unnecessarily. EngineGoalPlanner needs field access changes.
- Raw AnnotationMap on GoalDefinition — engine reads annotations directly. Couples engine to platform's AnnotationMap type, breaks the metadata map contract.
**Rationale:** The metadata map is already the stable contract between goal-core and engine-goal-adapter. GoalYamlParser just changes where it reads values from (annotations instead of YAML keys). Engine code is unchanged.
**Trade-offs:** None — pre-release, no backward compatibility needed for the YAML key removal.
**Sources:** GoalYamlParser.java:156-163 (parseMetadata), EngineGoalPlanner.java:115-143 (hasGoapMetadata/toGoapAction), GoalDefinition.java:10 (metadata field)
**Exploration:** quick
**Depends on:** D1 (annotation extraction wiring)
**Status:** captured

## D3: Extension annotations — implement all five

**Choice:** Implement all five extension annotations. Two map to existing infrastructure, three need new work:

1. **#@on-failure(skip|abort)** — Document-level annotation on goal files. GoalYamlParser reads it and populates fault-policy metadata key. Maps to existing ThresholdFaultPolicy infrastructure.

2. **#@approval-required** — Document-level annotation on goal files. GoalYamlParser reads it and sets HumanGating on the compiled DesiredNode. Maps to existing PlanApprovalPolicy/HumanGating infrastructure.

3. **#@condition(${spec.enabled})** — Document-level annotation on goal files. GoalDiscovery evaluates the expression against DomainVariableSource beans at startup/build-time. Goals whose condition evaluates to false are not registered. Discovery-time evaluation (not runtime) — answers "is this goal relevant to this deployment?" not "is this goal satisfied?"

4. **#@audit(provision-step-3)** — Step-level annotation. Already preserved by Walker on ResolvedStep.annotations(). Consumer: execution layer (NodeStepExecutor, ReconciliationEventEmitter) reads #@audit when emitting CloudEvents, includes audit name in event data. No new types needed.

5. **Custom domain annotation registry** — DomainAnnotationHandler SPI in platform (yaml-step-runtime, next to Walker). Domains implement the SPI to declare annotation names they handle and receive annotations at resolution time. Enables validation (unknown annotation warnings) and extensibility.

**Alternatives:**
- Implement only #@on-failure + #@approval-required, file rest as follow-ups. Simpler but misses the opportunity to build the extensibility layer while the annotation system is being wired up.
- Evaluate only, implement none. Defers all extension value.
**Rationale:** Pre-release, all five are tractable. #@on-failure and #@approval-required are trivial mappings. #@condition reuses VariableResolver. #@audit is a consumer-side read of an already-preserved annotation. DomainAnnotationHandler is a small SPI that enables future domain annotations without platform changes.
**Trade-offs:** Scope is larger than M/Med might suggest — but each annotation is individually small, and the DomainAnnotationHandler SPI benefits all future annotation work.
**Sources:** ThresholdFaultPolicy (api/), HumanGating enum (api/), VariableResolver (platform), ResolvedStep.annotations(), ReconciliationEventEmitter (runtime-core/), Walker.java MIGRATED_DECORATORS
**Exploration:** deep-analysis
**Depends on:** D1 (annotation extraction wiring)
**Status:** captured

## D4: Plugin YAML annotation scope — extract once + AnnotationMap.forStepRange()

**Choice:** Full-document extraction + index remapping via a new AnnotationMap.forStepRange(offset, count) method.

GoalYamlParser: full-document extraction works directly — one step list (achieve), no index mismatch. Document-level annotations = goal metadata (#@cost, #@effect). Step-level annotations = achieve step decorators (#@timeout, #@retry).

PluginParser: full-document extraction via AnnotationExtractor.extract(rawText) once. Then for each section (actual-state, provision, deprovision, suspend, resume), create a remapped sub-map using annotationMap.forStepRange(sectionOffset, stepCount). The forStepRange method returns a new AnnotationMap with hierarchical keys remapped to start from 0:
- Global key "2" with offset 2 → "0"
- Global key "2.0" → "0.0"
- Global key "3.1.0" → "1.1.0"
Pass each sub-map to Walker.resolve(steps, registry, subMap).

Platform change: add forStepRange(int offset, int count) to AnnotationMap record. Small, reusable — benefits any future multi-section YAML surface.

**Alternatives:**
- Raw text splitting — split YAML by section before AnnotationExtractor. Requires a pre-Jackson text scanner to find section boundaries by indentation. Fragile, writes a partial YAML parser, duplicates work. PluginParser knows section boundaries from Jackson, but by then raw text is consumed.
- Full-document extraction without remapping — AnnotationExtractor assigns step indices globally, Walker expects per-section indices starting from 0. Index mismatch causes wrong annotations on wrong steps. Does not work.
- Walker offset parameter — Walker.resolve takes a startIndex. Exposes an internal concern of Walker's indexing. Less reusable than AnnotationMap.forStepRange.
**Rationale:** One extraction pass, no raw text parsing complexity. The index mismatch is a data problem (AnnotationMap keys don't match Walker indices), so the fix belongs on the data type (AnnotationMap.forStepRange). The platform change is small (one method on a record) and reusable.
**Trade-offs:** Small platform change required — but AnnotationMap is already in platform, and forStepRange is a natural operation on the type.
**Sources:** PluginParser.java:131-177 (parseSteps per section), AnnotationExtractor.java:15 (extract), AnnotationMap.java:8-10 (record with stepAnnotations map), Walker.java:102-138 (step index loop)
**Exploration:** deep-analysis
**Depends on:** D1 (annotation extraction wiring)
**Status:** captured

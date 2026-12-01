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

## D4: Annotation extraction strategy — extractSection() + per-section extraction (revised after review)

**Choice:** New `AnnotationExtractor.extractSection(String sectionText)` method that enters step mode immediately. Per-section extraction for multi-section documents.

GoalYamlParser: two-pass extraction. `extract(rawText)` for document-level goal annotations (#@cost, #@goal, etc.). Extract achieve section raw text via line scanning, `extractSection(achieveText)` for step-level annotations with indices starting from 0.

PluginParser: `extract(rawText)` for document-level plugin annotations. Per step-containing section: extract section raw text via line scanning, `extractSection(sectionText)` for step annotations per section. Each section gets independent extraction with indices starting from 0.

**Alternatives:**
- Full-document extraction + forStepRange() index remapping — INVALIDATED by review. AnnotationExtractor hardcodes `steps:` as step-mode trigger (goal YAML uses `achieve:`), and `inSteps` never exits (multi-section indices are hierarchical and entangled). Index remapping assumes flat sequential indices that don't exist.
- Section-aware AnnotationExtractor — make extract() learn about multiple section types. Complex, couples extractor to document schemas.
- Post-parse annotation attachment — attach annotations during Jackson parsing phase. Architecturally cleanest but highest change — fundamental redesign of annotation pipeline.
**Rationale:** Per-section extraction keeps the existing `extract()` behavior for playbooks. `extractSection()` is a simple, additive platform method for callers that know their text fragment contains steps. Line scanning for section boundaries is straightforward for documents with known fixed structures (goal YAML, plugin YAML).
**Trade-offs:** Callers must split raw YAML by section via line scanning. Acceptable — both GoalYamlParser and PluginParser have known, fixed document structures.
**Sources:** AnnotationExtractor.java:46-51 (inSteps trigger on steps:/---), AnnotationExtractor.java:74-76 (!inSteps flush path), GoalYamlParser.java (achieve: not recognized), PluginParser.java (multi-section entanglement), Design review R1-02/R1-03/R1-15
**Exploration:** deep-analysis (revised after adversarial review)
**Depends on:** D1 (annotation extraction wiring)
**Status:** revised

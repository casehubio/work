## D1: Storage mechanism

**Choice:** MindMap store nodes in a dedicated "concern-registry" subgraph
**Alternatives:**
- Serialised file (JSON/YAML) on disk — human-readable but introduces file I/O, path management, inconsistent with store-based patterns
- Hybrid (store + exported file) — both benefits but more code
**Rationale:** Consistent with existing consolidation patterns (sentinel nodes, subgraph-scoped data). Queryable, tenant-scoped, no file I/O. Concerns are naturally few (bounded by maxPerPass).
**Trade-offs:** Slightly less human-readable than a YAML file, but DarwinGestationTest can assert on node properties directly.
**Sources:** QualityInspectionPhase sentinel node pattern, ConsolidationArtifact sealed interface
**Exploration:** quick
**Status:** captured

## D2: Versioning depth

**Choice:** Configurable with options, defaulting to full run snapshots
**Alternatives:**
- Current state + timestamps only — simpler but no history comparison
**Rationale:** User wants full coverage by default with the ability to dial down. Full snapshots enable concern drift analysis across pipeline runs.
**Trade-offs:** More storage per run; config complexity.
**Sources:** QualityInspectionPhase delta computation pattern, InspectionDelta
**Exploration:** quick
**Status:** captured

## D3: Applying accepted concerns

**Choice:** Dedicated ConcernApplicationPhase runs early in consolidation, owns all graph mutations
**Alternatives:**
- Feed into existing phases (MergeDetectionPhase, etc.) — reuses logic but couples concern management to multiple phases
- Route by category — simple removals direct, complex actions to existing phases — more nuanced but more code paths
**Rationale:** Self-contained, clear ownership. A single phase that reads ACCEPTED concerns and executes removals/merges before other phases run.
**Trade-offs:** Some duplication with existing merge/removal logic, but concerns are pre-decided (no detection needed).
**Sources:** ConsolidationPhase interface, phase priority ordering
**Exploration:** quick
**Status:** captured

## D4: Rejected concern suppression

**Choice:** Inspection-level suppression — QualityInspectionPhase checks rejected concerns before emitting findings
**Alternatives:**
- Remediation-level suppression — findings still generated, remediation skips matching ones. Wastes report space.
- Report-level filtering — both phases run normally, filtered at output. Wastes LLM tokens.
**Rationale:** Prevents wasted LLM calls entirely. The finding never appears in the report. Most efficient.
**Trade-offs:** Couples QualityInspectionPhase to concern store (needs to read concern nodes). But inspection already reads sentinel state.
**Sources:** QualityInspectionPhase detector methods, findSentinelNode pattern
**Exploration:** quick
**Status:** captured

## D5: Module placement

**Choice:** Data model in cognition-api (alongside InspectionFinding, RemediationOutcome)
**Alternatives:**
- mindmap-api — alongside ConsolidationArtifact structurally, but concerns reference cognition-api types (cross-dependency)
- New concern-api module — clean separation but overkill for 3-4 records
**Rationale:** Keeps the full inspection→remediation→concern data model together. mindmap-intelligence already depends on cognition-api.
**Trade-offs:** cognition-api grows slightly, but the types are cohesive.
**Sources:** cognition-api inspection package, module dependency graph
**Exploration:** quick
**Status:** captured

## D6: Concern identity key

**Choice:** (category, entity-ID set) — precise match against the exact finding
**Alternatives:**
- (category, entity-name) — survives node ID changes but could false-match on name collisions
- (category, entity-ID, question-hash) — most specific but brittle if question wording evolves
**Rationale:** Stable across name changes. If the entity is removed or merged, the concern naturally stops matching. Precise enough to avoid false suppression.
**Trade-offs:** Won't survive re-import where node IDs change. Acceptable because re-import is a fresh start.
**Sources:** InspectionFinding record (category + affectedEntities fields)
**Exploration:** quick
**Status:** captured

## D7: Overall architecture

**Choice:** Concern-as-node with dedicated subgraph (Approach A)
**Alternatives:**
- Separate ConcernStore SPI — cleaner separation but adds new SPI and store infrastructure, breaks pattern
- Properties on affected nodes — simpler storage but pollutes entity nodes, hard to query, bad for multi-entity findings
**Rationale:** Natural extension of existing sentinel-node and subgraph patterns. Concerns are queryable first-class entities in a clean namespace.
**Trade-offs:** Slight increase in MindMap node count, but concerns are few.
**Sources:** SubgraphTypes, MindMapStore API, QualityInspectionPhase sentinel pattern
**Exploration:** quick
**Depends on:** D1, D3, D5
**Status:** captured

## D1: Gallery data source

**Choice:** YAML fixture files checked into mosaic
**Alternatives:**
- Fetch from REST at render time — requires running backend, invented types still need fixtures
- Build-time snapshot — static but adds build complexity, loses YAML source presentation
**Rationale:** Gallery is static HTML; fixtures keep it self-contained with no backend dependency. YAML fixtures preserve the gallery's YAML-source-to-rendered-view presentation.
**Trade-offs:** Fixtures can drift from real YAML sources over time; no automatic sync.
**Sources:** GalleryMcpAdapter.java (engine), AgencySpecsResource.java (agency), gallery.html (mosaic)
**Exploration:** quick
**Status:** captured

## D2: Content for uninhabited pattern types

**Choice:** Realistic domain examples (plausible CaseHub scenarios)
**Alternatives:**
- Minimal type-satisfying stubs — gallery looks sparse for these patterns
- Drop uninhabited patterns — gallery only shows what has real YAML today
**Rationale:** Gallery showcases the full component library. Realistic examples exercise the full type surface and demonstrate what the patterns are for.
**Trade-offs:** Curated examples are fiction, not real project data.
**Sources:** agency patterns/*.yaml (real sources), mosaic-core types/patterns/ (type contracts)
**Exploration:** quick
**Status:** captured

## D3: Fixture file organisation

**Choice:** Per-component YAML files in `packages/agent-viewer/fixtures/`
**Alternatives:**
- Single consolidated fixture file — harder to maintain, obscures provenance
- JSON fixtures from projection output — loses YAML source presentation
**Rationale:** Small individual files are easy to maintain, update, and trace provenance. Each file can note whether it's sourced from real YAML or curated.
**Trade-offs:** Many small files vs one large file.
**Sources:** gallery.html current inline YAML structure
**Exploration:** quick
**Status:** captured

## D4: Presentation concerns (icons, drillDown) owned by mosaic

**Choice:** Icons, iconColor, and drillDown flags are mosaic presentation data, included in fixture files
**Alternatives:**
- Engine projection produces these — wrong layer, UI concerns don't belong in topology projection
**Rationale:** Engine produces topology (agents, order, barriers). Mosaic decides how to render it.
**Trade-offs:** None — this is straightforward separation of concerns.
**Sources:** CoordinationPipelineProjection.java (engine), coordination-types.ts (mosaic)
**Exploration:** quick
**Status:** captured

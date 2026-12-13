# Decisions — Re-ingestion Pipeline and Convergence

## D1: Unified scope

**Choice:** Treat #1374, #1382, #1383 as one investigation: "can we make looping both safe and useful?"
**Alternatives:**
- Separate issues with sequential implementation — adds artificial boundaries between tightly coupled concerns
**Rationale:** Idempotency, convergence, and the polishing loop are all facets of the same question. The experiments inform each other.
**Trade-offs:** Larger scope per issue; mitigated by the natural layering (PhaseOutcome → scheduler → test)
**Sources:** #1370 (epic), #1382, #1383, pipeline-cycle-vision memory
**Exploration:** quick
**Status:** captured

## D2: Architecture — gestation-only, engram is lesser connectome

**Choice:** No export→re-import cycle. Re-ingestion is just continuing to run gestation passes on the same stores. An engram is a lesser connectome — they're points on the same enrichment continuum.
**Alternatives:**
- Full re-generation (re-extract from source text) — adds value only if entity vocabulary has grown; not needed for convergence verification
- Hybrid (gestation for convergence, re-generation for quality) — premature; test gestation-only first, re-generation is a separate experiment
**Rationale:** The question is whether consolidation phases converge. That's answered by running more passes, not by round-tripping through export/import.
**Trade-offs:** Doesn't test whether re-generation with enriched vocabulary improves quality — that's #1375's concern
**Sources:** User insight ("an engram is just a lesser connectome"), #1374 issue body, prior Python-era convergence loop design (issue-468)
**Exploration:** quick
**Status:** captured

## D3: Mutation counting via PhaseOutcome

**Choice:** Change `ConsolidationPhase.run()` to return `PhaseOutcome` record with typed mutation counts (nodesAdded, nodesUpdated, edgesAdded, nodesMerged, nodesRemoved).
**Alternatives:**
- Store observer/decorator counting — more accurate (catches indirect mutations) but heavier infrastructure, phases can't distinguish intentional from incidental mutations
- Single total count — simpler but loses per-type convergence analysis
**Rationale:** Most phases already track counts in local variables. Returning them is minimal work. Typed counts enable richer convergence analysis (edge creation may settle before merge detection).
**Trade-offs:** Requires updating all 17 phase implementations; some phases may undercount if mutations happen through helper methods
**Sources:** ConsolidationPhase.java, ConsolidationScheduler.java, ExperienceConsolidationPhase (local `formed.size()`), MergeDetectionPhase (local `mergeCount`), ConfidenceCalibrationPhase (local `updated`)
**Exploration:** quick
**Status:** captured

## D4: Every loop produces a new connectome

**Choice:** Each gestation cycle exports a numbered connectome (connectome-0.json, connectome-1.json, ...). The sequence is the convergence audit trail.
**Alternatives:**
- Overwrite single connectome — loses history, no comparison possible
- Store only quality metrics without full snapshot — lighter but can't inspect structural changes
**Rationale:** Connectomes are the first-class artifact. Versioning them gives both quality comparison and structural diff capability.
**Trade-offs:** Disk usage scales with pass count; mitigated by convergence keeping pass count low
**Sources:** User instruction, ConnectomeSerializer, existing connectome-0.json export in DarwinGestationTest
**Exploration:** quick
**Status:** captured

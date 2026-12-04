# Decisions — #1282 Methodology Audit

## D1: Scope — prescribe all identified dimensions

**Choice:** Prescribe all 23 new dimensions (12 Tier 1 implemented-not-prescribed + 11 Tier 2 planned-not-implemented)
**Alternatives:**
- Selective (only biographically extractable) — risks re-extraction when planned capabilities land
- Skip Tier 2 entirely — accepts future re-extraction cost
**Rationale:** The re-run is expensive; capturing data for future import code is cheap insurance. The methodology is prescriptive — it defines what should be extracted, not what can currently be imported.
**Trade-offs:** Larger methodology doc; some Tier 2 dimensions may produce lower-quality LLM output from biographical text since they lack calibrated assessment frameworks.
**Sources:** Issue audit (#1271, #1276, #1282, #543, #538, #594, #604, #591, #598, #602, #600, #490, #790, #416), runtime consumer audit (CognitiveDerivationEngine 15+ pathways, PersonalityStateIntegrator)
**Exploration:** quick
**Status:** captured

## D2: Structure — extend existing Phase 2 checklist

**Choice:** Add new dimensions as §4.17–4.28+ in the existing flat checklist structure
**Alternatives:**
- Group into new phases (Phase 3/4/5) — cleaner hierarchy but restructures 900 lines of working methodology
- Split by extraction pass (§4b/4c/4d) — aligns with scripts but adds navigational complexity
**Rationale:** Preserves the established pattern. Each section is self-contained and independently reviewable. The type-discriminated table (§4.0b) is the integration point.
**Trade-offs:** Doc grows from ~1738 to ~2500 lines. Manageable since each section is self-contained with its own checklist table.
**Sources:** Existing methodology structure (§4.1–4.16 pattern), biography handler audit
**Exploration:** quick
**Status:** captured

## D3: Psychological frameworks — prescribe specific theories

**Choice:** Name the specific framework, list dimensions and scales for each Tier 2 psychological construct
**Alternatives:**
- Framework-agnostic (prescribe data shape only) — more future-proof but less actionable for prompt design
**Rationale:** Same pattern as OCC emotions (§4.2 names 22 types) and SEC appraisal (§4.3 names 8 Scherer dimensions). The methodology is the reference — extraction prompts copy from it.
**Trade-offs:** Locks in specific theories. If the field moves beyond Haidt's 6 dimensions or Vaillant's hierarchy, the methodology needs updating. Acceptable since these are well-established frameworks.
**Sources:** #594 (Haidt 2001, Graham et al. 2013), #604 (Vaillant 1992), #591 (Baker et al. 2017), #598 (Kahneman & Tversky 1979), #602 (Ainslie 1975, Mazur 1987)
**Exploration:** quick
**Status:** captured

## D4: Dead schema — prescribe data, flag wiring gaps

**Choice:** Prescribe extracting all data dimensions including those whose handlers currently have dead schema. File separate implementation issues for handler wiring gaps.
**Alternatives:**
- Out of scope — methodology only prescribes extraction, not import wiring
**Rationale:** The data is valuable regardless of current handler state. Separating "what to extract" from "what to import" keeps the methodology focused while creating a clear backlog for handler fixes.
**Trade-offs:** Creates implementation work (handler wiring issues) alongside the methodology update. Those are low-complexity fixes.
**Sources:** Biography handler audit (6 dead schema fields identified)
**Exploration:** quick
**Status:** captured

## D5: Execution strategy — section-by-section addition

**Choice:** Approach A — add each new dimension as a §4.N section following the established pattern, then update §4.0b (type-discriminated table), §4.0c (two-pass enrichment lists), §6 (quality gates), §7 (worked example), and Appendix A (prompt templates)
**Alternatives:**
- Restructure then add — high-risk, huge diff, contradicts D2
- Separate companion doc — splits single source of truth
**Rationale:** Preserves doc structure, keeps one source of truth, each addition follows the established pattern. The type-discriminated table and prompt templates are integration points.
**Trade-offs:** None significant — this is the natural extension of D2.
**Sources:** Existing methodology doc structure
**Exploration:** quick
**Depends on:** D2 (structure decision)
**Status:** captured

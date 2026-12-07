## D1: All 5 biographies need fresh re-authoring

**Choice:** All 5 subjects (Frida, Darwin, Napoleon, Marcus, Atticus) get fresh re-authoring from scratch
**Alternatives:**
- Skip Frida (had #1302 validation run) — her pipeline run predated the final methodology improvements
- Selective re-authoring (only subjects with THIN dimensions) — misses the chance to lift ADEQUATE to RICH everywhere
**Rationale:** All existing biographies were written before the improved methodology (§0.2a exemplars, writing guidance for weak dimensions, full §0.7 three-agent pipeline). Even Frida's #1302 validation was a format test, not a production run with the final methodology.
**Trade-offs:** 5× the work vs selective, but produces a uniformly high-quality corpus
**Sources:** biography-authoring.md, richness-matrix.json, #1302 (validation only)
**Exploration:** quick
**Status:** captured

## D2: One subject per session

**Choice:** Execute one full pipeline pass (Author → Adversary → Judge → incorporate → second pass → extraction) per session
**Alternatives:**
- Multiple subjects per session — degrades quality as context fills
- Parallel subagent dispatch — Author agent needs 8000+ words of thick prose, can't be parallelized meaningfully
**Rationale:** Each full pipeline pass consumes most of a context window. The Author alone produces 8000+ words guided by the full methodology. Quality degrades with context pressure.
**Trade-offs:** More sessions, but each produces higher quality output
**Sources:** biography-authoring.md §0.1 (300-600 words × 15+ passages)
**Exploration:** quick
**Status:** captured

## D3: Subject ordering — Frida first

**Choice:** Frida → Darwin → Napoleon → Marcus → Atticus
**Alternatives:**
- Weakest-first (Darwin/Napoleon) — higher risk for first run
- Alphabetical — no strategic value
**Rationale:** Frida was the validation subject for #1302, so the Author has the most reference material. Her single THIN dimension (defense mechanisms) is a focused target. First run discovers remaining methodology/tooling issues on the best-understood subject. Darwin and Napoleon follow (most to gain — 3 weak dims each). Marcus and Atticus last (1 weak dim each).
**Trade-offs:** Frida's existing pipeline artifacts (gaps.yaml, inclusions.yaml) could bias the new Author — mitigated by writing fresh, not revising
**Sources:** richness-matrix.json
**Exploration:** quick
**Status:** captured

## D4: Fresh write with existing biography as reference

**Choice:** Author starts from scratch using existing biography as factual reference material, not a template
**Alternatives:**
- Pure fresh write — loses factual research effort
- Revise existing in place — structural problems (flat prose, missing inner states) baked into passage architecture
**Rationale:** Preserves factual homework (historical episodes, relationships, timeline) while getting the cognitive thickness the old versions lack. Existing biographies renamed to `biography-v0.md` for comparison.
**Trade-offs:** Author may unconsciously replicate old structure — mitigated by methodology exemplars driving new writing patterns
**Sources:** biography-authoring.md §0.2a (dimension exemplars)
**Exploration:** quick
**Status:** captured

## D5: Author receives full input context

**Choice:** All 5 inputs: subject identity, existing biography (as reference), full methodology (§0.1-§0.7), richness matrix (per-subject + corpus), source material guidance
**Alternatives:**
- Trim methodology to summary — loses the exemplars and writing guidance that drive quality
- Skip richness matrix — loses corpus-level awareness
**Rationale:** "Full richness" target requires the Author to have every signal. The methodology exemplars (§0.2a) are the primary quality driver. The richness matrix shows which dimensions need the most attention per subject.
**Trade-offs:** Large input context for the Author agent, but that's the ceiling we're trying to hit
**Sources:** biography-authoring.md, richness-matrix.json
**Exploration:** quick
**Status:** captured

## D6: Extract after each subject

**Choice:** Run full extraction pipeline (extract → enrich → assemble → score) after each subject's biography is finalized
**Alternatives:**
- Batch extraction after all 5 — loses feedback loop; systematic authoring weakness discovered in subject 4 would require going back to fix 1-3
**Rationale:** Each subject's richness scores update the corpus matrix, giving the Judge better corpus-level awareness for subsequent subjects. This is the whole point of #1303 (richness scorer feedback loop).
**Trade-offs:** Slower overall, but catches issues early
**Sources:** #1303 (richness scorer wiring), dimensional_richness.py
**Exploration:** quick
**Status:** captured

## D7: Tightened success criteria — RICH everywhere

**Choice:** RICH target across all 15 dimensions per biography; ADEQUATE as minimum hard gate; zero THIN or ADEQUATE columns in corpus matrix; weak dimensions (ToM, defense, habituation, relationships) RICH in at least 4/5 subjects
**Alternatives:**
- Original issue criteria (RICH or ADEQUATE, habituation RICH in 3/5) — leaves room for systematic weakness
**Rationale:** "Full richness" means the target is RICH everywhere. The improved methodology with exemplars and writing guidance was designed to lift weak dimensions. Corpus-level zero ADEQUATE columns ensures no shared blind spots.
**Trade-offs:** May require more second-pass iterations on some subjects, but that's what the pipeline is for
**Sources:** richness-matrix.json, biography-authoring.md §0.2a (writing guidance for weak dimensions)
**Exploration:** quick
**Status:** captured

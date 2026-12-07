# Biography Re-authoring Implementation Plan

> **For agentic workers:** Each batch is one subject's full AAJ pipeline
> pass — one batch per session. Within each batch, steps are sequential
> and produce durable artifacts. The session's executor is both the
> orchestrator and the Author/Adversary/Judge agents (dispatched as
> subagents). After each subject, run the extraction pipeline and
> richness scorer before proceeding to the next session.

**Focal issue:** #1294 — Re-author all 5 biographies through Author-Adversary-Judge pipeline
**Issue group:** #1294 (also satisfies #1158 re-extraction on completion)

**Goal:** Produce 5 cognitively rich biographies through the three-agent quality pipeline, then extract each into an engram scoring RICH across all 15 dimensions.

**Architecture:** Each subject follows the same 14-step protocol: preserve existing → Author writes → Adversary reviews (two-phase) → Judge scores → Author incorporates → second-pass quality gate → extract → score → verify. The richness matrix updates after each subject, feeding corpus-level awareness into subsequent Judges.

**Tech Stack:** Python extraction scripts (biographies/scripts/), LLM agents (Author/Adversary/Judge dispatched as Claude subagents), dimensional richness scorer

## Global Constraints

- Minimum 15 passages, 300-600 words each, 8000+ words total per biography
- All 15 cognitive richness dimensions must score RICH (target) or ADEQUATE (hard gate)
- Goal count 40-80 per biography after deduplication
- Corpus coverage matrix: zero THIN columns, zero ADEQUATE columns (target)
- Weak dimensions (ToM, defense, habituation, relationships) must be RICH in 4/5 subjects
- Two full AAJ passes maximum per subject (§0.7 Step 5)
- Existing biographies preserved as `biography-v0.md` — never overwrite or delete

---

## Per-Subject Pipeline Protocol

Each batch below follows these 14 steps. The steps are identical across subjects; subject-specific details (identity, sources, weak dimensions) are in each batch's header.

### Step 1: Preserve existing versions

Rename current files to preserve for comparison:
```bash
# In biographies/<subject>/
mv biography.md biography-v0.md        # if no v0 exists yet
mv engram.json engram-v0.json          # preserve old engram
rm -rf corpus/                         # clear extraction intermediates
```
If `biography-v1.md` already exists (Frida, Darwin, Napoleon), keep it — it's a prior intermediate version.

### Step 2: Author writes new biography

Dispatch Author subagent with these inputs:
1. `biography-authoring.md` — full methodology (§0.1-§0.7)
2. `biography-v0.md` — existing biography as factual reference only
3. `richness-matrix.json` — current corpus richness ratings
4. Subject identity and source material guidance (from batch header)
5. The subject's weak dimensions (from batch header) — dimensions to pay special attention to

The Author writes `biography.md` — a fresh biography, not a revision of v0.

**Author instructions:** Follow §0.1 passage architecture (15+ passages, 300-600 words each). Follow §0.2 cognitive richness dimensions — every passage should be thick. Use §0.2a exemplars as the quality benchmark. Pay special attention to the subject's weak dimensions listed in the batch header. Follow §0.4 writing style (specific, internally focused, analytically honest, relationship-rich, temporally grounded). Follow §0.3 passage types for full coverage. Follow §0.6 goal volume guidance.

### Step 3: Author records omissions

The Author also produces `omissions.yaml` — a manifest of deliberate exclusions per §0.7 Step 1. Every scope decision must be recorded with topic, reason, dimensions_affected, source_available, and author_recommendation.

### Step 4: Adversary Phase A — blind scan

Dispatch Adversary subagent with ONLY `biography.md` (no access to `omissions.yaml`). The Adversary identifies gaps across the 5 categories from §0.7 Step 2: missing life periods, missing relationships, thin cognitive dimensions, missing psychological patterns, missing contradictions.

Output: initial findings list (not yet written to `gaps.yaml`).

### Step 5: Adversary Phase B — manifest challenge

Same Adversary now also reads `omissions.yaml`. Challenges the Author's justifications. Flags blind-spot findings from Phase A that the Author didn't list in their manifest.

Output: `gaps.yaml` with all findings tagged `found_in: blind_scan` or `found_in: manifest_challenge`.

### Step 6: Judge scores

Dispatch Judge subagent with `omissions.yaml`, `gaps.yaml`, and `richness-matrix.json`.

The Judge scores each finding on 9 inclusion dimensions (§0.7 Step 3), applies corpus coverage boost (+0.05 per weak dimension served, max +0.15), and produces `inclusions.yaml` with verdicts: INCLUDE (≥0.55), DISCRETION (0.35-0.55), OMIT (<0.35).

### Step 7: Author incorporates

The Author incorporates all INCLUDE items plus any DISCRETION items that fit naturally. The Author may appeal any INCLUDE verdict with evidence (§0.7 Step 4).

Output: updated `biography.md`.

### Step 8: Second-pass Adversary

Fresh Adversary pass on the updated biography — same two-phase process (blind scan → manifest challenge). Uses the updated `omissions.yaml` if the Author added new entries.

Output: `gaps-pass2.yaml`.

### Step 9: Second-pass Judge — quality gate

Judge scores any new findings from the second pass. If no finding scores ≥0.55 composite, the biography is ready. If findings remain above threshold, the Author incorporates them and the biography proceeds to extraction (two full passes maximum).

Output: `inclusions-pass2.yaml`.

### Step 10: Run extraction pipeline

```bash
biographies/scripts/run_pipeline.sh \
    biographies/<subject>/biography.md \
    biographies/<subject>/
```

This runs the full extraction pipeline: chunk → NLP baseline → LLM gap sweep → structural extraction → cognitive enrichment → entity synthesis → personality profile → subject profile → trajectory synthesis → assembly → dangling resolution → orphan closure → verification → richness scoring.

### Step 11: Run dimensional richness scorer

The pipeline's Step 9 already runs the richness scorer. Check the output:

```bash
cat biographies/<subject>/richness-report.json
```

Verify: all 15 dimensions RICH (target), no dimension below ADEQUATE (hard gate).

### Step 12: Compare against previous engram

```bash
biographies/scripts/.venv/bin/python3 biographies/scripts/dimensional_richness.py \
    biographies/<subject>/engram.json \
    --compare biographies/<subject>/engram-v0.json
```

Verify: no regression on any dimension that was previously RICH.

### Step 13: Update corpus richness matrix

The pipeline's final step already updates `richness-matrix.json`. Verify the corpus-level view:

```bash
cat biographies/richness-matrix.json
```

### Step 14: Commit all artifacts

```bash
git add biographies/<subject>/
git add biographies/richness-matrix.json
git commit -m "feat: re-author <Subject> through AAJ pipeline Refs #1294"
```

---

## Batch 1: Frida Kahlo

**Subject:** Frida Kahlo (1907-1954), Mexican painter
**Type:** Historical
**Directory:** `biographies/frida-kahlo/`
**Existing versions:** `biography-v1.md` (pre-#1302), current `biography.md` (post-#1302 validation, 9238 words)
**Weak dimensions:** Defense mechanisms (THIN)
**Source material:** Hayden Herrera's biography, Frida's diary and letters, documented exhibition and medical history
**Key relationships to include:** Diego Rivera (primary), Cristina Kahlo (sibling betrayal/reconciliation), Isolda/Antonio (surrogate children), Alejandro Gómez Arias (first love), Nickolas Muray, Leon Trotsky
**Special attention:** Theory of mind about Diego's internal states (identified as gap in #1302). Defense mechanisms shown as behavioral patterns, not clinical labels (§0.2a guidance). Habituation across repeated medical episodes and Diego's infidelities.

**Version preservation for Frida:**
```
biography-v0.md  ← rename current biography-v1.md (the pre-#1302 original)
biography-v1.md  ← rename current biography.md (post-#1302 validation)
biography.md     ← new AAJ output (this work)
```

Execute Steps 1-14 from the Per-Subject Pipeline Protocol above.

---

## Batch 2: Charles Darwin

**Subject:** Charles Darwin (1809-1882), English naturalist
**Type:** Historical
**Directory:** `biographies/darwin/`
**Existing versions:** `biography-v1.md`, current `biography.md` (9511 words)
**Weak dimensions:** Theory of mind (THIN), Defense mechanisms (ADEQUATE), Relationships (ADEQUATE)
**Source material:** Janet Browne's two-volume biography, Darwin's autobiography, correspondence with Hooker/Huxley/Wallace, notebooks
**Key relationships to include:** Emma Wedgwood Darwin (wife — faith vs science tension), Robert FitzRoy (Beagle captain — friendship to estrangement), Alfred Russel Wallace (priority crisis), Joseph Hooker (confidant), Thomas Huxley ("Darwin's Bulldog"), Robert Darwin (father — approval-seeking)
**Special attention:** Theory of mind — what Darwin believed others thought about his theory, especially his wife's religious distress. Defense mechanisms — his chronic illness as psychosomatic shield (scholarly debate). Relationships — depth of specific interactions, not just mention of names. Habituation — his methodical daily routine as coping mechanism.

Execute Steps 1-14 from the Per-Subject Pipeline Protocol above.

---

## Batch 3: Napoleon Bonaparte

**Subject:** Napoleon Bonaparte (1769-1821), French military leader and Emperor
**Type:** Historical
**Directory:** `biographies/napoleon/`
**Existing versions:** `biography-v1.md`, current `biography.md` (8916 words)
**Weak dimensions:** Theory of mind (THIN), Habituation (ADEQUATE), Relationships (ADEQUATE)
**Source material:** Andrew Roberts' biography, Napoleon's correspondence and memoirs, St. Helena accounts
**Key relationships to include:** Josephine de Beauharnais (love/power/succession), Talleyrand (trust/betrayal/political theory of mind), Metternich (adversarial theory of mind), Marie-Louise (political marriage vs genuine attachment), Letizia Bonaparte (mother — Corsican values), Marshal Ney (loyalty under pressure)
**Special attention:** Theory of mind — Napoleon's readings of his marshals' loyalty, his models of enemy commanders' intentions, his misreading of Talleyrand. Habituation — response to battlefield casualties over 20 years, diminishing returns of military victory. Relationships — depth of Talleyrand dynamic (biggest gap identified in original adversarial review).

Execute Steps 1-14 from the Per-Subject Pipeline Protocol above.

---

## Batch 4: Marcus Aurelius

**Subject:** Marcus Aurelius (121-180 AD), Roman Emperor and Stoic philosopher
**Type:** Historical
**Directory:** `biographies/marcus-aurelius/`
**Existing versions:** current `biography.md` (8865 words, no v1)
**Weak dimensions:** Defense mechanisms (ADEQUATE)
**Source material:** Meditations (primary), Cassius Dio, Historia Augusta, Marcus's correspondence with Fronto
**Key relationships to include:** Lucius Verus (co-emperor — managing an inadequate partner), Faustina (wife — rumors vs loyalty), Commodus (son — failure of philosophical parenting), Fronto (tutor — rhetorical to philosophical shift), Avidius Cassius (trusted general turned rebel)
**Special attention:** Defense mechanisms — Stoic practice as intellectualization (the Meditations are themselves a defense mechanism). The gap between Stoic ideals and imperial action (executing Christians, prosecuting wars). Theory of mind — what Marcus believed about Commodus's character, whether he saw the warning signs.

Execute Steps 1-14 from the Per-Subject Pipeline Protocol above.

---

## Batch 5: Atticus Finch

**Subject:** Atticus Finch, fictional lawyer from Maycomb, Alabama
**Type:** Fictional (canonical: *To Kill a Mockingbird* by Harper Lee; secondary: *Go Set a Watchman*)
**Directory:** `biographies/atticus-finch/`
**Existing versions:** current `biography.md` (8168 words, no v1)
**Weak dimensions:** Habituation (ADEQUATE)
**Source material:** *To Kill a Mockingbird* (primary canon), *Go Set a Watchman* (secondary — earlier draft, different characterization, treat with care)
**Key relationships to include:** Scout (daughter — moral education), Jem (son — different attachment style), Boo Radley (moral lesson in prejudice), Tom Robinson (moral crisis), Bob Ewell (threat), Calpurnia (complicated racial dynamics), Mrs. Dubose (moral lesson in courage)
**Special attention:** Habituation — Atticus's steady temperament under repeated provocation (the trial, Bob Ewell's threats, community ostracism). How his responses change — or don't — across escalating threats. Fictional subject constraints: only state what the text supports, mark inferences explicitly (§0.5).

Execute Steps 1-14 from the Per-Subject Pipeline Protocol above.

---

## Final Verification (after all 5 batches)

After all 5 subjects are complete, verify the corpus-level gates:

```bash
cat biographies/richness-matrix.json
```

**Check:**
- [ ] Zero THIN columns
- [ ] Zero ADEQUATE columns (target)
- [ ] Theory of mind: RICH in 4/5 subjects
- [ ] Defense mechanisms: RICH in 4/5 subjects
- [ ] Habituation: RICH in 4/5 subjects
- [ ] Relationships: RICH in 4/5 subjects

If any corpus-level gate fails, identify which subject(s) need targeted improvement and schedule a follow-up session.

## References

- `docs/specs/issue-1294-reauthor-biographies-aaj/2026-12-07-reauthor-biographies-design.md` — design spec
- `biographies/docs/biography-authoring.md` — authoring methodology (§0.1-§0.7)
- `biographies/docs/cognitive-extraction-methodology.md` — extraction pipeline specification
- `biographies/scripts/run_pipeline.sh` — extraction pipeline runner
- `biographies/scripts/dimensional_richness.py` — richness scorer
- `biographies/richness-matrix.json` — current corpus richness ratings
- `biographies/frida-kahlo/inclusions.yaml` — #1302 Judge output (reference format)
- GitHub #1294, #1158, #1302, #1303

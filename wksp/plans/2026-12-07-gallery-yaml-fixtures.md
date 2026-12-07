# Gallery YAML Fixtures Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use
> subagent-driven-development (recommended) or executing-plans to
> implement this plan task-by-task. Each task follows TDD
> (test-driven-development) and uses ide-tooling for structural
> editing. Steps use checkbox (`- [ ]`) syntax for tracking.

**Focal issue:** #258 — Gallery demo data should come from real YAML project definitions
**Issue group:** #258

**Goal:** Replace ~1700 lines of inline YAML in `gallery.html` with checked-in fixture files, sourcing content from real platform YAML where it exists.

**Architecture:** Create `packages/agent-viewer/fixtures/` with per-component YAML files organised by domain. Gallery.html switches from inline template literal YAML to Vite `?raw` imports. The `renderComponentSection` helper and tab panel builder stay unchanged — they already consume YAML strings.

**Tech Stack:** TypeScript, Lit, Vite (`?raw` imports), YAML

## Global Constraints

- Fixture files use `.yaml` extension (not `.yml`)
- Each fixture includes a `# Source:` comment header for provenance
- `category` field is mosaic-only — included directly in pattern fixtures
- Icons, iconColor, drillDown are mosaic presentation data — included in pipeline fixtures
- Routing strategy section stays as inline JS objects (not YAML)
- Gallery must render identically after the switch — visual regression is a failure
- ARIA attributes on all components must continue to pass `yarn aria-check`

---

## Batch 1: Fixture files — eidos descriptors and patterns

### Task 1: Create eidos descriptor fixtures

**Files:**
- Create: `packages/agent-viewer/fixtures/eidos/leonardo.yaml`
- Create: `packages/agent-viewer/fixtures/eidos/kyc-identity.yaml`
- Create: `packages/agent-viewer/fixtures/eidos/leonardo-compact.yaml`

**Interfaces:**
- Produces: Three YAML files conforming to `AgentDescriptor` type (`packages/agent-viewer/src/agent-types.ts`)

- [ ] **Step 1: Create fixtures directory**

```bash
mkdir -p packages/agent-viewer/fixtures/eidos
```

- [ ] **Step 2: Create leonardo.yaml**

Extract content of `const eidosYaml` from `gallery.html:358-432`. Prepend provenance comment:
```yaml
# Source: curated (exercises full AgentDescriptor type surface)
# Domain: Renaissance polymath — full descriptor with archetype, disposition, capabilities, goals, constraints, briefing
```

The content is the existing inline YAML verbatim — it already exercises the full type surface (disposition with weighted values, capabilities with qualityHint, structured goals with priority/visibility, constraints with severity, briefing).

- [ ] **Step 3: Create kyc-identity.yaml**

Not imported by gallery.html directly — included as a reference fixture showing real engine descriptor format. Source from engine's real agent descriptor at `engine/examples/yaml/kyc-pipeline/agents/identity-extractor.yaml`. Add fields to match `AgentDescriptor` type surface:
```yaml
# Source: engine/examples/yaml/kyc-pipeline/agents/identity-extractor.yaml
# Added: structured goals/constraints (engine uses bare strings), disposition, archetype
agentId: kyc-identity-extractor
name: identity-extractor
description: "Extracts structured identity fields from submitted KYC documents — passport, driving licence, national ID"
archetype: analyst
provider: anthropic
modelFamily: claude
modelVersion: opus-5
slot: plant
disposition:
  ruleFollowing: strict
  riskAppetite:
    - term: cautious
      weight: 0.9
    - term: bold
      weight: 0.1
  autonomy:
    - term: guided
      weight: 0.7
    - term: autonomous
      weight: 0.3
  conflictMode: avoiding
capabilities:
  - name: identity-verification
    tags: [kyc, document-analysis]
    qualityHint: 0.92
  - name: document-extraction
    tags: [ocr, structured-output]
    qualityHint: 0.88
goals:
  - name: extract-identity-fields
    description: "Extract all required identity fields from submitted documents with high accuracy"
    priority: PRIMARY
    visibility: PUBLIC
  - name: flag-inconsistencies
    description: "Detect and flag inconsistencies between document fields"
    priority: SECONDARY
    visibility: PUBLIC
constraints:
  - name: pii-handling
    description: "All extracted PII must be handled according to data classification policy"
    severity: HARD
    visibility: PUBLIC
briefing: |
  You are an identity verification specialist. Your role is to extract structured
  identity data from submitted documents with high accuracy and flag any inconsistencies.
```

- [ ] **Step 4: Create leonardo-compact.yaml**

Extract content of `const viewerDescriptorYaml` from `gallery.html:1163-1207`. Prepend:
```yaml
# Source: curated (compact variant of leonardo.yaml for agent-viewer composition)
```

- [ ] **Step 5: Commit**

```bash
git add packages/agent-viewer/fixtures/eidos/
git commit -m "feat(agent-viewer): add eidos descriptor fixture files

Extract inline YAML from gallery.html to standalone fixture files.
leonardo.yaml exercises full AgentDescriptor type surface.
kyc-identity.yaml sourced from engine kyc-pipeline agent descriptor.

Refs #258

Co-Authored-By: Claude Opus 4.6 (1M context) <noreply@anthropic.com>"
```

### Task 2: Create deliberation and governance pattern fixtures

**Files:**
- Create: `packages/agent-viewer/fixtures/patterns/deliberation/voting.yaml`
- Create: `packages/agent-viewer/fixtures/patterns/deliberation/debate.yaml`
- Create: `packages/agent-viewer/fixtures/patterns/deliberation/negotiation.yaml`
- Create: `packages/agent-viewer/fixtures/patterns/deliberation/coalition.yaml`
- Create: `packages/agent-viewer/fixtures/patterns/deliberation/normative.yaml`
- Create: `packages/agent-viewer/fixtures/patterns/governance/judgment.yaml`
- Create: `packages/agent-viewer/fixtures/patterns/governance/oversight.yaml`

**Interfaces:**
- Produces: Seven YAML files conforming to `PatternCategory` types from `packages/mosaic-core/src/types/patterns/`

- [ ] **Step 1: Create directories**

```bash
mkdir -p packages/agent-viewer/fixtures/patterns/deliberation
mkdir -p packages/agent-viewer/fixtures/patterns/governance
```

- [ ] **Step 2: Create voting.yaml**

Extract `const votingYaml` from `gallery.html:443-485`. Prepend:
```yaml
# Source: agency/agentic-yaml/src/test/resources/patterns/voting.yaml
# Added: category field (mosaic concept, deterministic from type)
```
Content is the existing inline YAML verbatim — it already includes `category: deliberation`.

- [ ] **Step 3: Create debate.yaml**

Extract `const debateYaml` from `gallery.html:496-526`. Same provenance pattern.

- [ ] **Step 4: Create negotiation.yaml**

Extract `const negotiationYaml` from `gallery.html:578-603`. Prepend:
```yaml
# Source: curated (no complete agency YAML fixture for negotiation)
# Domain: contract terms negotiation
```

- [ ] **Step 5: Create coalition.yaml**

Extract `const coalitionYaml` from `gallery.html:614-647`. Prepend:
```yaml
# Source: curated (no agency YAML fixture for coalition)
# Domain: incident response team formation
```

- [ ] **Step 6: Create normative.yaml**

Extract `const normativeYaml` from `gallery.html:653-680`. Prepend:
```yaml
# Source: curated (no agency YAML fixture for normative)
# Domain: policy arbitration
```

- [ ] **Step 7: Create judgment.yaml**

Extract `const judgmentYaml` from `gallery.html:691-713`. Prepend:
```yaml
# Source: curated (no agency YAML fixture for judgment)
# Domain: deployment approval gate
```

- [ ] **Step 8: Create oversight.yaml**

Extract `const oversightYaml` from `gallery.html:537-551`. Prepend:
```yaml
# Source: curated (no agency YAML fixture for oversight)
# Domain: deployment readiness gate
```

- [ ] **Step 9: Commit**

```bash
git add packages/agent-viewer/fixtures/patterns/
git commit -m "feat(agent-viewer): add deliberation and governance pattern fixtures

7 pattern fixtures: voting, debate (sourced from agency), negotiation,
coalition, normative (curated), judgment, oversight (curated).

Refs #258

Co-Authored-By: Claude Opus 4.6 (1M context) <noreply@anthropic.com>"
```

### Task 3: Create orchestration, perception, optimisation, social, and playbook pattern fixtures

**Files:**
- Create: `packages/agent-viewer/fixtures/patterns/orchestration/supervisor.yaml`
- Create: `packages/agent-viewer/fixtures/patterns/orchestration/choreography.yaml`
- Create: `packages/agent-viewer/fixtures/patterns/orchestration/saga.yaml`
- Create: `packages/agent-viewer/fixtures/patterns/orchestration/decomposition.yaml`
- Create: `packages/agent-viewer/fixtures/patterns/perception/summarisation.yaml`
- Create: `packages/agent-viewer/fixtures/patterns/perception/observation.yaml`
- Create: `packages/agent-viewer/fixtures/patterns/perception/narrative.yaml`
- Create: `packages/agent-viewer/fixtures/patterns/optimisation/prompt-optimisation.yaml`
- Create: `packages/agent-viewer/fixtures/patterns/social/cognition.yaml`
- Create: `packages/agent-viewer/fixtures/patterns/social/memory-hygiene.yaml`
- Create: `packages/agent-viewer/fixtures/patterns/playbook/sequence.yaml`

**Interfaces:**
- Produces: Eleven YAML files conforming to pattern types

- [ ] **Step 1: Create directories**

```bash
mkdir -p packages/agent-viewer/fixtures/patterns/orchestration
mkdir -p packages/agent-viewer/fixtures/patterns/perception
mkdir -p packages/agent-viewer/fixtures/patterns/optimisation
mkdir -p packages/agent-viewer/fixtures/patterns/social
mkdir -p packages/agent-viewer/fixtures/patterns/playbook
```

- [ ] **Step 2: Create orchestration fixtures**

Extract from gallery.html:
- `supervisor.yaml` ← `const supervisorYaml` (line 724). Source: `agency/agentic-yaml/src/test/resources/patterns/supervisor.yaml`
- `choreography.yaml` ← `const choreographyYaml` (line 762). Source: curated
- `saga.yaml` ← `const sagaYaml` (line 801). Source: curated
- `decomposition.yaml` ← `const decompositionYaml` (line 838). Source: curated

Each file gets the appropriate `# Source:` provenance header.

- [ ] **Step 3: Create perception fixtures**

Extract from gallery.html:
- `summarisation.yaml` ← `const summarisationYaml` (line 930). Source: `agency/summarisation-yaml/src/test/resources/`
- `observation.yaml` ← `const observationYaml` (line 963). Source: curated
- `narrative.yaml` ← `const narrativeYaml` (line 1002). Source: curated

- [ ] **Step 4: Create optimisation, social, playbook fixtures**

Extract from gallery.html:
- `prompt-optimisation.yaml` ← `const promptOptYaml` (line 1031). Source: curated
- `cognition.yaml` ← `const cognitionYaml` (line 1081). Source: `agency/agentic-yaml/src/test/resources/cognition/full.yaml`
- `memory-hygiene.yaml` ← `const memoryHygieneYaml` (line 1141). Source: curated
- `sequence.yaml` ← `const playbookYaml` (line 562). Source: curated

- [ ] **Step 5: Commit**

```bash
git add packages/agent-viewer/fixtures/patterns/
git commit -m "feat(agent-viewer): add orchestration, perception, social, playbook fixtures

11 pattern fixtures covering all remaining categories.
supervisor, summarisation, cognition sourced from agency YAML.
Remaining are curated domain examples.

Refs #258

Co-Authored-By: Claude Opus 4.6 (1M context) <noreply@anthropic.com>"
```

---

## Batch 2: Pipeline, diff, viewer compact fixtures

### Task 4: Create pipeline, diff, and viewer compact fixtures

**Files:**
- Create: `packages/agent-viewer/fixtures/pipelines/kyc-verification.yaml`
- Create: `packages/agent-viewer/fixtures/pipelines/kyc-diff-before.yaml`
- Create: `packages/agent-viewer/fixtures/pipelines/kyc-diff-after.yaml`
- Create: `packages/agent-viewer/fixtures/viewer/debate-compact.yaml`
- Create: `packages/agent-viewer/fixtures/viewer/supervisor-compact.yaml`
- Create: `packages/agent-viewer/fixtures/viewer/choreography-compact.yaml`
- Create: `packages/agent-viewer/fixtures/viewer/saga-compact.yaml`
- Create: `packages/agent-viewer/fixtures/viewer/decomposition-compact.yaml`

**Interfaces:**
- Produces: Eight YAML files — pipeline fixtures conforming to `CoordinationPipeline` type (`packages/agent-viewer/src/coordination-types.ts`), compact pattern fixtures for viewer compositions

- [ ] **Step 1: Create directories**

```bash
mkdir -p packages/agent-viewer/fixtures/pipelines
mkdir -p packages/agent-viewer/fixtures/viewer
```

- [ ] **Step 2: Create kyc-verification.yaml**

Extract `const coordinationYaml` from `gallery.html:1528-1619`. Prepend:
```yaml
# Source: curated (CoordinationPipeline is a mosaic visualization model)
# Domain: KYC verification pipeline with parallel extraction, quorum barrier, conditional routing
```
This is the gallery's richest fixture — it exercises phases (step, signal, parallel, quorum), drillDown, routing/cases with icons, expression params.

- [ ] **Step 3: Create diff fixtures**

Convert the inline JS objects `diffOld` (gallery.html:1684-1701) and `diffNew` (gallery.html:1703-1727) to YAML format.

`kyc-diff-before.yaml`:
```yaml
# Source: curated (coordination diff — before state)
name: KYC Pipeline
phases:
  - type: step
    action: agent-delegate
    target: doc-classifier
    model: sonnet-5
  - type: signal
    name: docs-classified
    description: fan-out to extractors
  - type: parallel
    lanes:
      identity:
        - action: agent-delegate
          target: id-extract
      financial:
        - action: agent-delegate
          target: fin-extract
      address:
        - action: agent-delegate
          target: addr-extract
  - type: quorum
    name: extraction-complete
    required: 2
    of: 3
  - type: step
    action: agent-delegate
    target: risk-assessor
    model: opus-5
    params:
      descriptor: kyc-risk-decision
```

`kyc-diff-after.yaml`:
```yaml
# Source: curated (coordination diff — after state: PEP lane added, quorum tightened)
name: KYC Pipeline
phases:
  - type: step
    action: agent-delegate
    target: doc-classifier
    model: sonnet-5
  - type: signal
    name: docs-classified
    description: fan-out to extractors
  - type: parallel
    lanes:
      identity:
        - action: agent-delegate
          target: id-extract
      financial:
        - action: agent-delegate
          target: fin-extract
      address:
        - action: agent-delegate
          target: addr-extract
      pep-screener:
        - action: agent-delegate
          target: pep-screen
  - type: quorum
    name: extraction-complete
    required: 3
    of: 4
  - type: step
    action: agent-delegate
    target: risk-assessor
    model: opus-5
    params:
      descriptor: kyc-risk-decision
      params.pepResult: "${pep-screener.result}"
```

- [ ] **Step 4: Create viewer compact fixtures**

Extract from gallery.html:
- `debate-compact.yaml` ← `const viewerPatternYaml` (line 1209)
- `supervisor-compact.yaml` ← `const supervisorViewerYaml` (line 1313)
- `choreography-compact.yaml` ← `const choreographyViewerYaml` (line 1343)
- `saga-compact.yaml` ← `const sagaViewerYaml` (line 1371)
- `decomposition-compact.yaml` ← `const decompositionViewerYaml` (line 1403)

Each gets a `# Source: curated (compact variant for agent-viewer composition)` header.

- [ ] **Step 5: Commit**

```bash
git add packages/agent-viewer/fixtures/
git commit -m "feat(agent-viewer): add pipeline, diff, and viewer compact fixtures

KYC pipeline with full phase types (step/signal/parallel/quorum/routing).
Diff before/after pair for coordination-diff-view.
5 compact pattern variants for agent-viewer composition sections.

Refs #258

Co-Authored-By: Claude Opus 4.6 (1M context) <noreply@anthropic.com>"
```

---

## Batch 3: Gallery rewrite and verification

### Task 5: Rewrite gallery.html to use fixture imports

**Files:**
- Modify: `packages/agent-viewer/gallery.html`

**Interfaces:**
- Consumes: All fixture files from Tasks 1-4

- [ ] **Step 1: Replace inline YAML constants with `?raw` imports**

At the top of the `<script type="module">` block (after component imports, before the `highlightYaml` function), replace all `const xxxYaml = \`...\`` declarations with imports:

```typescript
// Eidos descriptors
import eidosYaml from './fixtures/eidos/leonardo.yaml?raw';
import viewerDescriptorYaml from './fixtures/eidos/leonardo-compact.yaml?raw';

// Deliberation patterns
import votingYaml from './fixtures/patterns/deliberation/voting.yaml?raw';
import debateYaml from './fixtures/patterns/deliberation/debate.yaml?raw';
import negotiationYaml from './fixtures/patterns/deliberation/negotiation.yaml?raw';
import coalitionYaml from './fixtures/patterns/deliberation/coalition.yaml?raw';
import normativeYaml from './fixtures/patterns/deliberation/normative.yaml?raw';

// Governance patterns
import judgmentYaml from './fixtures/patterns/governance/judgment.yaml?raw';
import oversightYaml from './fixtures/patterns/governance/oversight.yaml?raw';

// Orchestration patterns
import supervisorYaml from './fixtures/patterns/orchestration/supervisor.yaml?raw';
import choreographyYaml from './fixtures/patterns/orchestration/choreography.yaml?raw';
import sagaYaml from './fixtures/patterns/orchestration/saga.yaml?raw';
import decompositionYaml from './fixtures/patterns/orchestration/decomposition.yaml?raw';

// Perception patterns
import summarisationYaml from './fixtures/patterns/perception/summarisation.yaml?raw';
import observationYaml from './fixtures/patterns/perception/observation.yaml?raw';
import narrativeYaml from './fixtures/patterns/perception/narrative.yaml?raw';

// Optimisation patterns
import promptOptYaml from './fixtures/patterns/optimisation/prompt-optimisation.yaml?raw';

// Social patterns
import cognitionYaml from './fixtures/patterns/social/cognition.yaml?raw';
import memoryHygieneYaml from './fixtures/patterns/social/memory-hygiene.yaml?raw';

// Playbook patterns
import playbookYaml from './fixtures/patterns/playbook/sequence.yaml?raw';

// Viewer compact patterns
import viewerPatternYaml from './fixtures/viewer/debate-compact.yaml?raw';
import supervisorViewerYaml from './fixtures/viewer/supervisor-compact.yaml?raw';
import choreographyViewerYaml from './fixtures/viewer/choreography-compact.yaml?raw';
import sagaViewerYaml from './fixtures/viewer/saga-compact.yaml?raw';
import decompositionViewerYaml from './fixtures/viewer/decomposition-compact.yaml?raw';

// Pipeline fixtures
import coordinationYaml from './fixtures/pipelines/kyc-verification.yaml?raw';
import diffBeforeYaml from './fixtures/pipelines/kyc-diff-before.yaml?raw';
import diffAfterYaml from './fixtures/pipelines/kyc-diff-after.yaml?raw';
```

- [ ] **Step 2: Remove all inline YAML template literal declarations**

Delete every `const xxxYaml = \`...\`\;` block. The variable names are preserved by the import names, so all downstream `renderComponentSection` calls remain unchanged.

Also delete the `const combinedYaml = ...` line (gallery.html:1234) and replace its usage with:
```typescript
const combinedYaml = `# --- descriptor (eidos) ---\n${viewerDescriptorYaml.trim()}\n\n# --- pattern (agency) ---\n${viewerPatternYaml.trim()}`;
```
(This line stays — it's a concatenation, not a fixture.)

- [ ] **Step 3: Convert diff section to use YAML fixtures**

Replace the inline JS object declarations for `diffOld` and `diffNew` (gallery.html:1684-1727) with:
```typescript
const diffOld = parse(diffBeforeYaml);
const diffNew = parse(diffAfterYaml);
```

- [ ] **Step 4: Run typecheck**

```bash
yarn typecheck
```

Expected: PASS. `?raw` imports produce `string` type, matching the existing usage of YAML template literals.

- [ ] **Step 5: Commit**

```bash
git add packages/agent-viewer/gallery.html
git commit -m "feat(agent-viewer): switch gallery from inline YAML to fixture imports

Replace ~1700 lines of inline YAML template literals with Vite ?raw
imports from fixtures/ directory. All renderComponentSection calls
unchanged — they already consume YAML strings.

Refs #258

Co-Authored-By: Claude Opus 4.6 (1M context) <noreply@anthropic.com>"
```

### Task 6: Visual verification in Playwright

**Files:**
- None modified — verification only

- [ ] **Step 1: Start Vite dev server**

```bash
npx vite --open packages/agent-viewer/gallery.html
```

- [ ] **Step 2: Navigate to gallery in Playwright**

Open the gallery URL in Playwright and verify:
- All 7 main sections render (Eidos, Agent Viewer compositions, Pattern Views, Deliberation+Governance, Orchestration, Perception/Optimisation/Social, Coordination Pipeline)
- YAML tab shows syntax-highlighted source for each section
- Coordination diff view renders before/after comparison
- Agent drill-down shows breadcrumb, tabs
- No console errors

- [ ] **Step 3: Run existing tests**

```bash
yarn test
```

Expected: All existing agent-viewer tests pass unchanged (they use their own test data, not gallery fixtures).

- [ ] **Step 4: Run aria-check**

```bash
yarn aria-check
```

Expected: PASS — no component changes, only data source changes.

## References

- [2026-12-07-gallery-yaml-fixtures-design.md] — design spec this plan implements
- [packages/agent-viewer/gallery.html] — current gallery with inline YAML (1735 lines)
- [packages/agent-viewer/src/agent-types.ts] — AgentDescriptor type contract
- [packages/agent-viewer/src/coordination-types.ts] — CoordinationPipeline type contract
- [packages/mosaic-core/src/types/patterns/] — PatternCategory type hierarchy
- [agency/agentic-yaml/src/test/resources/patterns/] — real agency pattern YAML sources
- [eidos/examples/agent-scenarios/src/test/resources/META-INF/eidos/descriptors.yaml] — real eidos descriptors
- [engine/examples/yaml/kyc-pipeline/agents/] — real engine agent descriptors
- [GitHub #258] — focal issue

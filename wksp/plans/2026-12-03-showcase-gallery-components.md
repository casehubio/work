# Showcase Gallery — Infrastructure + Missing Components

> **For agentic workers:** REQUIRED SUB-SKILL: Use
> subagent-driven-development (recommended) or executing-plans to
> implement this plan task-by-task. Each task follows TDD
> (test-driven-development) and uses ide-tooling for structural
> editing. Steps use checkbox (`- [ ]`) syntax for tracking.

**Focal issue:** #348 — Add missing components to showcase gallery with simulation corpus data
**Issue group:** #348

**Goal:** Clean up the gallery infrastructure (shared CSS, auto-aliases, better grouping), then add the 23 missing components using the improved patterns.

**Architecture:** The existing `examples/` app is a Lit-based gallery shell with sidebar navigation, hash routing, and 59 page modules. Infrastructure improvements extract shared CSS and event-log patterns, auto-generate vite aliases, and restructure NAV categories to match CLAUDE.md domain groups. Then 23 new page modules are added using the cleaned-up infrastructure.

**Tech Stack:** Lit 3, TypeScript, Vite, pages-data DataSource (where applicable)

## Global Constraints

- All gallery pages use `@casehubio/mosaic-*` package imports (never relative `../../../components/`)
- Every component demo must include ARIA assertions if the component has ARIA attributes
- NAV categories must align with CLAUDE.md domain groups
- Shared CSS via `examplePageStyles` — no duplicated style blocks in new pages
- Event-log pattern via `EventLogMixin` — no inline `_eventLog` reimplementation

---

## Batch 1: Gallery Infrastructure

### Task 1: Extract shared CSS into `example-page-styles.ts`

**Files:**
- Create: `examples/src/example-page-styles.ts`
- Test: `examples/src/example-page-styles.test.ts`

**Interfaces:**
- Produces: `examplePageStyles: CSSResult` — Lit CSS template literal covering `:host`, `h2`, `h3`, `p`, `.demo-section`, `.event-log`, `.controls`, `.control-group`, `select`, `button`, `.card`, `.card-label`

- [ ] **Step 1: Write the failing test**

```typescript
import { describe, it, expect } from 'vitest';
import { examplePageStyles } from './example-page-styles.js';
import { CSSResult } from 'lit';

describe('examplePageStyles', () => {
  it('exports a CSSResult', () => {
    expect(examplePageStyles).toBeInstanceOf(CSSResult);
  });

  it('contains host display block', () => {
    const text = examplePageStyles.cssText;
    expect(text).toContain(':host');
    expect(text).toContain('display: block');
  });

  it('contains demo-section styles', () => {
    expect(examplePageStyles.cssText).toContain('.demo-section');
  });

  it('contains event-log styles', () => {
    expect(examplePageStyles.cssText).toContain('.event-log');
  });

  it('contains controls styles', () => {
    expect(examplePageStyles.cssText).toContain('.controls');
  });
});
```

- [ ] **Step 2: Run test to verify it fails**

Run: `yarn --cwd examples vitest run src/example-page-styles.test.ts`
Expected: FAIL — module not found

- [ ] **Step 3: Write the shared CSS module**

```typescript
import { css } from 'lit';

export const examplePageStyles = css`
  :host { display: block; padding: 24px; font-family: var(--pages-font-family, system-ui, sans-serif); }

  h2 { margin-bottom: 8px; font-size: 20px; font-weight: 600; color: var(--pages-neutral-12, #111); }
  h3 { margin: 24px 0 12px; font-size: 16px; font-weight: 600; color: var(--pages-neutral-12, #111); }
  p { margin-bottom: 24px; color: var(--pages-neutral-11, #555); font-size: 14px; }

  .demo-section {
    margin-top: 24px;
    padding: 16px;
    border: 1px solid var(--pages-neutral-5, #d1d5db);
    border-radius: 8px;
  }

  .event-log {
    margin-top: 24px;
    padding: 16px;
    background: var(--pages-neutral-2, #f5f5f5);
    border-radius: 8px;
    max-height: 200px;
    overflow-y: auto;
  }
  .event-log h3 { margin: 0 0 8px 0; font-size: 16px; font-weight: 600; }
  .event-log pre { margin: 0; font-size: 14px; font-family: monospace; white-space: pre-wrap; }

  .controls {
    display: flex;
    gap: 16px;
    margin-bottom: 24px;
    padding: 16px;
    background: var(--pages-neutral-3, #f5f5f5);
    border-radius: 8px;
    align-items: flex-end;
    flex-wrap: wrap;
  }

  .control-group {
    display: flex;
    flex-direction: column;
    gap: 4px;
  }
  .control-group label {
    font-size: 14px;
    font-weight: 600;
    color: var(--pages-neutral-9, #666);
  }

  select, button {
    padding: 8px;
    border: 1px solid var(--pages-neutral-5, #d1d5db);
    border-radius: 4px;
    font-size: 16px;
    background: var(--pages-neutral-3, #fff);
    color: var(--pages-neutral-12, #111);
  }
  button { cursor: pointer; padding: 8px 16px; }
  button:hover { background: var(--pages-neutral-3, #f5f5f5); }

  .card {
    border: 1px solid var(--pages-neutral-5, #e0e0e0);
    border-radius: 6px;
    padding: 16px;
    background: var(--pages-neutral-1, #fff);
  }
  .card-label {
    font-size: 12px;
    color: var(--pages-neutral-9, #888);
    margin-bottom: 8px;
    font-weight: 500;
    text-transform: uppercase;
    letter-spacing: 0.03em;
  }

  .grid {
    display: grid;
    grid-template-columns: repeat(auto-fill, minmax(220px, 1fr));
    gap: 16px;
    max-width: 900px;
  }

  .scenario {
    max-width: 700px;
    border: 1px solid var(--pages-neutral-5, #e0e0e0);
    border-radius: 6px;
    padding: 20px;
    margin-bottom: 24px;
    background: var(--pages-neutral-1, #fff);
  }
`;
```

- [ ] **Step 4: Run test to verify it passes**

Run: `yarn --cwd examples vitest run src/example-page-styles.test.ts`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add examples/src/example-page-styles.ts examples/src/example-page-styles.test.ts
git commit -m "feat(#348): extract shared CSS for gallery pages

Co-Authored-By: Claude Opus 4.6 (1M context) <noreply@anthropic.com>"
```

### Task 2: Extract EventLogMixin

**Files:**
- Create: `examples/src/event-log-mixin.ts`
- Test: `examples/src/event-log-mixin.test.ts`

**Interfaces:**
- Produces: `EventLogMixin(Base)` — Lit mixin adding `_eventLog: string[]`, `_logEvent(msg: string): void`, `renderEventLog(): TemplateResult`

- [ ] **Step 1: Write the failing test**

```typescript
import { describe, it, expect, beforeEach, afterEach } from 'vitest';
import { LitElement, html } from 'lit';
import { customElement } from 'lit/decorators.js';
import { EventLogMixin } from './event-log-mixin.js';

@customElement('test-event-log-host')
class TestHost extends EventLogMixin(LitElement) {
  override render() {
    return html`<div>${this.renderEventLog()}</div>`;
  }
}

describe('EventLogMixin', () => {
  let el: TestHost;

  beforeEach(async () => {
    el = document.createElement('test-event-log-host') as TestHost;
    document.body.appendChild(el);
    await el.updateComplete;
  });

  afterEach(() => { document.body.innerHTML = ''; });

  it('starts with empty log', () => {
    expect(el._eventLog).toEqual([]);
  });

  it('logs events with timestamp', () => {
    el._logEvent('test message');
    expect(el._eventLog).toHaveLength(1);
    expect(el._eventLog[0]).toContain('test message');
  });

  it('keeps only last 10 entries', () => {
    for (let i = 0; i < 15; i++) el._logEvent(`msg-${i}`);
    expect(el._eventLog).toHaveLength(10);
    expect(el._eventLog[0]).toContain('msg-14');
  });

  it('renders nothing when empty', async () => {
    await el.updateComplete;
    expect(el.shadowRoot!.querySelector('.event-log')).toBeNull();
  });

  it('renders log when populated', async () => {
    el._logEvent('visible');
    await el.updateComplete;
    const log = el.shadowRoot!.querySelector('.event-log');
    expect(log).toBeTruthy();
    expect(log!.textContent).toContain('visible');
  });
});
```

- [ ] **Step 2: Run test to verify it fails**

Run: `yarn --cwd examples vitest run src/event-log-mixin.test.ts`
Expected: FAIL — module not found

- [ ] **Step 3: Write the mixin**

```typescript
import { html, type LitElement, type TemplateResult } from 'lit';
import { state } from 'lit/decorators.js';

type Constructor<T = {}> = new (...args: any[]) => T;

export function EventLogMixin<T extends Constructor<LitElement>>(Base: T) {
  class EventLogHost extends Base {
    @state() _eventLog: string[] = [];

    _logEvent(message: string): void {
      this._eventLog = [
        `[${new Date().toLocaleTimeString()}] ${message}`,
        ...this._eventLog.slice(0, 9),
      ];
    }

    renderEventLog(): TemplateResult | typeof import('lit').nothing {
      if (this._eventLog.length === 0) return html``;
      return html`
        <div class="event-log">
          <h3>Event Log</h3>
          <pre>${this._eventLog.join('\n')}</pre>
        </div>
      `;
    }
  }
  return EventLogHost as Constructor<{
    _eventLog: string[];
    _logEvent(message: string): void;
    renderEventLog(): TemplateResult;
  }> & T;
}
```

- [ ] **Step 4: Run test to verify it passes**

Run: `yarn --cwd examples vitest run src/event-log-mixin.test.ts`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add examples/src/event-log-mixin.ts examples/src/event-log-mixin.test.ts
git commit -m "feat(#348): extract EventLogMixin for gallery pages

Co-Authored-By: Claude Opus 4.6 (1M context) <noreply@anthropic.com>"
```

### Task 3: Auto-generate mosaic vite aliases

**Files:**
- Create: `examples/vite-mosaic-aliases.ts`
- Test: `examples/vite-mosaic-aliases.test.ts`
- Modify: `examples/vite.config.ts`

**Interfaces:**
- Produces: `generateMosaicAliases(projectRoot: string): Alias[]` — scans `components/` and `packages/` dirs, reads each `package.json` for the `name` field, maps to `src/` or `src/index.ts`

- [ ] **Step 1: Write the failing test**

```typescript
import { describe, it, expect } from 'vitest';
import { generateMosaicAliases } from './vite-mosaic-aliases.js';
import { resolve } from 'path';

describe('generateMosaicAliases', () => {
  const projectRoot = resolve(__dirname, '..');

  it('returns an array of aliases', () => {
    const aliases = generateMosaicAliases(projectRoot);
    expect(Array.isArray(aliases)).toBe(true);
    expect(aliases.length).toBeGreaterThan(0);
  });

  it('includes mosaic-core from packages/', () => {
    const aliases = generateMosaicAliases(projectRoot);
    const core = aliases.find(a => a.find === '@casehubio/mosaic-core');
    expect(core).toBeTruthy();
    expect(core!.replacement).toContain('packages/mosaic-core/src');
  });

  it('includes channel-activity from components/', () => {
    const aliases = generateMosaicAliases(projectRoot);
    const ca = aliases.find(a => a.find === '@casehubio/mosaic-channel-activity');
    expect(ca).toBeTruthy();
    expect(ca!.replacement).toContain('components/channel-activity/src');
  });

  it('does not include non-mosaic packages', () => {
    const aliases = generateMosaicAliases(projectRoot);
    const nonMosaic = aliases.find(a => typeof a.find === 'string' && a.find.includes('pages-'));
    expect(nonMosaic).toBeUndefined();
  });
});
```

- [ ] **Step 2: Run test to verify it fails**

Run: `yarn --cwd examples vitest run vite-mosaic-aliases.test.ts`
Expected: FAIL — module not found

- [ ] **Step 3: Write the alias generator**

```typescript
import { readdirSync, readFileSync, existsSync } from 'fs';
import { resolve, join } from 'path';

interface Alias {
  find: string | RegExp;
  replacement: string;
}

export function generateMosaicAliases(projectRoot: string): Alias[] {
  const aliases: Alias[] = [];
  const dirs = ['components', 'packages'];

  for (const dir of dirs) {
    const base = resolve(projectRoot, dir);
    if (!existsSync(base)) continue;

    for (const entry of readdirSync(base, { withFileTypes: true })) {
      if (!entry.isDirectory()) continue;
      const pkgPath = join(base, entry.name, 'package.json');
      if (!existsSync(pkgPath)) continue;

      const pkg = JSON.parse(readFileSync(pkgPath, 'utf-8'));
      const name: string | undefined = pkg.name;
      if (!name || !name.startsWith('@casehubio/mosaic-')) continue;

      const srcDir = join(base, entry.name, 'src');
      const indexPath = join(srcDir, 'index.ts');
      const replacement = existsSync(indexPath) ? srcDir : srcDir;

      aliases.push({ find: name, replacement });
    }
  }

  return aliases;
}
```

- [ ] **Step 4: Run test to verify it passes**

Run: `yarn --cwd examples vitest run vite-mosaic-aliases.test.ts`
Expected: PASS

- [ ] **Step 5: Replace manual mosaic aliases in vite.config.ts**

Replace the ~41 manual `@casehubio/mosaic-*` alias entries in `examples/vite.config.ts` with:

```typescript
import { generateMosaicAliases } from './vite-mosaic-aliases.js';

// In the alias array, replace all @casehubio/mosaic-* entries with:
...generateMosaicAliases(resolve(__dirname, '..')),
// Keep the non-mosaic aliases (pages-*, graph-*, react, lit, etc.) as-is
```

- [ ] **Step 6: Verify the dev server starts**

Run: `yarn --cwd examples dev` — verify it boots without alias resolution errors.

- [ ] **Step 7: Commit**

```bash
git add examples/vite-mosaic-aliases.ts examples/vite-mosaic-aliases.test.ts examples/vite.config.ts
git commit -m "feat(#348): auto-generate mosaic vite aliases from package.json

Co-Authored-By: Claude Opus 4.6 (1M context) <noreply@anthropic.com>"
```

### Task 4: Restructure NAV categories in shell.ts

**Files:**
- Modify: `examples/src/shell.ts`
- Test: `examples/src/shell.test.ts` (if exists, otherwise create)

**Interfaces:**
- Consumes: Existing NAV array in shell.ts
- Produces: Restructured NAV matching CLAUDE.md domain groups

The current NAV has 6 categories with a 27-item "Components" catch-all. Restructure to match CLAUDE.md domains:

| Old Category | New Categories |
|---|---|
| Components (27 items) | Work Items, Trust & Compliance, SLA & GDPR, Channel & Conversation, Notifications, Audit & Events, Layout |
| Orchestration (7) | Agency & Orchestration (keep, rename) |
| Diagrams (5) | Case & Diagrams (rename, add case-flow-viewer etc.) |
| Composed (6) | remove — redistribute items to their domain groups |
| Document Workbench (9) | Documents (rename) |
| Agent Setup (2) | Agent Config (rename, add agent-catalog etc.) |

- [ ] **Step 1: Write the test**

```typescript
import { describe, it, expect } from 'vitest';

// Import NAV from shell.ts (may need to export it)
// Verify category names and item counts
describe('NAV categories', () => {
  it('has no catch-all Components category', () => {
    // NAV should not have a category with more than 10 items
  });

  it('groups trust items together', () => {
    // trust-score, trust-feedback, trust-workbench should be in same category
  });

  it('has all 68+ items across categories', () => {
    // total item count should cover all existing pages
  });
});
```

- [ ] **Step 2: Restructure the NAV array**

Replace the NAV constant in `shell.ts` with domain-aligned categories. Update the `renderPage()` switch to match (hash paths change). Keep existing page modules unchanged — only the routing changes.

New NAV structure:
```typescript
const NAV: NavCategory[] = [
  { label: 'Work Items', items: [row, inbox, detail, queue, workbench, worker-task-pane] },
  { label: 'Agent Config', items: [avatar, avatar-step, manifest-editor, agent-catalog, agent-profile, agent-profile-panel, agent-personality-workbench, agent-relationship-editor] },
  { label: 'Trust & Compliance', items: [trust-score, trust-feedback, trust-workbench, compliance-summary, routing-rationale, similarity-panel, approval-gate] },
  { label: 'SLA & GDPR', items: [sla-indicator, sla-breach-policy, gdpr-erasure] },
  { label: 'Case & Diagrams', items: [case-explorer, case-dependency-graph, casehub-diagram, swf-diagram, org-diagram, htn-diagram, diagram-workbench, diagram-export, desired-state-graph, case-flow-viewer] },
  { label: 'Agency & Orchestration', items: [decomposition-tree, plan-item-tree, plan-model-dashboard, dag-viewer, execution-monitor, orchestration-workbench, summarisation-timeline] },
  { label: 'Channel & Conversation', items: [channel-activity, commitment-lifecycle, commitment-viz, conversation-viewer, push-updates] },
  { label: 'Audit & Events', items: [audit-trail, event-trail, timeline-events, timeline-commitment, timeline-custom, narrative-timeline] },
  { label: 'Evolution', items: [evolution-config, evolution-workbench] },
  { label: 'Infra & Ops', items: [service-card, cluster-panel, reconciliation-status, dimension-dashboard, topology-viewer, project-dashboard, completeness-matrix] },
  { label: 'Notifications', items: [notifications, kpi-metric-row] },
  { label: 'Sessions', items: [session-workbench, session-detail, session-list, login-page, connection-manager, preferences-editor] },
  { label: 'Documents', items: [document-diff, debate-feed, review-tracker, document-timeline, context-gauge, doc-picker, brainstorm-options, brainstorm-picker, workspace-status, contributor-workbench] },
  { label: 'Layout', items: [grouped-data-view, rendering-primitives, data-table, confirm-dialog] },
];
```

- [ ] **Step 3: Update renderPage() switch cases**

Update hash paths to match new categories. E.g. `#components/trust-score` → `#trust-compliance/trust-score`.

- [ ] **Step 4: Verify navigation works**

Run dev server, click through every category, confirm all existing pages render correctly.

- [ ] **Step 5: Commit**

```bash
git add examples/src/shell.ts
git commit -m "feat(#348): restructure gallery NAV to match CLAUDE.md domain groups

Co-Authored-By: Claude Opus 4.6 (1M context) <noreply@anthropic.com>"
```

### Task 5: Migrate relative-import pages to package imports

**Files:**
- Modify: 9 page files that use relative imports

**Pages to migrate:**
- `commitment-lifecycle-page.ts`, `compliance-summary-page.ts`, `grouped-data-view-page.ts`, `similarity-panel-page.ts`, `sla-breach-policy-page.ts`, `trust-feedback-page.ts`, `worker-task-pane-page.ts` (relative-only)
- `commitment-viz-page.ts`, `trust-score-page.ts` (mixed)

- [ ] **Step 1: For each page, replace relative imports with package imports**

Example: in `compliance-summary-page.ts`, change:
```typescript
import '../../../components/compliance-summary/src/compliance-summary.js';
```
to:
```typescript
import '@casehubio/mosaic-compliance-summary';
```

The auto-generated aliases from Task 3 resolve these.

- [ ] **Step 2: Add any missing workspace deps to examples/package.json**

Check which `@casehubio/mosaic-*` packages are imported but missing from `examples/package.json` dependencies. Add them as `"workspace:*"`.

- [ ] **Step 3: Verify the dev server starts and pages render**

Run: `yarn --cwd examples dev` — navigate to each migrated page.

- [ ] **Step 4: Commit**

```bash
git add examples/src/pages/ examples/package.json
git commit -m "feat(#348): migrate gallery pages to package imports

Co-Authored-By: Claude Opus 4.6 (1M context) <noreply@anthropic.com>"
```

### Task 6: Clean up dead mock data

**Files:**
- Delete: `examples/mock-data/inbox-summary.json` (unreferenced)

- [ ] **Step 1: Verify no references exist**

Run: `grep -r "inbox-summary" examples/` — should return nothing except the file itself.

- [ ] **Step 2: Delete and commit**

```bash
git rm examples/mock-data/inbox-summary.json
git commit -m "chore(#348): remove unreferenced inbox-summary.json mock data

Co-Authored-By: Claude Opus 4.6 (1M context) <noreply@anthropic.com>"
```

---

## Batch 2: Agent Config Components (5 pages)

### Task 7: agent-catalog page

**Files:**
- Create: `examples/src/pages/agent-catalog-page.ts`

**Component shape:**
- Tag: `<agent-catalog>`
- Props: `suppressDetail`, `selectedTemplateId`, `collection`, `groupBy`
- Events: `catalog:template:selected`, `catalog:template:deselected`
- Uses built-in `CATALOG_TEMPLATES` data — no external mock needed

- [ ] **Step 1: Write the gallery page**

```typescript
import { LitElement, html, css } from 'lit';
import { customElement } from 'lit/decorators.js';
import { examplePageStyles } from '../example-page-styles.js';
import { EventLogMixin } from '../event-log-mixin.js';
import '@casehubio/mosaic-agent-catalog';

@customElement('agency-example-agent-catalog')
export class AgentCatalogPage extends EventLogMixin(LitElement) {
  static override styles = [examplePageStyles, css`
    .catalog-container { max-width: 1000px; }
  `];

  override connectedCallback(): void {
    super.connectedCallback();
    this.addEventListener('catalog:template:selected', this._onSelected as EventListener);
  }

  override disconnectedCallback(): void {
    super.disconnectedCallback();
    this.removeEventListener('catalog:template:selected', this._onSelected as EventListener);
  }

  private _onSelected = (e: CustomEvent): void => {
    const t = e.detail.template;
    this._logEvent(`Selected: ${t.name ?? '(from scratch)'} — ${t.archetypeFamily ?? '—'}/${t.subArchetype ?? '—'}`);
  };

  override render() {
    return html`
      <h2>Agent Catalog</h2>
      <p>Template browser for creating new agents — grouped by archetype family or role, with personality profiles.</p>

      <h3>Default (grouped by family)</h3>
      <div class="demo-section catalog-container">
        <agent-catalog></agent-catalog>
      </div>

      <h3>Grouped by Role</h3>
      <div class="demo-section catalog-container">
        <agent-catalog groupBy="role"></agent-catalog>
      </div>

      <h3>Suppress Detail Panel</h3>
      <div class="demo-section catalog-container">
        <agent-catalog ?suppressDetail=${true}></agent-catalog>
      </div>

      ${this.renderEventLog()}
    `;
  }
}
```

- [ ] **Step 2: Wire into shell.ts and main.ts**

Add NAV entry under "Agent Config", add `renderPage()` case, add import in `main.ts`.

- [ ] **Step 3: Add workspace dep if missing**

Check `examples/package.json` — add `"@casehubio/mosaic-agent-catalog": "workspace:*"` if absent.

- [ ] **Step 4: Verify in dev server**

Run: `yarn --cwd examples dev` — navigate to agent-catalog page.

- [ ] **Step 5: Commit**

```bash
git add examples/src/pages/agent-catalog-page.ts examples/src/shell.ts examples/src/main.ts examples/package.json
git commit -m "feat(#348): add agent-catalog gallery page

Co-Authored-By: Claude Opus 4.6 (1M context) <noreply@anthropic.com>"
```

### Task 8: agent-personality-workbench, agent-profile, agent-profile-panel, agent-relationship-editor pages

Same pattern as Task 7. Each component gets its own page file. All use `FullAgentDescriptor` / `PersonalityProfile` types — build mock descriptor data inline.

**agent-personality-workbench:**
- Tag: `<agent-personality-workbench>`, Props: `initialDescriptor`
- Show: empty state, pre-populated with a sample descriptor

**agent-profile:**
- Tag: `<agent-profile>`, Props: `descriptor: FullAgentDescriptor`
- Show: a sample agent profile card

**agent-profile-panel:**
- Tag: `<agent-profile-panel>`, Props: `profile`, `archetype`, `locked`, `showConfirmButton`, etc.
- Show: editable panel with locked fields, confirm button, different archetype presets

**agent-relationship-editor:**
- Tag: `<agent-relationship-editor>`, Props: `agentId`, `relationships`, `roster`, `agents`
- Show: editor with sample agent roster and existing relationships

Create mock data inline in each page — these types are specific to agent config and not reused elsewhere.

- [ ] **Step 1: Create all 4 page files** following the pattern from Task 7
- [ ] **Step 2: Wire all 4 into shell.ts NAV (Agent Config category) and main.ts**
- [ ] **Step 3: Add workspace deps if missing**
- [ ] **Step 4: Verify all 4 render in dev server**
- [ ] **Step 5: Commit**

---

## Batch 3: Trust, Compliance & Routing (1 page)

### Task 9: routing-rationale page

**Files:**
- Create: `examples/src/pages/routing-rationale-page.ts`

**Component shape:**
- Tag: `<agency-routing-rationale>`
- Props: `data: RoutingRationaleData`, `scoreLabel`, `capabilityLabel`
- Events: `routing.candidate-selected`
- Types: `RoutingRationaleData`, `CandidateScore`, `RoutingPolicySummary`

- [ ] **Step 1: Create page with inline mock RoutingRationaleData**

Show: multiple candidates with scores, different routing policies (capability-weighted, load-balanced, trust-first).

- [ ] **Step 2: Wire into shell.ts (Trust & Compliance), main.ts, package.json**
- [ ] **Step 3: Verify in dev server**
- [ ] **Step 4: Commit**

---

## Batch 4: Case & Diagrams (3 pages)

### Task 10: case-flow-viewer, desired-state-graph, htn-diagram pages

**case-flow-viewer:**
- Tag: `<agency-case-flow-viewer>`, Props: `runtimeState: CaseRuntimeState`
- Mock: case graph with nodes in various states (pending, active, completed, failed)

**desired-state-graph:**
- Tag: `<agency-desired-state-graph>`, Props: `data: DesiredStateSnapshot`
- Mock: snapshot with nodes showing current vs desired state

**htn-diagram:**
- Tag: `<htn-diagram>`, inherits DiagramBaseMixin
- Mock: HTN task decomposition tree (uses graph-stencil-htn)

- [ ] **Step 1: Create all 3 page files**
- [ ] **Step 2: Wire into shell.ts (Case & Diagrams), main.ts, package.json**
- [ ] **Step 3: Verify in dev server**
- [ ] **Step 4: Commit**

---

## Batch 5: Evolution (2 pages)

### Task 11: evolution-config and evolution-workbench pages

**evolution-config** has 5 sub-components. Show each in a scenario:
- `<agency-deny-pattern-editor>` with sample deny patterns
- `<agency-evolution-inbox>` with sample inbox entries
- `<agency-watch-pattern-editor>` with sample watch patterns
- `<agency-gate-policy-editor>` with sample gate policy
- `<agency-evolution-streams>` with sample improvement streams

**evolution-workbench:**
- Tag: `<agency-evolution-workbench>`, uses `sample-data.ts` from the component itself
- Import `sampleState, sampleStreams, sampleInbox, sampleDenyPatterns, sampleWatchPatterns, sampleStages, sampleCategories, sampleGatePolicy` from `evolution-workbench/src/sample-data.ts`

- [ ] **Step 1: Create evolution-config-page.ts with 5 sub-component scenarios**
- [ ] **Step 2: Create evolution-workbench-page.ts using existing sample-data.ts**
- [ ] **Step 3: Wire into shell.ts (Evolution), main.ts, package.json**
- [ ] **Step 4: Verify in dev server**
- [ ] **Step 5: Commit**

---

## Batch 6: Infra & Ops (7 pages)

### Task 12: service-card, cluster-panel, reconciliation-status pages

**service-card:**
- Tag: `<agency-service-card>`, Props: `data: ServiceCardData`
- Mock: service with deployment status across clusters, health indicators

**cluster-panel:**
- Tag: `<agency-cluster-panel>`, Props: `data: ClusterInfo[]`
- Mock: 3 clusters (healthy, degraded, offline)

**reconciliation-status:**
- Tag: `<agency-reconciliation-status>`, Props: `data: ReconciliationSnapshot`
- Mock: snapshot with nodes in various reconciliation states

- [ ] **Step 1-5: Create, wire, verify, commit** (same pattern)

### Task 13: dimension-dashboard, topology-viewer, project-dashboard, completeness-matrix pages

**dimension-dashboard:**
- Tag: `<agency-dimension-dashboard>`, Props: `data: DimensionDashboardData`
- Mock: dimensions with varying severity levels

**topology-viewer:**
- Tag: `<agency-topology-viewer>`, Props: `data: TopologySnapshot`
- Mock: topology with nodes and edges, situations

**project-dashboard:**
- Tag: `<agency-project-dashboard>`, Props: `data: ProjectDashboardData`
- Mock: layer summaries with health scores and metrics

**completeness-matrix:**
- Tag: `<agency-completeness-matrix>`, Props: `data: CompletenessMatrixData`
- Mock: layers with completion signals in various states

- [ ] **Step 1-5: Create, wire, verify, commit**

---

## Batch 7: Remaining Components (5 pages)

### Task 14: event-trail, narrative-timeline, session-detail, login-page, connection-manager pages

**event-trail:**
- Tag: `<pages-event-trail>` (re-export from pages-ui-components)
- Mock: array of event objects with column defs

**narrative-timeline:**
- Tag: `<agency-narrative-timeline>`, Props: steps/explanation via DataSource
- Mock: step decision summaries with signal digests

**session-detail:**
- Tag: `<agency-session-detail>`, Props: `sessionId`, `endpoint`
- Mock: session data via mockFetch

**login-page:**
- Tag: `<mosaic-login-page>`, Props: `providers`, `passkeyEnabled`
- Show: various provider combinations, passkey enabled/disabled

**connection-manager:**
- Tag: `<mosaic-connection-management>`, Props: `connections`, `credentials`
- Mock: sample service connections and WebAuthn credentials

- [ ] **Step 1-5: Create, wire, verify, commit**

---

## Batch 8: Final Verification

### Task 15: Full gallery verification and issue update

- [ ] **Step 1: Run `yarn build` to verify all pages compile**

Run: `yarn build`
Expected: PASS

- [ ] **Step 2: Run `yarn test` to verify existing tests still pass**

Run: `yarn test`
Expected: PASS

- [ ] **Step 3: Verify dev server with complete gallery**

Run: `yarn --cwd examples dev` — click through every category and page.

- [ ] **Step 4: Update consumer guide if needed**

If new domain categories or gallery features were added, update `docs/guides/consumer-guide.md`.

- [ ] **Step 5: Final commit**

```bash
git add .
git commit -m "feat(#348): complete showcase gallery — all components represented

Co-Authored-By: Claude Opus 4.6 (1M context) <noreply@anthropic.com>"
```

---

## References

- [examples/src/shell.ts] — gallery shell with NAV, routing, theme
- [examples/src/main.ts] — page module imports and bootstrap
- [examples/vite.config.ts] — alias resolution for workspace packages
- [examples/mock-data/] — shared mock data files
- [CLAUDE.md] — domain group definitions
- [/tmp/gallery-audit.md] — gallery duplication audit
- [/tmp/component-shapes.md] — component data shapes catalog
- [GitHub #348] — focal issue

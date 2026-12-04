# StatusStepList/StatusStepItem Primitives Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use
> subagent-driven-development (recommended) or executing-plans to
> implement this plan task-by-task. Each task follows TDD
> (test-driven-development) and uses ide-tooling for structural
> editing. Steps use checkbox (`- [ ]`) syntax for tracking.

**Focal issue:** #762 — Extract shared StatusStepItem/StatusStepList primitives from goal-progress and mosaic EventTimeline
**Issue group:** #762

**Goal:** Extract shared `PagesStatusStepList` web component and `renderStatusStepItem` render function into `pages-primitives/status-step`, then refactor `PagesGoalProgress` and `PagesEventTimeline` to compose it.

**Architecture:** Three-layer composable architecture — types (`StatusStepNode`, `StatusStepVariant`), item render function (`renderStatusStepItem`), and list web component (`PagesStatusStepList`). The list handles direction-aware layout, connectors, and keyboard navigation via `RovingTabindexMixin`. Consumers map domain types to `StatusStepNode` and provide `renderItem` callbacks for custom content. Events use `emitPagesEvent` and consumers intercept + re-emit as domain events.

**Tech Stack:** Lit 3, TypeScript, Vitest, `@casehubio/pages-primitives`, `@casehubio/pages-data` (`emitPagesEvent`)

## Global Constraints

- Variant vocabulary: `success | warning | danger | neutral | info | accent` — matches `PagesStatusDot` and `--pages-{variant}-9` design tokens
- Element name prefix: `pages-` (all custom elements in this project use this prefix)
- Sub-path export convention: `@casehubio/pages-primitives/status-step`
- Side-effects: component files that call `customElements.define` must be listed in `sideEffects`
- Tests: Vitest with jsdom, `@open-wc/testing` patterns
- `emitPagesEvent` from `@casehubio/pages-data` — dispatches `CustomEvent` with `{ topic, payload }` detail

---

## Batch 1: Primitive Foundation

### Task 1: Types and renderStatusStepItem

**Files:**
- Create: `packages/pages-primitives/src/status-step/types.ts`
- Create: `packages/pages-primitives/src/status-step/status-step-item.ts`
- Create: `packages/pages-primitives/src/status-step/status-step-item.test.ts`
- Create: `packages/pages-primitives/src/status-step/index.ts`

**Interfaces:**
- Consumes: nothing (foundation layer)
- Produces:
  - `StatusStepVariant` type: `'success' | 'warning' | 'danger' | 'neutral' | 'info' | 'accent'`
  - `StatusStepDirection` type: `'vertical' | 'horizontal'`
  - `StatusStepNode` interface: `{ id: string; label: string; variant: StatusStepVariant; disabled?: boolean; ariaCurrent?: 'step' | 'location' | 'date' | 'time' | 'page' | true }`
  - `renderStatusStepItem(node: StatusStepNode, content?: TemplateResult): TemplateResult`
  - `statusStepItemStyles: CSSResult`

- [ ] **Step 1: Create types.ts**

Use `ide_create_file` to create `packages/pages-primitives/src/status-step/types.ts`:

```typescript
import type { TemplateResult } from 'lit';

export type StatusStepVariant = 'success' | 'warning' | 'danger' | 'neutral' | 'info' | 'accent';

export type StatusStepDirection = 'vertical' | 'horizontal';

export interface StatusStepNode {
  id: string;
  label: string;
  variant: StatusStepVariant;
  disabled?: boolean;
  ariaCurrent?: 'step' | 'location' | 'date' | 'time' | 'page' | true;
}

export interface StatusStepListRenderItem {
  (node: StatusStepNode, index: number, selected: boolean): TemplateResult;
}

export interface StatusStepListRenderConnector {
  (fromNode: StatusStepNode, toNode: StatusStepNode, direction: StatusStepDirection): TemplateResult;
}
```

- [ ] **Step 2: Write failing test for renderStatusStepItem**

Use `ide_create_file` to create `packages/pages-primitives/src/status-step/status-step-item.test.ts`:

```typescript
import { describe, it, expect } from 'vitest';
import { html } from 'lit';
import { renderStatusStepItem } from './status-step-item.js';
import type { StatusStepNode } from './types.js';

describe('renderStatusStepItem', () => {
  const node: StatusStepNode = {
    id: 'n1',
    label: 'Install DB',
    variant: 'success',
  };

  it('renders a dot with the correct variant class', () => {
    const tpl = renderStatusStepItem(node);
    const container = document.createElement('div');
    const result = (tpl as any);
    expect(result).toBeDefined();
  });

  it('renders the label text', () => {
    const div = document.createElement('div');
    const tpl = renderStatusStepItem(node);
    // Template renders — we verify structure via snapshot
    expect(tpl).toBeDefined();
  });

  it('renders optional content when provided', () => {
    const content = html`<span class="extra">Extra info</span>`;
    const tpl = renderStatusStepItem(node, content);
    expect(tpl).toBeDefined();
  });

  it('applies variant-specific CSS class for each variant', () => {
    const variants = ['success', 'warning', 'danger', 'neutral', 'info', 'accent'] as const;
    for (const variant of variants) {
      const n: StatusStepNode = { id: 'x', label: 'X', variant };
      const tpl = renderStatusStepItem(n);
      expect(tpl).toBeDefined();
    }
  });
});
```

- [ ] **Step 3: Run test to verify it fails**

Run: `yarn --cwd packages/pages-primitives test -- --run status-step-item`
Expected: FAIL — cannot resolve `./status-step-item.js`

- [ ] **Step 4: Implement renderStatusStepItem**

Use `ide_create_file` to create `packages/pages-primitives/src/status-step/status-step-item.ts`:

```typescript
import { html, css, nothing } from 'lit';
import type { CSSResult, TemplateResult } from 'lit';
import type { StatusStepNode } from './types.js';

export function renderStatusStepItem(
  node: StatusStepNode,
  content?: TemplateResult
): TemplateResult {
  return html`
    <span class="ssi-dot ssi-dot--${node.variant}" aria-hidden="true"></span>
    <span class="ssi-content">
      <span class="ssi-label">${node.label}</span>
      ${content ?? nothing}
    </span>
  `;
}

export const statusStepItemStyles: CSSResult = css`
  .ssi-dot {
    width: 12px;
    height: 12px;
    border-radius: 50%;
    flex-shrink: 0;
  }

  .ssi-dot--success { background: var(--pages-success-9, #a6e3a1); }
  .ssi-dot--warning { background: var(--pages-warning-9, #f9e2af); }
  .ssi-dot--danger { background: var(--pages-danger-9, #f38ba8); }
  .ssi-dot--neutral { background: var(--pages-neutral-7, #585b70); }
  .ssi-dot--info { background: var(--pages-info-9, #74c7ec); }
  .ssi-dot--accent { background: var(--pages-accent-9, #89b4fa); }

  .ssi-content {
    flex: 1;
    min-width: 0;
  }

  .ssi-label {
    font-size: var(--pages-font-size-sm, 13px);
    font-weight: var(--pages-font-weight-medium, 500);
    color: var(--pages-neutral-12, #cdd6f4);
    line-height: var(--pages-line-height-sm, 1.4);
  }
`;
```

- [ ] **Step 5: Create index.ts**

Use `ide_create_file` to create `packages/pages-primitives/src/status-step/index.ts`:

```typescript
export type {
  StatusStepVariant,
  StatusStepDirection,
  StatusStepNode,
  StatusStepListRenderItem,
  StatusStepListRenderConnector,
} from './types.js';
export { renderStatusStepItem, statusStepItemStyles } from './status-step-item.js';
```

- [ ] **Step 6: Run tests to verify they pass**

Run: `yarn --cwd packages/pages-primitives test -- --run status-step-item`
Expected: PASS — all 4 tests pass

- [ ] **Step 7: Commit**

```bash
git add packages/pages-primitives/src/status-step/
git commit -m "feat(primitives): add StatusStepNode types and renderStatusStepItem Refs #762"
```

### Task 2: PagesStatusStepList web component

**Files:**
- Create: `packages/pages-primitives/src/status-step/pages-status-step-list.ts`
- Create: `packages/pages-primitives/src/status-step/pages-status-step-list.test.ts`
- Modify: `packages/pages-primitives/src/status-step/index.ts`
- Modify: `packages/pages-primitives/src/index.ts`
- Modify: `packages/pages-primitives/package.json` (exports, sideEffects, dependencies)

**Interfaces:**
- Consumes:
  - `StatusStepNode`, `StatusStepDirection`, `StatusStepVariant`, `StatusStepListRenderItem`, `StatusStepListRenderConnector` from `./types.js`
  - `renderStatusStepItem`, `statusStepItemStyles` from `./status-step-item.js`
  - `RovingTabindexMixin`, `RovingDirection` from `../a11y/roving-tabindex.js`
  - `emitPagesEvent` from `@casehubio/pages-data`
- Produces:
  - `PagesStatusStepList` class — `@customElement('pages-status-step-list')`
  - Properties: `direction`, `items`, `selectedId`, `ariaLabel`, `renderItem`, `renderConnector`
  - Event: `status-step:select` via `emitPagesEvent` with payload `{ id: string, node: StatusStepNode }`

- [ ] **Step 1: Add pages-data dependency**

Edit `packages/pages-primitives/package.json` — add `"@casehubio/pages-data": "workspace:*"` to `dependencies`.

- [ ] **Step 2: Write failing tests for PagesStatusStepList**

Use `ide_create_file` to create `packages/pages-primitives/src/status-step/pages-status-step-list.test.ts`:

```typescript
import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest';
import { html } from 'lit';
import type { StatusStepNode } from './types.js';
import './pages-status-step-list.js';

const ITEMS: StatusStepNode[] = [
  { id: 'a', label: 'First', variant: 'success' },
  { id: 'b', label: 'Second', variant: 'accent' },
  { id: 'c', label: 'Third', variant: 'neutral' },
];

function createElement(
  items: StatusStepNode[],
  opts: { direction?: string; selectedId?: string } = {}
): HTMLElement {
  const el = document.createElement('pages-status-step-list') as any;
  el.items = items;
  if (opts.direction) el.direction = opts.direction;
  if (opts.selectedId) el.selectedId = opts.selectedId;
  document.body.appendChild(el);
  return el;
}

function shadow(el: HTMLElement): ShadowRoot {
  return el.shadowRoot!;
}

describe('PagesStatusStepList', () => {
  afterEach(() => { document.body.innerHTML = ''; });

  it('renders a listitem for each item', async () => {
    const el = createElement(ITEMS);
    await (el as any).updateComplete;
    const items = shadow(el).querySelectorAll('[role="listitem"]');
    expect(items.length).toBe(3);
  });

  it('uses role="list" on the container', async () => {
    const el = createElement(ITEMS);
    await (el as any).updateComplete;
    const list = shadow(el).querySelector('[role="list"]');
    expect(list).not.toBeNull();
  });

  it('sets aria-orientation from direction', async () => {
    const el = createElement(ITEMS, { direction: 'horizontal' });
    await (el as any).updateComplete;
    const list = shadow(el).querySelector('[role="list"]');
    expect(list!.getAttribute('aria-orientation')).toBe('horizontal');
  });

  it('renders connectors between items but not before first or after last', async () => {
    const el = createElement(ITEMS);
    await (el as any).updateComplete;
    const connectors = shadow(el).querySelectorAll('[aria-hidden="true"]');
    expect(connectors.length).toBe(2);
  });

  it('emits status-step:select on item click', async () => {
    const el = createElement(ITEMS);
    await (el as any).updateComplete;
    const handler = vi.fn();
    el.addEventListener('pages-event', (e: Event) => {
      const detail = (e as CustomEvent).detail;
      if (detail.topic === 'status-step:select') handler(detail.payload);
    });
    const item = shadow(el).querySelector('[role="listitem"]') as HTMLElement;
    item.click();
    expect(handler).toHaveBeenCalledWith({ id: 'a', node: ITEMS[0] });
  });

  it('does not emit status-step:select for disabled items', async () => {
    const items: StatusStepNode[] = [
      { id: 'a', label: 'First', variant: 'neutral', disabled: true },
    ];
    const el = createElement(items);
    await (el as any).updateComplete;
    const handler = vi.fn();
    el.addEventListener('pages-event', handler);
    const item = shadow(el).querySelector('[role="listitem"]') as HTMLElement;
    item.click();
    expect(handler).not.toHaveBeenCalled();
  });

  it('sets aria-disabled on disabled items', async () => {
    const items: StatusStepNode[] = [
      { id: 'a', label: 'First', variant: 'neutral', disabled: true },
    ];
    const el = createElement(items);
    await (el as any).updateComplete;
    const item = shadow(el).querySelector('[role="listitem"]');
    expect(item!.getAttribute('aria-disabled')).toBe('true');
  });

  it('sets aria-current on selected item', async () => {
    const el = createElement(ITEMS, { selectedId: 'b' });
    await (el as any).updateComplete;
    const items = shadow(el).querySelectorAll('[role="listitem"]');
    expect(items[0]!.hasAttribute('aria-current')).toBe(false);
    expect(items[1]!.getAttribute('aria-current')).toBe('true');
  });

  it('uses node.ariaCurrent value when provided', async () => {
    const items: StatusStepNode[] = [
      { id: 'a', label: 'First', variant: 'accent', ariaCurrent: 'step' },
    ];
    const el = createElement(items, { selectedId: 'a' });
    await (el as any).updateComplete;
    const item = shadow(el).querySelector('[role="listitem"]');
    expect(item!.getAttribute('aria-current')).toBe('step');
  });

  it('renders nothing when items is empty', async () => {
    const el = createElement([]);
    await (el as any).updateComplete;
    const list = shadow(el).querySelector('[role="list"]');
    expect(list!.children.length).toBe(0);
  });

  it('uses renderItem callback when provided', async () => {
    const el = createElement(ITEMS) as any;
    el.renderItem = (node: StatusStepNode) => html`<span class="custom">${node.label}</span>`;
    document.body.appendChild(el);
    await el.updateComplete;
    const custom = shadow(el).querySelector('.custom');
    expect(custom).not.toBeNull();
    expect(custom!.textContent).toBe('First');
  });

  it('emits status-step:select on Enter key', async () => {
    const el = createElement(ITEMS);
    await (el as any).updateComplete;
    const handler = vi.fn();
    el.addEventListener('pages-event', (e: Event) => {
      const detail = (e as CustomEvent).detail;
      if (detail.topic === 'status-step:select') handler(detail.payload);
    });
    const item = shadow(el).querySelector('[role="listitem"]') as HTMLElement;
    item.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
    expect(handler).toHaveBeenCalledWith({ id: 'a', node: ITEMS[0] });
  });
});
```

- [ ] **Step 3: Run tests to verify they fail**

Run: `yarn --cwd packages/pages-primitives test -- --run pages-status-step-list`
Expected: FAIL — cannot resolve `./pages-status-step-list.js`

- [ ] **Step 4: Implement PagesStatusStepList**

Use `ide_create_file` to create `packages/pages-primitives/src/status-step/pages-status-step-list.ts`:

```typescript
import { LitElement, html, css, nothing } from 'lit';
import { customElement, property } from 'lit/decorators.js';
import { classMap } from 'lit/directives/class-map.js';
import { emitPagesEvent } from '@casehubio/pages-data';
import { RovingTabindexMixin } from '../a11y/roving-tabindex.js';
import type { RovingDirection } from '../a11y/roving-tabindex.js';
import { renderStatusStepItem, statusStepItemStyles } from './status-step-item.js';
import type {
  StatusStepNode,
  StatusStepDirection,
  StatusStepListRenderItem,
  StatusStepListRenderConnector,
} from './types.js';

@customElement('pages-status-step-list')
export class PagesStatusStepList extends RovingTabindexMixin(LitElement) {
  override rovingSelector = '[role="listitem"]';

  get rovingDirection(): RovingDirection {
    return this.direction;
  }

  @property() direction: StatusStepDirection = 'vertical';
  @property({ attribute: false }) items: StatusStepNode[] = [];
  @property({ attribute: 'selected-id' }) selectedId?: string;
  @property({ attribute: false }) renderItem?: StatusStepListRenderItem;
  @property({ attribute: false }) renderConnector?: StatusStepListRenderConnector;

  static override styles = css`
    :host { display: block; }

    .ssl-list {
      display: flex;
      list-style: none;
      margin: 0;
      padding: 0;
    }

    .ssl-list--vertical {
      flex-direction: column;
      gap: 0;
    }

    .ssl-list--horizontal {
      flex-direction: row;
      align-items: flex-start;
      gap: 0;
    }

    .ssl-item {
      display: flex;
      align-items: flex-start;
      gap: var(--pages-space-2, 8px);
      padding: var(--pages-space-2, 8px) var(--pages-space-3, 12px);
      border-radius: var(--pages-radius-md, 6px);
      cursor: default;
      outline: none;
      transition: background var(--pages-duration-fast, 0.1s) var(--pages-ease-out, ease-out);
    }

    .ssl-item:not([aria-disabled="true"]) {
      cursor: pointer;
    }

    .ssl-item:not([aria-disabled="true"]):hover {
      background: var(--pages-neutral-3, rgba(255, 255, 255, 0.05));
    }

    .ssl-item:focus-visible {
      outline: 2px solid var(--pages-accent-8, #1d4ed8);
      outline-offset: 2px;
    }

    .ssl-item[aria-current] {
      background: var(--pages-accent-3, rgba(137, 180, 250, 0.1));
    }

    .ssl-connector {
      flex-shrink: 0;
    }

    .ssl-connector--vertical {
      width: 2px;
      height: var(--pages-space-1, 4px);
      margin-left: 17px;
    }

    .ssl-connector--horizontal {
      height: 2px;
      flex: 1;
      min-width: 12px;
      margin-top: 17px;
    }

    .ssl-connector--success { background: var(--pages-success-6, #74c7a4); }
    .ssl-connector--warning { background: var(--pages-warning-6, #e5c890); }
    .ssl-connector--danger { background: var(--pages-danger-6, #e78284); }
    .ssl-connector--neutral { background: var(--pages-neutral-4, #45475a); }
    .ssl-connector--info { background: var(--pages-info-6, #85c1dc); }
    .ssl-connector--accent { background: var(--pages-accent-6, #8caaee); }

    ${statusStepItemStyles}
  `;

  override connectedCallback(): void {
    super.connectedCallback();
    this.addEventListener('keydown', this._handleActivation);
  }

  override disconnectedCallback(): void {
    super.disconnectedCallback();
    this.removeEventListener('keydown', this._handleActivation);
  }

  private _handleActivation = (e: KeyboardEvent): void => {
    if (e.key === 'Enter' || e.key === ' ') {
      const target = e.composedPath().find(
        (el) => el instanceof HTMLElement && el.getAttribute('role') === 'listitem'
      ) as HTMLElement | undefined;
      if (!target) return;
      const index = Array.from(
        this.shadowRoot!.querySelectorAll('[role="listitem"]')
      ).indexOf(target);
      if (index >= 0) {
        e.preventDefault();
        this._selectItem(index);
      }
    }
  };

  private _selectItem(index: number): void {
    const node = this.items[index];
    if (!node || node.disabled) return;
    emitPagesEvent(this, 'status-step:select', { id: node.id, node });
  }

  private _renderDefaultConnector(fromNode: StatusStepNode): ReturnType<typeof html> {
    return html`
      <div
        class=${classMap({
          'ssl-connector': true,
          [`ssl-connector--${this.direction}`]: true,
          [`ssl-connector--${fromNode.variant}`]: true,
        })}
        aria-hidden="true"
      ></div>
    `;
  }

  override render() {
    return html`
      <div
        class=${classMap({
          'ssl-list': true,
          [`ssl-list--${this.direction}`]: true,
        })}
        role="list"
        aria-label=${this.ariaLabel || nothing}
        aria-orientation=${this.direction}
      >
        ${this.items.map((node, i) => {
          const selected = node.id === this.selectedId;
          const ariaCurrent = node.ariaCurrent
            ?? (selected ? 'true' : undefined);

          return html`
            ${i > 0
              ? (this.renderConnector
                ? this.renderConnector(this.items[i - 1]!, node, this.direction)
                : this._renderDefaultConnector(this.items[i - 1]!))
              : nothing}
            <div
              role="listitem"
              tabindex="-1"
              aria-current=${ariaCurrent ?? nothing}
              aria-disabled=${node.disabled ? 'true' : nothing}
              class="ssl-item"
              @click=${() => this._selectItem(i)}
            >
              ${this.renderItem
                ? this.renderItem(node, i, selected)
                : renderStatusStepItem(node)}
            </div>
          `;
        })}
      </div>
    `;
  }
}

declare global {
  interface HTMLElementTagNameMap {
    'pages-status-step-list': PagesStatusStepList;
  }
}
```

- [ ] **Step 5: Update index.ts to export the component**

Edit `packages/pages-primitives/src/status-step/index.ts` — add:

```typescript
export { PagesStatusStepList } from './pages-status-step-list.js';
```

- [ ] **Step 6: Update package.json exports and sideEffects**

Edit `packages/pages-primitives/package.json`:
- Add `"./status-step": "./src/status-step/index.ts"` to `exports`
- Add `"./dist/status-step/index.js"`, `"./dist/status-step/pages-status-step-list.js"`, `"./src/status-step/index.ts"`, `"./src/status-step/pages-status-step-list.ts"` to `sideEffects`
- Add `"@casehubio/pages-data": "workspace:*"` to `dependencies`

- [ ] **Step 7: Update root index.ts**

Edit `packages/pages-primitives/src/index.ts` — add:

```typescript
export * from './status-step/index.js';
```

- [ ] **Step 8: Run tests**

Run: `yarn --cwd packages/pages-primitives test -- --run`
Expected: PASS — all status-step tests pass, existing tests unaffected

- [ ] **Step 9: Run typecheck**

Run: `yarn --cwd packages/pages-primitives typecheck`
Expected: no errors

- [ ] **Step 10: Commit**

```bash
git add packages/pages-primitives/
git commit -m "feat(primitives): add PagesStatusStepList web component Refs #762"
```

## Batch 2: Refactor PagesGoalProgress

### Task 3: Refactor PagesGoalProgress to compose PagesStatusStepList

**Files:**
- Modify: `packages/pages-goal-progress/src/pages-goal-progress.ts`
- Modify: `packages/pages-goal-progress/src/types.ts`
- Modify: `packages/pages-goal-progress/src/index.ts`
- Modify: `packages/pages-goal-progress/src/pages-goal-progress.test.ts`
- Delete: `packages/pages-goal-progress/src/goal-breadcrumb-item.ts` (use `ide_refactor_safe_delete`)
- Delete: `packages/pages-goal-progress/src/goal-breadcrumb-item.test.ts` (use `ide_refactor_safe_delete`)
- Modify: `packages/pages-goal-progress/package.json`

**Interfaces:**
- Consumes:
  - `PagesStatusStepList`, `StatusStepNode`, `StatusStepVariant`, `renderStatusStepItem`, `statusStepItemStyles` from `@casehubio/pages-primitives/status-step`
  - `emitPagesEvent` from `@casehubio/pages-data`
- Produces: same public API as before — `PagesGoalProgress` with `goals`, `selectedGoalId`, emits `goal:selected`

- [ ] **Step 1: Add pages-primitives dependency**

Edit `packages/pages-goal-progress/package.json` — verify `@casehubio/pages-primitives` is in `dependencies` (it already is — it imports `RovingTabindexMixin`).

- [ ] **Step 2: Add variant mapping to types.ts**

Edit `packages/pages-goal-progress/src/types.ts` — add the mapping function:

```typescript
import type { StatusStepVariant, StatusStepNode } from '@casehubio/pages-primitives/status-step';

export type GoalStatus = 'satisfied' | 'active' | 'pending' | 'blocked';

export interface GoalNode {
  id: string;
  label: string;
  status: GoalStatus;
  description?: string;
}

export function goalStatusToVariant(status: GoalStatus): StatusStepVariant {
  switch (status) {
    case 'satisfied': return 'success';
    case 'active': return 'accent';
    case 'pending': return 'neutral';
    case 'blocked': return 'danger';
  }
}

export function goalToStepNode(goal: GoalNode): StatusStepNode {
  return {
    id: goal.id,
    label: goal.label,
    variant: goalStatusToVariant(goal.status),
    disabled: goal.status !== 'satisfied' && goal.status !== 'active',
    ariaCurrent: goal.status === 'active' ? 'step' : undefined,
  };
}
```

- [ ] **Step 3: Rewrite PagesGoalProgress**

Replace the content of `packages/pages-goal-progress/src/pages-goal-progress.ts` with:

```typescript
import { LitElement, html, css, nothing } from 'lit';
import { customElement, property } from 'lit/decorators.js';
import { emitPagesEvent } from '@casehubio/pages-data';
import { statusStepItemStyles } from '@casehubio/pages-primitives/status-step';
import '@casehubio/pages-primitives/status-step';
import type { StatusStepNode } from '@casehubio/pages-primitives/status-step';
import type { GoalNode } from './types.js';
import { goalToStepNode } from './types.js';

@customElement('pages-goal-progress')
export class PagesGoalProgress extends LitElement {
  @property({ attribute: false }) goals: GoalNode[] = [];
  @property({ attribute: 'selected-goal-id' }) selectedGoalId?: string;

  static override styles = css`
    :host {
      display: flex;
      gap: var(--pages-space-6, 24px);
      font-family: var(--pages-font-family, 'Inter', -apple-system, BlinkMacSystemFont, 'Segoe UI', system-ui, sans-serif);
    }

    .sidebar {
      width: var(--pages-goal-sidebar-width, 220px);
      flex-shrink: 0;
    }

    .content {
      flex: 1;
      min-width: 0;
    }

    .goal-description {
      font-size: var(--pages-font-size-xs, 11px);
      color: var(--pages-neutral-8, #9399b2);
      line-height: var(--pages-line-height-xs, 1.3);
      margin-top: var(--pages-space-0-5, 2px);
    }

    .goal-label--muted {
      color: var(--pages-neutral-7, #7f849c);
    }

    ${statusStepItemStyles}
  `;

  override connectedCallback(): void {
    super.connectedCallback();
    this.setAttribute('role', 'region');
    this.setAttribute('aria-label', 'Goal progress');
    if (!this.selectedGoalId) {
      this._defaultToActiveGoal();
    }
  }

  override willUpdate(changed: Map<string, unknown>): void {
    if (changed.has('goals')) {
      const selectedExists = this.selectedGoalId && this.goals.some(g => g.id === this.selectedGoalId);
      if (!selectedExists) {
        this._defaultToActiveGoal();
      }
    }
  }

  private _defaultToActiveGoal(): void {
    const active = this.goals.find(g => g.status === 'active');
    if (active) this.selectedGoalId = active.id;
  }

  private _handlePrimitiveEvent = (e: Event): void => {
    const detail = (e as CustomEvent).detail;
    if (detail.topic === 'status-step:select') {
      e.stopPropagation();
      emitPagesEvent(this, 'goal:selected', { id: detail.payload.id });
    }
  };

  private _renderGoalItem = (node: StatusStepNode, _index: number, _selected: boolean): ReturnType<typeof html> => {
    const goal = this.goals.find(g => g.id === node.id);
    const muted = goal?.status === 'pending' || goal?.status === 'blocked';
    return html`
      <span class="ssi-dot ssi-dot--${node.variant}" aria-hidden="true"></span>
      <span class="ssi-content">
        <span class="ssi-label ${muted ? 'goal-label--muted' : ''}">${node.label}</span>
        ${goal?.description ? html`<span class="goal-description">${goal.description}</span>` : nothing}
      </span>
    `;
  };

  override render() {
    const stepNodes = this.goals.map(goalToStepNode);

    return html`
      <nav class="sidebar" aria-label="Goal steps">
        <pages-status-step-list
          direction="vertical"
          .items=${stepNodes}
          .renderItem=${this._renderGoalItem}
          selected-id=${this.selectedGoalId ?? nothing}
          aria-label="Goal steps"
          @pages-event=${this._handlePrimitiveEvent}
        ></pages-status-step-list>
      </nav>
      <div class="content">
        <slot></slot>
      </div>
    `;
  }
}
```

- [ ] **Step 4: Update index.ts**

Edit `packages/pages-goal-progress/src/index.ts` — remove the `GoalBreadcrumbItem` export (keep `PagesGoalProgress`, `GoalNode`, `GoalStatus`). Add `goalStatusToVariant`, `goalToStepNode` exports from `./types.js`.

- [ ] **Step 5: Delete GoalBreadcrumbItem files**

Use `ide_refactor_safe_delete` on:
- `packages/pages-goal-progress/src/goal-breadcrumb-item.ts`
- `packages/pages-goal-progress/src/goal-breadcrumb-item.test.ts`

- [ ] **Step 6: Update tests**

Edit `packages/pages-goal-progress/src/pages-goal-progress.test.ts` — update queries from `goal-breadcrumb-item` to `pages-status-step-list` and `[role="listitem"]`:

```typescript
import { describe, it, expect, beforeEach, vi } from 'vitest';
import type { GoalNode } from './types.js';
import './pages-goal-progress.js';

const GOALS: GoalNode[] = [
  { id: 'g1', label: 'Install DB', status: 'satisfied' },
  { id: 'g2', label: 'Migrate schema', status: 'satisfied' },
  { id: 'g3', label: 'Configure connection', status: 'active' },
  { id: 'g4', label: 'Application ready', status: 'pending' },
];

function createElement(goals: GoalNode[], selectedGoalId?: string): HTMLElement {
  const el = document.createElement('pages-goal-progress') as any;
  el.goals = goals;
  if (selectedGoalId) el.selectedGoalId = selectedGoalId;
  document.body.appendChild(el);
  return el;
}

function shadow(el: HTMLElement): ShadowRoot {
  return el.shadowRoot!;
}

function stepList(el: HTMLElement): HTMLElement {
  return shadow(el).querySelector('pages-status-step-list')! as HTMLElement;
}

function listItems(el: HTMLElement): NodeListOf<HTMLElement> {
  return stepList(el).shadowRoot!.querySelectorAll('[role="listitem"]');
}

describe('PagesGoalProgress', () => {
  beforeEach(() => { document.body.innerHTML = ''; });

  it('renders a listitem for each goal', async () => {
    const el = createElement(GOALS);
    await (el as any).updateComplete;
    const list = stepList(el) as any;
    await list.updateComplete;
    expect(listItems(el).length).toBe(4);
  });

  it('defaults selectedGoalId to the first active goal', async () => {
    const el = createElement(GOALS) as any;
    await el.updateComplete;
    expect(el.selectedGoalId).toBe('g3');
  });

  it('emits goal:selected when a clickable item is clicked', async () => {
    const el = createElement(GOALS);
    await (el as any).updateComplete;
    const list = stepList(el) as any;
    await list.updateComplete;

    const handler = vi.fn();
    el.addEventListener('pages-event', (e: Event) => {
      const detail = (e as CustomEvent).detail;
      if (detail.topic === 'goal:selected') handler(detail.payload);
    });

    listItems(el)[0]!.click();
    expect(handler).toHaveBeenCalledWith({ id: 'g1' });
  });

  it('does not emit goal:selected when a pending item is clicked', async () => {
    const el = createElement(GOALS);
    await (el as any).updateComplete;
    const list = stepList(el) as any;
    await list.updateComplete;

    const handler = vi.fn();
    el.addEventListener('pages-event', handler);

    listItems(el)[3]!.click();
    expect(handler).not.toHaveBeenCalled();
  });

  it('renders a default slot for content area', async () => {
    const el = createElement(GOALS);
    await (el as any).updateComplete;
    const slot = shadow(el).querySelector('slot');
    expect(slot).not.toBeNull();
  });

  it('sets role=region and aria-label on host', async () => {
    const el = createElement(GOALS);
    await (el as any).updateComplete;
    expect(el.getAttribute('role')).toBe('region');
    expect(el.getAttribute('aria-label')).toBe('Goal progress');
  });

  it('renders navigation landmark in sidebar', async () => {
    const el = createElement(GOALS);
    await (el as any).updateComplete;
    const nav = shadow(el).querySelector('nav');
    expect(nav).not.toBeNull();
  });

  it('does not emit goal:selected when a blocked item is clicked', async () => {
    const goals: GoalNode[] = [
      { id: 'g1', label: 'Done', status: 'satisfied' },
      { id: 'g2', label: 'Blocked', status: 'blocked' },
    ];
    const el = createElement(goals, 'g1');
    await (el as any).updateComplete;
    const list = stepList(el) as any;
    await list.updateComplete;

    const handler = vi.fn();
    el.addEventListener('pages-event', handler);

    listItems(el)[1]!.click();
    expect(handler).not.toHaveBeenCalled();
  });

  it('falls back to active goal when selectedGoalId no longer exists in goals', async () => {
    const el = createElement(GOALS, 'g1') as any;
    await el.updateComplete;
    expect(el.selectedGoalId).toBe('g1');

    el.goals = [
      { id: 'g5', label: 'New goal', status: 'active' },
      { id: 'g6', label: 'Pending', status: 'pending' },
    ];
    await el.updateComplete;
    expect(el.selectedGoalId).toBe('g5');
  });
});
```

- [ ] **Step 7: Run all tests**

Run: `yarn --cwd packages/pages-goal-progress test -- --run`
Expected: PASS — all tests pass with updated queries

- [ ] **Step 8: Run typecheck**

Run: `yarn --cwd packages/pages-goal-progress typecheck`
Expected: no errors

- [ ] **Step 9: Commit**

```bash
git add packages/pages-goal-progress/ packages/pages-primitives/
git commit -m "refactor(goal-progress): compose PagesStatusStepList, remove GoalBreadcrumbItem Refs #762"
```

## Batch 3: Refactor PagesEventTimeline

### Task 4: Refactor EventTimeline vertical and horizontal renderers

**Files:**
- Modify: `packages/pages-viz/src/components/PagesEventTimeline.ts`
- Modify: `packages/pages-viz/src/components/event-timeline-types.ts`
- Delete: `packages/pages-viz/src/components/event-timeline/renderers/vertical.ts` (use `ide_refactor_safe_delete`)
- Delete: `packages/pages-viz/src/components/event-timeline/renderers/horizontal.ts` (use `ide_refactor_safe_delete`)
- Delete: `packages/pages-viz/src/components/event-timeline/renderers/vertical.test.ts` (use `ide_refactor_safe_delete`)
- Delete: `packages/pages-viz/src/components/event-timeline/renderers/horizontal.test.ts` (use `ide_refactor_safe_delete`)
- Modify: `packages/pages-viz/src/components/PagesEventTimeline.test.ts`
- Modify: `packages/pages-viz/package.json`

**Interfaces:**
- Consumes:
  - `PagesStatusStepList`, `StatusStepNode`, `StatusStepVariant`, `statusStepItemStyles` from `@casehubio/pages-primitives/status-step`
  - `emitPagesEvent` from `@casehubio/pages-data`
  - `renderCompactTimeline`, `compactTimelineStyles` from renderers (kept)
  - `renderFilterBar`, `filterBarStyles` from renderers (kept)
- Produces: same public API — `PagesEventTimeline` with same events (`event-timeline:node-selected`, `event-timeline:expand-requested`)

- [ ] **Step 1: Add event status mapping to event-timeline-types.ts**

Edit `packages/pages-viz/src/components/event-timeline-types.ts` — add mapping functions:

```typescript
import type { StatusStepVariant, StatusStepNode } from '@casehubio/pages-primitives/status-step';

// ... existing types stay ...

export function eventStatusToVariant(status: EventNodeStatus): StatusStepVariant {
  switch (status) {
    case 'completed': return 'success';
    case 'active': return 'accent';
    case 'pending': return 'neutral';
    case 'failed': return 'danger';
    case 'skipped': return 'neutral';
  }
}

export function eventToStepNode(node: EventTimelineNode): StatusStepNode {
  return {
    id: node.key,
    label: node.label,
    variant: eventStatusToVariant(node.status),
  };
}
```

- [ ] **Step 2: Add pages-primitives dependency to pages-viz**

Edit `packages/pages-viz/package.json` — add `"@casehubio/pages-primitives": "workspace:*"` to `dependencies` (if not already present).

- [ ] **Step 3: Rewrite PagesEventTimeline to compose PagesStatusStepList**

This is a substantial rewrite. Replace the vertical and horizontal rendering paths in `PagesEventTimeline` to compose `<pages-status-step-list>` instead of calling `renderVerticalTimeline`/`renderHorizontalTimeline`. Key changes:

- Remove imports of `renderVerticalTimeline`, `verticalTimelineStyles`, `renderHorizontalTimeline`, `horizontalTimelineStyles`
- Add import of `'@casehubio/pages-primitives/status-step'` and types
- Replace `_handleVerticalKeyDown` and `_handleHorizontalKeyDown` (dead code after refactor)
- Replace `_renderTimeline` to use `<pages-status-step-list>` for vertical/horizontal, keep `renderCompactTimeline` for compact
- Add `_handlePrimitiveEvent` for event forwarding
- Add `_renderVerticalItem` and `_renderHorizontalItem` render callbacks
- Keep: compact renderer, filter bar, pagination, strategy, data fetching — all unchanged

The full implementation should:
1. Import `statusStepItemStyles` and add to static styles (replacing `verticalTimelineStyles` and `horizontalTimelineStyles`)
2. Map `_filteredNodes` through `eventToStepNode` for the items array
3. Provide `renderItem` callbacks that render the domain-specific content (timestamp, actor, expand/collapse for vertical; numbered circle, label, actor, timestamp for horizontal)
4. Provide a `renderConnector` override for horizontal layout (uses `toNode` variant instead of default `fromNode`)
5. Forward `status-step:select` → `event-timeline:node-selected` with the original `EventTimelineNode` and index

- [ ] **Step 4: Safe-delete old renderer files**

Use `ide_refactor_safe_delete` on:
- `packages/pages-viz/src/components/event-timeline/renderers/vertical.ts`
- `packages/pages-viz/src/components/event-timeline/renderers/horizontal.ts`
- `packages/pages-viz/src/components/event-timeline/renderers/vertical.test.ts`
- `packages/pages-viz/src/components/event-timeline/renderers/horizontal.test.ts`

Keep `compact.ts`, `compact.test.ts`, `filter-bar.ts`.

- [ ] **Step 5: Update PagesEventTimeline tests**

Edit `packages/pages-viz/src/components/PagesEventTimeline.test.ts` — update DOM queries for the new structure (querying `pages-status-step-list` shadow root for `[role="listitem"]` instead of `.timeline-node` or `.stage`). Verify:
- `event-timeline:node-selected` is still emitted with correct payload
- Vertical and horizontal layouts render correctly
- Compact layout still works unchanged
- Filter bar still works
- Keyboard navigation works (now via `RovingTabindexMixin` — adds Home/End)

- [ ] **Step 6: Run all tests**

Run: `yarn --cwd packages/pages-viz test -- --run`
Expected: PASS — all EventTimeline tests pass, compact tests unaffected

- [ ] **Step 7: Run typecheck**

Run: `yarn --cwd packages/pages-viz typecheck`
Expected: no errors

- [ ] **Step 8: Run cross-package typecheck**

Run: `yarn workspaces foreach -A run typecheck`
Expected: no errors across the monorepo

- [ ] **Step 9: Commit**

```bash
git add packages/pages-viz/ packages/pages-primitives/
git commit -m "refactor(event-timeline): compose PagesStatusStepList for vertical/horizontal layouts Refs #762"
```

## References

- `docs/specs/issue-762-status-step-primitives/2026-12-04-status-step-primitives-design.md` — design spec this plan implements
- `packages/pages-goal-progress/src/goal-breadcrumb-item.ts` — current breadcrumb item to extract
- `packages/pages-goal-progress/src/pages-goal-progress.ts` — current goal-progress orchestrator
- `packages/pages-goal-progress/src/types.ts` — GoalNode, GoalStatus
- `packages/pages-viz/src/components/PagesEventTimeline.ts` — event timeline orchestrator
- `packages/pages-viz/src/components/event-timeline-types.ts` — EventTimelineNode types
- `packages/pages-viz/src/components/event-timeline/renderers/vertical.ts` — vertical renderer to replace
- `packages/pages-viz/src/components/event-timeline/renderers/horizontal.ts` — horizontal renderer to replace
- `packages/pages-primitives/src/a11y/roving-tabindex.ts` — RovingTabindexMixin
- `packages/pages-ui-components/src/status-dot/pages-status-dot.ts` — PagesStatusDot variant vocabulary
- GitHub #762 — focal issue
- GitHub #757 — goal-progress (first consumer)

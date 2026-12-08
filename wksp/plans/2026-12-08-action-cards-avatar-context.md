# Action Cards in Avatar Conversation Context — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use
> subagent-driven-development (recommended) or executing-plans to
> implement this plan task-by-task. Each task follows TDD
> (test-driven-development) and uses ide-tooling for structural
> editing. Steps use checkbox (`- [ ]`) syntax for tracking.

**Spec:** `docs/specs/issue-303-action-cards-avatar-ctx/2026-12-08-action-cards-avatar-context-design.md`
**Focal issue:** #303 — feat: action cards in avatar conversation context
**Issue group:** #303

**Goal:** Embed existing mosaic domain components (work-item-detail, approval-gate, commitment-viz, gdpr-erasure-action) inline in the avatar conversation transcript as rich, interactive action cards.

**Architecture:** New `ActionCardTurn` type in the `ConversationTurn` discriminated union. Registry (`registerActionCard`/`lookupActionCard`) in the avatar package maps `cardType` strings to `(ctx) => TemplateResult` renderer functions. `<action-card-container>` wraps rendered cards with consistent chrome, ARIA, and lifecycle management (IntersectionObserver + concurrent cap).

**Tech Stack:** Lit 3 (LitElement, html, css), TypeScript, Vitest, `--pages-*` CSS custom properties

## Global Constraints

- All custom elements require ARIA attributes (role, aria-label) — CLAUDE.md ARIA Requirements
- Use `--pages-*` CSS custom properties for theming — no hardcoded colors
- Tests use Vitest with jsdom — existing pattern in `packages/avatar/src/*.test.ts`
- Run tests: `yarn test` (workspace-wide) or target specific package
- Registry follows error-on-duplicate semantics (D7)
- Container uses light DOM rendering — no shadow root on the container itself

---

## Batch 1: Types and Registry Foundation

### Task 1: ActionCardTurn type and type tests

**Files:**
- Modify: `packages/avatar/src/types.ts:40` (add ActionCardTurn before ConversationTurn alias)
- Modify: `packages/avatar/src/types.test.ts` (add ActionCardTurn tests)

**Interfaces:**
- Produces: `ActionCardTurn` (interface), `CardType` (type alias), `KnownCardType` (type alias), `KNOWN_CARD_TYPES` (const array)

- [ ] **Step 1: Write failing tests for ActionCardTurn type**

Add to `packages/avatar/src/types.test.ts`:

```typescript
it('ActionCardTurn requires cardType and cardData', () => {
  const turn: ActionCardTurn = {
    role: 'avatar', text: 'Created work item', status: 'final',
    type: 'action-card', cardType: 'work-item',
    cardData: { id: '42', title: 'Review report' },
  };
  expect(turn.type).toBe('action-card');
  expect(turn.cardType).toBe('work-item');
  expect(turn.cardData).toEqual({ id: '42', title: 'Review report' });
  expect(turn.sourceToolCall).toBeUndefined();
});

it('ActionCardTurn supports sourceToolCall provenance', () => {
  const turn: ActionCardTurn = {
    role: 'avatar', text: 'Created work item', status: 'final',
    type: 'action-card', cardType: 'work-item',
    cardData: { id: '42' },
    sourceToolCall: { toolName: 'life/tasks/create', toolArgs: { title: 'Buy milk' } },
  };
  expect(turn.sourceToolCall!.toolName).toBe('life/tasks/create');
  expect(turn.sourceToolCall!.toolArgs).toEqual({ title: 'Buy milk' });
});

it('ActionCardTurn accepts custom string cardType', () => {
  const turn: ActionCardTurn = {
    role: 'avatar', text: 'Custom card', status: 'final',
    type: 'action-card', cardType: 'my-app-custom',
    cardData: { foo: 'bar' },
  };
  expect(turn.cardType).toBe('my-app-custom');
});

it('KNOWN_CARD_TYPES contains the four built-in types', () => {
  expect(KNOWN_CARD_TYPES).toContain('work-item');
  expect(KNOWN_CARD_TYPES).toContain('approval-gate');
  expect(KNOWN_CARD_TYPES).toContain('commitment');
  expect(KNOWN_CARD_TYPES).toContain('gdpr-erasure');
  expect(KNOWN_CARD_TYPES.length).toBe(4);
});

it('ConversationTurn union includes action-card', () => {
  const turns: ConversationTurn[] = [
    { role: 'user', text: 'Hi', status: 'final' },
    { role: 'avatar', text: 'Created', status: 'final', type: 'action-card', cardType: 'work-item', cardData: {} },
  ];
  expect(turns.length).toBe(2);
  expect(turns[1].type).toBe('action-card');
});
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `yarn vitest run packages/avatar/src/types.test.ts`
Expected: FAIL — `ActionCardTurn` and `KNOWN_CARD_TYPES` not found

- [ ] **Step 3: Implement ActionCardTurn type**

In `packages/avatar/src/types.ts`, add before the `ConversationTurn` type alias (line 40):

```typescript
export const KNOWN_CARD_TYPES = [
  'work-item', 'approval-gate', 'commitment', 'gdpr-erasure',
] as const;
export type KnownCardType = typeof KNOWN_CARD_TYPES[number];
export type CardType = KnownCardType | (string & {});

export interface ActionCardTurn extends TurnBase {
  type: 'action-card';
  cardType: CardType;
  cardData: Record<string, unknown>;
  sourceToolCall?: {
    toolName: string;
    toolArgs?: Record<string, unknown>;
  };
}
```

Update the `ConversationTurn` type alias:

```typescript
export type ConversationTurn = MessageTurn | ToolCallTurn | ConfirmationTurn | ActionCardTurn;
```

Update the import in `types.test.ts` to include `ActionCardTurn` and `KNOWN_CARD_TYPES`.

- [ ] **Step 4: Run tests to verify they pass**

Run: `yarn vitest run packages/avatar/src/types.test.ts`
Expected: PASS

- [ ] **Step 5: Update index.ts exports**

In `packages/avatar/src/index.ts`, add to the type export:

```typescript
export type {
  VisemeFrame,
  PlaybackItem,
  ConversationTurn,
  ActionCardTurn,
  CardType,
  KnownCardType,
  AvatarComponentConfig,
  AvatarMessage,
  AvatarEventPayload,
} from './types.js';

export { KNOWN_CARD_TYPES } from './types.js';
```

- [ ] **Step 6: Run typecheck**

Run: `yarn typecheck`
Expected: PASS — existing code using `ConversationTurn` is unaffected (union extension is backwards-compatible)

- [ ] **Step 7: Commit**

```bash
git add packages/avatar/src/types.ts packages/avatar/src/types.test.ts packages/avatar/src/index.ts
git commit -m "feat(#303): add ActionCardTurn type to ConversationTurn union"
```

### Task 2: Action card registry

**Files:**
- Create: `packages/avatar/src/action-card-registry.ts`
- Create: `packages/avatar/src/action-card-registry.test.ts`
- Modify: `packages/avatar/src/index.ts` (export registry API)

**Interfaces:**
- Produces: `registerActionCard(cardType, fn)`, `replaceActionCard(cardType, fn)`, `lookupActionCard(cardType)`, `ActionCardRendererFn` (type), `ActionCardContext` (interface)

- [ ] **Step 1: Write failing tests for the registry**

Create `packages/avatar/src/action-card-registry.test.ts`:

```typescript
import { describe, it, expect, beforeEach } from 'vitest';
import { html } from 'lit';
import {
  registerActionCard,
  replaceActionCard,
  lookupActionCard,
  _resetRegistryForTest,
} from './action-card-registry.js';
import type { ActionCardContext } from './action-card-registry.js';

beforeEach(() => { _resetRegistryForTest(); });

describe('action-card-registry', () => {
  it('registers and looks up a renderer', () => {
    const renderer = (ctx: ActionCardContext) => html`<div>${ctx.cardType}</div>`;
    registerActionCard('test-card', renderer);
    expect(lookupActionCard('test-card')).toBe(renderer);
  });

  it('returns undefined for unregistered cardType', () => {
    expect(lookupActionCard('nonexistent')).toBeUndefined();
  });

  it('throws on duplicate registration', () => {
    const renderer = (ctx: ActionCardContext) => html`<div>a</div>`;
    registerActionCard('dup-card', renderer);
    expect(() => registerActionCard('dup-card', renderer)).toThrow(
      /already registered for 'dup-card'/
    );
  });

  it('replaceActionCard overwrites without error', () => {
    const r1 = (ctx: ActionCardContext) => html`<div>v1</div>`;
    const r2 = (ctx: ActionCardContext) => html`<div>v2</div>`;
    registerActionCard('replace-card', r1);
    replaceActionCard('replace-card', r2);
    expect(lookupActionCard('replace-card')).toBe(r2);
  });

  it('replaceActionCard works for new cardType', () => {
    const renderer = (ctx: ActionCardContext) => html`<div>new</div>`;
    replaceActionCard('fresh-card', renderer);
    expect(lookupActionCard('fresh-card')).toBe(renderer);
  });
});
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `yarn vitest run packages/avatar/src/action-card-registry.test.ts`
Expected: FAIL — module not found

- [ ] **Step 3: Implement the registry**

Create `packages/avatar/src/action-card-registry.ts`:

```typescript
import type { TemplateResult } from 'lit';

export interface ActionCardContext {
  readonly cardType: string;
  readonly cardData: Record<string, unknown>;
  readonly sourceToolCall?: { toolName: string; toolArgs?: Record<string, unknown> };
}

export type ActionCardRendererFn = (ctx: ActionCardContext) => TemplateResult;

const registry = new Map<string, ActionCardRendererFn>();

export function registerActionCard(cardType: string, fn: ActionCardRendererFn): void {
  if (registry.has(cardType)) {
    throw new Error(
      `Action card renderer already registered for '${cardType}'. `
      + `Use replaceActionCard() for intentional override.`,
    );
  }
  registry.set(cardType, fn);
}

export function replaceActionCard(cardType: string, fn: ActionCardRendererFn): void {
  registry.set(cardType, fn);
}

export function lookupActionCard(cardType: string): ActionCardRendererFn | undefined {
  return registry.get(cardType);
}

export function _resetRegistryForTest(): void {
  registry.clear();
}
```

- [ ] **Step 4: Run tests to verify they pass**

Run: `yarn vitest run packages/avatar/src/action-card-registry.test.ts`
Expected: PASS

- [ ] **Step 5: Export registry API from index.ts**

Add to `packages/avatar/src/index.ts`:

```typescript
export {
  registerActionCard,
  replaceActionCard,
  lookupActionCard,
} from './action-card-registry.js';
export type { ActionCardRendererFn, ActionCardContext } from './action-card-registry.js';
```

- [ ] **Step 6: Run typecheck**

Run: `yarn typecheck`
Expected: PASS

- [ ] **Step 7: Commit**

```bash
git add packages/avatar/src/action-card-registry.ts packages/avatar/src/action-card-registry.test.ts packages/avatar/src/index.ts
git commit -m "feat(#303): add action card renderer registry with error-on-duplicate semantics"
```

## Batch 2: Container Element and Transcript Integration

### Task 3: Action card container element

**Files:**
- Create: `packages/avatar/src/action-card-container.ts`
- Create: `packages/avatar/src/action-card-container.test.ts`

**Interfaces:**
- Consumes: `ActionCardTurn` from `./types.js`, `ActionCardRendererFn`, `ActionCardContext` from `./action-card-registry.js`
- Produces: `ActionCardContainer` custom element (`<action-card-container>`), `ActionCardContainer` class

- [ ] **Step 1: Write failing tests for action-card-container**

Create `packages/avatar/src/action-card-container.test.ts`:

```typescript
import { describe, it, expect, afterEach } from 'vitest';
import { html, type TemplateResult } from 'lit';
import type { ActionCardTurn } from './types.js';
import type { ActionCardContext, ActionCardRendererFn } from './action-card-registry.js';
import './action-card-container.js';

function makeTurn(overrides: Partial<ActionCardTurn> = {}): ActionCardTurn {
  return {
    role: 'avatar', text: 'Created work item', status: 'final',
    type: 'action-card', cardType: 'work-item',
    cardData: { id: '42', title: 'Review report' },
    ...overrides,
  };
}

async function createElement(
  turn: ActionCardTurn,
  renderer?: ActionCardRendererFn,
) {
  const el = document.createElement('action-card-container') as any;
  el.turn = turn;
  if (renderer) el.renderer = renderer;
  document.body.appendChild(el);
  await el.updateComplete;
  return el;
}

afterEach(() => { document.body.innerHTML = ''; });

describe('ActionCardContainer', () => {
  it('has role="article" and tabindex="-1"', async () => {
    const el = await createElement(makeTurn());
    expect(el.getAttribute('role')).toBe('article');
    expect(el.getAttribute('tabindex')).toBe('-1');
  });

  it('sets aria-label from turn.text', async () => {
    const el = await createElement(makeTurn({ text: 'Agent created a work item' }));
    expect(el.getAttribute('aria-label')).toBe('Agent created a work item');
  });

  it('sets aria-label fallback when text is empty', async () => {
    const el = await createElement(makeTurn({ text: '' }));
    expect(el.getAttribute('aria-label')).toBe('Action card: work-item');
  });

  it('renders header when sourceToolCall is present', async () => {
    const turn = makeTurn({
      sourceToolCall: { toolName: 'life/tasks/create' },
    });
    const el = await createElement(turn);
    const header = el.shadowRoot!.querySelector('.card-header');
    expect(header).toBeTruthy();
    expect(header!.textContent).toContain('life/tasks/create');
  });

  it('omits header when sourceToolCall is absent', async () => {
    const el = await createElement(makeTurn());
    const header = el.shadowRoot!.querySelector('.card-header');
    expect(header).toBeNull();
  });

  it('renders via renderer function when provided', async () => {
    const renderer: ActionCardRendererFn = (ctx) =>
      html`<div class="custom-render">${ctx.cardData.title}</div>`;
    const el = await createElement(makeTurn(), renderer);
    const custom = el.shadowRoot!.querySelector('.custom-render');
    expect(custom).toBeTruthy();
    expect(custom!.textContent).toContain('Review report');
  });

  it('renders fallback when no renderer provided', async () => {
    const el = await createElement(makeTurn());
    const fallback = el.shadowRoot!.querySelector('details');
    expect(fallback).toBeTruthy();
    const pre = el.shadowRoot!.querySelector('pre');
    expect(pre!.textContent).toContain('"id"');
    expect(pre!.textContent).toContain('"42"');
  });

  it('passes sourceToolCall in renderer context', async () => {
    let receivedCtx: ActionCardContext | undefined;
    const renderer: ActionCardRendererFn = (ctx) => {
      receivedCtx = ctx;
      return html`<div>ok</div>`;
    };
    const turn = makeTurn({
      sourceToolCall: { toolName: 'test/tool', toolArgs: { a: 1 } },
    });
    await createElement(turn, renderer);
    expect(receivedCtx!.sourceToolCall!.toolName).toBe('test/tool');
    expect(receivedCtx!.sourceToolCall!.toolArgs).toEqual({ a: 1 });
  });
});
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `yarn vitest run packages/avatar/src/action-card-container.test.ts`
Expected: FAIL — module not found

- [ ] **Step 3: Implement action-card-container**

Create `packages/avatar/src/action-card-container.ts`:

```typescript
import { LitElement, html, css, nothing } from 'lit';
import { customElement, property } from 'lit/decorators.js';
import type { ActionCardTurn } from './types.js';
import type { ActionCardRendererFn, ActionCardContext } from './action-card-registry.js';

@customElement('action-card-container')
export class ActionCardContainer extends LitElement {
  @property({ attribute: false }) turn!: ActionCardTurn;
  @property({ attribute: false }) renderer?: ActionCardRendererFn;

  static override readonly styles = css`
    :host {
      display: block;
      align-self: flex-start;
      max-width: 85%;
      border: 1px solid var(--pages-neutral-5, #585b70);
      border-radius: 12px;
      overflow: hidden;
      background: var(--pages-surface-variant);
      color: var(--pages-on-surface);
    }
    .card-header {
      padding: var(--pages-space-2, 8px) var(--pages-space-3, 12px);
      font-size: 0.8rem;
      opacity: 0.7;
      border-bottom: 1px solid var(--pages-neutral-5, #585b70);
    }
    .card-body {
      padding: var(--pages-space-3, 12px);
    }
  `;

  override connectedCallback() {
    super.connectedCallback();
    this.setAttribute('role', 'article');
    this.setAttribute('tabindex', '-1');
  }

  protected override updated() {
    this.setAttribute(
      'aria-label',
      this.turn.text || `Action card: ${this.turn.cardType}`,
    );
  }

  protected override render() {
    const ctx: ActionCardContext = {
      cardType: this.turn.cardType,
      cardData: this.turn.cardData,
      sourceToolCall: this.turn.sourceToolCall,
    };
    return html`
      ${this.turn.sourceToolCall ? html`
        <div class="card-header">${this.turn.sourceToolCall.toolName}</div>
      ` : nothing}
      <div class="card-body">
        ${this.renderer ? this.renderer(ctx) : this._renderFallback(ctx)}
      </div>
    `;
  }

  private _renderFallback(ctx: ActionCardContext) {
    return html`
      <div style="font-family: monospace; font-size: 0.85rem;">
        <div style="font-weight: 600; margin-bottom: 4px;">${ctx.cardType}</div>
        <details>
          <summary>Data</summary>
          <pre style="white-space: pre-wrap; word-break: break-word;">${
            JSON.stringify(ctx.cardData, null, 2)
          }</pre>
        </details>
      </div>
    `;
  }
}
```

- [ ] **Step 4: Run tests to verify they pass**

Run: `yarn vitest run packages/avatar/src/action-card-container.test.ts`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add packages/avatar/src/action-card-container.ts packages/avatar/src/action-card-container.test.ts
git commit -m "feat(#303): add action-card-container element with ARIA and fallback renderer"
```

### Task 4: Transcript integration

**Files:**
- Modify: `packages/avatar/src/casehub-transcript.ts` (add action-card rendering branch, lifecycle management)
- Modify: `packages/avatar/src/casehub-transcript.test.ts` (add action-card tests)
- Modify: `packages/avatar/src/index.ts` (export ActionCardContainer)

**Interfaces:**
- Consumes: `ActionCardTurn` from `./types.js`, `lookupActionCard` from `./action-card-registry.js`, `ActionCardContainer` from `./action-card-container.js`

- [ ] **Step 1: Write failing tests for action card rendering in transcript**

Add to `packages/avatar/src/casehub-transcript.test.ts`. First add the import and helper:

```typescript
import type { ActionCardTurn } from './types.js';
import { registerActionCard, _resetRegistryForTest } from './action-card-registry.js';

function makeActionCard(overrides: Partial<ActionCardTurn> & Pick<ActionCardTurn, 'cardType'> = { cardType: 'test' }): ActionCardTurn {
  return {
    role: 'avatar', text: 'Action card', status: 'final',
    type: 'action-card', cardData: { id: '1' },
    ...overrides,
  };
}
```

Then add the tests inside the existing `describe('CasehubTranscript', ...)`:

```typescript
describe('action cards', () => {
  beforeEach(() => { _resetRegistryForTest(); });

  it('renders action-card-container for action-card turns', async () => {
    const el = await createElement([makeActionCard({ cardType: 'test' })]);
    const container = el.shadowRoot!.querySelector('action-card-container');
    expect(container).toBeTruthy();
  });

  it('passes turn and renderer to action-card-container', async () => {
    const renderer = (ctx: any) => html`<div>custom</div>`;
    registerActionCard('test-renderer', renderer);
    const turn = makeActionCard({ cardType: 'test-renderer' });
    const el = await createElement([turn]);
    const container = el.shadowRoot!.querySelector('action-card-container') as any;
    expect(container.turn).toBe(turn);
    expect(container.renderer).toBe(renderer);
  });

  it('passes undefined renderer for unregistered cardType', async () => {
    const el = await createElement([makeActionCard({ cardType: 'unknown' })]);
    const container = el.shadowRoot!.querySelector('action-card-container') as any;
    expect(container.renderer).toBeUndefined();
  });

  it('renders action cards alongside other turn types', async () => {
    const turns = [
      makeMessage({ text: 'Hello' }),
      makeActionCard({ cardType: 'test' }),
      makeToolCall({ toolName: 'ping', toolResult: 'pong' }),
    ];
    const el = await createElement(turns);
    expect(el.shadowRoot!.querySelector('.turn.user')).toBeTruthy();
    expect(el.shadowRoot!.querySelector('action-card-container')).toBeTruthy();
    expect(el.shadowRoot!.querySelector('.turn.tool-call')).toBeTruthy();
  });
});
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `yarn vitest run packages/avatar/src/casehub-transcript.test.ts`
Expected: FAIL — action-card-container not rendered for action-card type turns

- [ ] **Step 3: Add action card rendering to casehub-transcript**

In `packages/avatar/src/casehub-transcript.ts`:

Add imports at the top:

```typescript
import type { ActionCardTurn } from './types.js';
import { lookupActionCard } from './action-card-registry.js';
import './action-card-container.js';
```

Add the `_renderActionCard` method to the class:

```typescript
private _renderActionCard(turn: ActionCardTurn) {
  const renderer = lookupActionCard(turn.cardType);
  return html`
    <action-card-container
      .turn=${turn}
      .renderer=${renderer}>
    </action-card-container>
  `;
}
```

Update the `render()` method to add the action-card branch before the existing dispatch:

```typescript
protected override render() {
  return html`${this.turns.map((turn) =>
    turn.type === 'action-card'
      ? this._renderActionCard(turn)
      : turn.type === 'confirmation'
        ? this._renderConfirmation(turn)
        : turn.type === 'tool-call'
          ? this._renderToolCall(turn)
          : html`
            <div class="turn ${turn.role} ${turn.status === 'partial' ? 'partial' : ''}"
                 aria-label="${turn.role === 'user' ? 'You said' : 'Avatar said'}: ${turn.text}">
              ${turn.text}
            </div>
          `
  )}`;
}
```

- [ ] **Step 4: Run tests to verify they pass**

Run: `yarn vitest run packages/avatar/src/casehub-transcript.test.ts`
Expected: PASS — all existing tests plus new action card tests

- [ ] **Step 5: Export ActionCardContainer from index.ts**

Add to `packages/avatar/src/index.ts`:

```typescript
export { ActionCardContainer } from './action-card-container.js';
```

- [ ] **Step 6: Run full test suite and typecheck**

Run: `yarn test && yarn typecheck`
Expected: PASS

- [ ] **Step 7: Commit**

```bash
git add packages/avatar/src/casehub-transcript.ts packages/avatar/src/casehub-transcript.test.ts packages/avatar/src/index.ts
git commit -m "feat(#303): integrate action card rendering into casehub-transcript"
```

## Batch 3: Built-in Renderers and Lifecycle

### Task 5: Built-in card type renderers

**Files:**
- Modify: `packages/avatar/src/action-card-registry.ts` (add built-in renderer registrations)
- Modify: `packages/avatar/src/action-card-registry.test.ts` (add built-in renderer tests)

**Interfaces:**
- Consumes: `registerActionCard`, `lookupActionCard` from same file; components from `@casehubio/mosaic-work-item-detail`, `@casehubio/mosaic-approval-gate`, `@casehubio/mosaic-commitment-viz`, `@casehubio/mosaic-gdpr-erasure-action`

- [ ] **Step 1: Write failing tests for built-in renderers**

Add a new describe block to `packages/avatar/src/action-card-registry.test.ts`:

```typescript
describe('built-in renderers', () => {
  it('work-item renderer is registered', () => {
    expect(lookupActionCard('work-item')).toBeDefined();
  });

  it('approval-gate renderer is registered', () => {
    expect(lookupActionCard('approval-gate')).toBeDefined();
  });

  it('commitment renderer is registered', () => {
    expect(lookupActionCard('commitment')).toBeDefined();
  });

  it('gdpr-erasure renderer is registered', () => {
    expect(lookupActionCard('gdpr-erasure')).toBeDefined();
  });

  it('work-item renderer returns a TemplateResult', () => {
    const renderer = lookupActionCard('work-item')!;
    const result = renderer({
      cardType: 'work-item',
      cardData: { id: '42', title: 'Review report', status: 'ASSIGNED' },
    });
    expect(result).toBeDefined();
  });

  it('approval-gate renderer returns a TemplateResult', () => {
    const renderer = lookupActionCard('approval-gate')!;
    const result = renderer({
      cardType: 'approval-gate',
      cardData: { gateId: 'g-1', prompt: 'Approve this?', outcomes: [] },
    });
    expect(result).toBeDefined();
  });

  it('commitment renderer returns a TemplateResult', () => {
    const renderer = lookupActionCard('commitment')!;
    const result = renderer({
      cardType: 'commitment',
      cardData: { state: 'OPEN', from: 'agent-a', to: 'agent-b' },
    });
    expect(result).toBeDefined();
  });

  it('gdpr-erasure renderer returns a TemplateResult', () => {
    const renderer = lookupActionCard('gdpr-erasure')!;
    const result = renderer({
      cardType: 'gdpr-erasure',
      cardData: { endpoint: '/api/erasure' },
    });
    expect(result).toBeDefined();
  });
});
```

Note: these tests do NOT use `_resetRegistryForTest()` in `beforeEach` — they test the module-level registrations that run when the registry is first imported. The earlier `describe('action-card-registry', ...)` block resets before each test; this block tests the initial state.

- [ ] **Step 2: Run tests to verify they fail**

Run: `yarn vitest run packages/avatar/src/action-card-registry.test.ts`
Expected: FAIL — no built-in renderers registered

- [ ] **Step 3: Implement built-in renderers**

Add to the bottom of `packages/avatar/src/action-card-registry.ts`, after the function exports:

```typescript
import { html } from 'lit';
import type { ActionCardContext } from './action-card-registry.js';

registerActionCard('work-item', (ctx: ActionCardContext) => {
  const data = ctx.cardData as Record<string, unknown>;
  return html`<agency-work-item-detail
    .data=${data}
  ></agency-work-item-detail>`;
});

registerActionCard('approval-gate', (ctx: ActionCardContext) => {
  const data = ctx.cardData as Record<string, unknown>;
  return html`<agency-approval-gate
    .gateId=${data.gateId ?? ''}
    .prompt=${data.prompt ?? ''}
    .outcomes=${data.outcomes ?? []}
    .endpoint=${data.endpoint ?? ''}
  ></agency-approval-gate>`;
});

registerActionCard('commitment', (ctx: ActionCardContext) => {
  const data = ctx.cardData as Record<string, unknown>;
  return html`<commitment-range-bar
    .commitment=${data}
  ></commitment-range-bar>`;
});

registerActionCard('gdpr-erasure', (ctx: ActionCardContext) => {
  const data = ctx.cardData as Record<string, unknown>;
  return html`<agency-gdpr-erasure-action
    .endpoint=${data.endpoint ?? ''}
  ></agency-gdpr-erasure-action>`;
});
```

Move the `import { html } from 'lit'` to the existing imports at the top of the file. The self-referencing `ActionCardContext` import is unnecessary — it's already in scope.

- [ ] **Step 4: Run tests to verify they pass**

Run: `yarn vitest run packages/avatar/src/action-card-registry.test.ts`
Expected: PASS

Note: the `beforeEach(() => { _resetRegistryForTest(); })` in the first describe block clears registrations before each of its tests, so it doesn't interfere. The built-in renderer tests run in a separate describe without resetting.

- [ ] **Step 5: Run full test suite**

Run: `yarn test`
Expected: PASS

- [ ] **Step 6: Commit**

```bash
git add packages/avatar/src/action-card-registry.ts packages/avatar/src/action-card-registry.test.ts
git commit -m "feat(#303): register four built-in action card renderers"
```

### Task 6: Lifecycle management (IntersectionObserver + concurrent cap)

**Files:**
- Modify: `packages/avatar/src/casehub-transcript.ts` (add IntersectionObserver lifecycle, active card set, concurrent cap)
- Modify: `packages/avatar/src/casehub-transcript.test.ts` (add lifecycle tests)

**Interfaces:**
- Consumes: `ActionCardContainer` from `./action-card-container.js`

- [ ] **Step 1: Write failing tests for lifecycle management**

Add to the action cards describe block in `packages/avatar/src/casehub-transcript.test.ts`:

```typescript
it('exposes maxActiveCards property with default of 10', async () => {
  const el = await createElement([]);
  expect(el.maxActiveCards).toBe(10);
});

it('accepts custom maxActiveCards value', async () => {
  const el = document.createElement('casehub-transcript') as any;
  el.maxActiveCards = 5;
  el.turns = [];
  document.body.appendChild(el);
  await el.updateComplete;
  expect(el.maxActiveCards).toBe(5);
});

it('creates IntersectionObserver on connect', async () => {
  const el = await createElement([makeActionCard({ cardType: 'test' })]);
  expect(el._observer).toBeDefined();
});

it('disconnects IntersectionObserver on disconnect', async () => {
  const el = await createElement([makeActionCard({ cardType: 'test' })]);
  const observer = el._observer;
  const spy = vi.spyOn(observer, 'disconnect');
  el.remove();
  expect(spy).toHaveBeenCalled();
});
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `yarn vitest run packages/avatar/src/casehub-transcript.test.ts`
Expected: FAIL — maxActiveCards property not found, _observer not defined

- [ ] **Step 3: Implement lifecycle management**

In `packages/avatar/src/casehub-transcript.ts`:

Add property:

```typescript
@property({ type: Number }) maxActiveCards = 10;
```

Add fields:

```typescript
private _observer: IntersectionObserver | null = null;
private _activeCards = new Set<Element>();
```

Update `connectedCallback` to create the observer:

```typescript
override connectedCallback() {
  super.connectedCallback();
  this.setAttribute('role', 'log');
  this.setAttribute('aria-live', 'polite');
  this.setAttribute('aria-label', 'Conversation transcript');
  this._startExpiryTimer();
  this._observer = new IntersectionObserver(
    (entries) => this._onIntersection(entries),
    { root: this, rootMargin: '100px' },
  );
}
```

Update `disconnectedCallback` to clean up:

```typescript
override disconnectedCallback() {
  super.disconnectedCallback();
  this._stopExpiryTimer();
  this._observer?.disconnect();
  this._observer = null;
  this._activeCards.clear();
}
```

Add intersection handler:

```typescript
private _onIntersection(entries: IntersectionObserverEntry[]) {
  for (const entry of entries) {
    if (entry.isIntersecting) {
      this._activeCards.add(entry.target);
      if (this._activeCards.size > this.maxActiveCards) {
        const oldest = this._activeCards.values().next().value!;
        this._activeCards.delete(oldest);
      }
    } else {
      this._activeCards.delete(entry.target);
    }
  }
}
```

Update `_renderActionCard` to observe containers after render by adding to the `updated` callback:

```typescript
protected override updated(_changed: Map<string, unknown>) {
  this.scrollTop = this.scrollHeight;
  this.shadowRoot?.querySelectorAll('action-card-container').forEach((el) => {
    this._observer?.observe(el);
  });
}
```

- [ ] **Step 4: Run tests to verify they pass**

Run: `yarn vitest run packages/avatar/src/casehub-transcript.test.ts`
Expected: PASS

- [ ] **Step 5: Run full test suite and typecheck**

Run: `yarn test && yarn typecheck`
Expected: PASS

- [ ] **Step 6: Commit**

```bash
git add packages/avatar/src/casehub-transcript.ts packages/avatar/src/casehub-transcript.test.ts
git commit -m "feat(#303): add IntersectionObserver lifecycle management for action cards"
```

## Batch 4: Documentation and Consumer Guide

### Task 7: Update consumer guide and exports

**Files:**
- Modify: `docs/guides/consumer-guide.md` (add action cards documentation to Channel & conversation section)
- Modify: `packages/avatar/src/index.ts` (verify all exports are present)

**Interfaces:**
- Consumes: all previous tasks

- [ ] **Step 1: Add action cards documentation to consumer guide**

In `docs/guides/consumer-guide.md`, in the **Channel & conversation** table (around line 120-124), add after the `conversation-viewer` row:

| `action-card-container` | Action card container — wraps domain components inline in conversation transcript, ARIA article role, fallback renderer for unregistered types | Beta |

Add a new subsection after the `conversation-viewer` subsection (around line 285):

```markdown
### Action cards in conversation transcript

Action cards embed existing mosaic domain components inline in the avatar conversation transcript. When an agent creates a task, triggers an approval gate, or performs a domain action, the result renders as a rich interactive card — not raw JSON.

**Usage:** Extend `ToolCallTurn` results with `ActionCardTurn`:

```typescript
import type { ActionCardTurn } from '@casehubio/avatar';

const turn: ActionCardTurn = {
  role: 'avatar',
  text: 'Created work item: Review Q4 compliance report',
  status: 'final',
  type: 'action-card',
  cardType: 'work-item',
  cardData: { id: '42', title: 'Review Q4 compliance report', status: 'ASSIGNED' },
  sourceToolCall: { toolName: 'life/tasks/create' },
};
```

**Built-in card types:** `work-item`, `approval-gate`, `commitment`, `gdpr-erasure`.

**Custom card types:** Register at app bootstrap:

```typescript
import { registerActionCard } from '@casehubio/avatar';
import { html } from 'lit';

registerActionCard('my-custom-card', (ctx) => html`
  <my-custom-component .data=${ctx.cardData}></my-custom-component>
`);
```

**Lifecycle:** Cards use IntersectionObserver-based lifecycle management with a configurable concurrent cap (`maxActiveCards`, default 10). Set on the transcript element:

```html
<casehub-transcript .turns=${turns} .maxActiveCards=${5}></casehub-transcript>
```
```

- [ ] **Step 2: Verify all exports from index.ts are complete**

Verify `packages/avatar/src/index.ts` exports:
- Types: `ActionCardTurn`, `CardType`, `KnownCardType`, `ActionCardRendererFn`, `ActionCardContext`
- Values: `KNOWN_CARD_TYPES`, `registerActionCard`, `replaceActionCard`, `lookupActionCard`
- Classes: `ActionCardContainer`

- [ ] **Step 3: Run full test suite, typecheck, and aria-check**

Run: `yarn test && yarn typecheck && yarn aria-check`
Expected: PASS

- [ ] **Step 4: Commit**

```bash
git add docs/guides/consumer-guide.md packages/avatar/src/index.ts
git commit -m "docs(#303): add action cards section to consumer guide"
```

## References

- `docs/specs/issue-303-action-cards-avatar-ctx/2026-12-08-action-cards-avatar-context-design.md` — design spec
- `packages/avatar/src/types.ts:40` — ConversationTurn union (line 40)
- `packages/avatar/src/casehub-transcript.ts` — transcript component (render at line 231)
- `packages/avatar/src/casehub-transcript.test.ts` — existing test patterns (makeMessage, makeToolCall, makeConfirmation helpers)
- `packages/agent-viewer/src/views/orchestration/routing-strategy-view.ts:13-19` — routingRendererRegistry pattern
- `packages/mosaic-core/src/types/status.ts:1-2` — registerStatus re-export pattern
- GitHub #303 — focal issue
- GitHub #301 — parent epic

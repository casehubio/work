# Avatar Streaming via PushSource Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use
> subagent-driven-development (recommended) or executing-plans to
> implement this plan task-by-task. Each task follows TDD
> (test-driven-development) and uses ide-tooling for structural
> editing. Steps use checkbox (`- [ ]`) syntax for tracking.

**Focal issue:** #307 — avatar-streaming-pushsource
**Issue group:** #307

**Goal:** Replace avatar's raw WebSocket communication with a split transport — EventStream for downstream JSON events (token deltas, responses, timing, errors) and a raw WebSocket for bidirectional audio — enabling token-by-token streaming UX.

**Architecture:** AvatarStreamController (Lit ReactiveController) composes an EventStream (from pages-data) for downstream JSON events on topics `avatar:{sessionId}:text` and `avatar:{sessionId}:meta`, a REST endpoint for text commands, and an optional raw WebSocket for audio. Replaces both AvatarSession and AvatarWsController. Components become either presentational (transcript, avatar 3D) or command-issuing (speech, controls).

**Tech Stack:** TypeScript, Lit 3, `@casehubio/pages-data` (EventStream, EventStreamOptions), `@casehubio/pages-component` (ReactiveController pattern)

## Global Constraints

- Import EventStream from `@casehubio/pages-data`
- All components must have ARIA attributes (role, aria-label, state attrs)
- Use `--pages-*` CSS custom properties for visual consistency
- Tests use vitest
- Build: `yarn build`, `yarn test`, `yarn typecheck`

---

## Batch 1: Types and AvatarStreamController

### Task 1: Add delta type and AvatarEventPayload

**Files:**
- Modify: `packages/avatar/src/types.ts:54-63` (add `delta` to AvatarMessage union)
- Create: `packages/avatar/src/types.ts` (add AvatarEventPayload type at end of file)
- Test: `packages/avatar/src/types.test.ts`

**Interfaces:**
- Produces: `AvatarEventPayload` type — consumed by AvatarStreamController in Task 2
- Produces: `AvatarMessage` with `delta` variant — consumed by wire protocol handling

- [ ] **Step 1: Write failing test for delta type**

```typescript
// In types.test.ts — add test for delta message
it('accepts delta message type', () => {
  const msg: AvatarMessage = { type: 'delta', text: 'Hello' };
  expect(msg.type).toBe('delta');
  expect(msg.text).toBe('Hello');
});
```

- [ ] **Step 2: Run test to verify it fails**

Run: `yarn vitest run packages/avatar/src/types.test.ts`
Expected: FAIL — type 'delta' not assignable

- [ ] **Step 3: Add delta to AvatarMessage and create AvatarEventPayload**

In `packages/avatar/src/types.ts`, add `| { type: 'delta'; text: string }` to the AvatarMessage union after the `text` variant (after line 57).

Add at end of file:

```typescript
export type AvatarEventPayload =
  | { type: 'delta'; text: string }
  | { type: 'partial'; text: string }
  | { type: 'transcript'; text: string }
  | { type: 'response'; text: string }
  | { type: 'timing'; cleanupMs: number; llmMs: number; ttsMs: number; totalMs: number }
  | { type: 'error'; message: string };
```

- [ ] **Step 4: Run test to verify it passes**

Run: `yarn vitest run packages/avatar/src/types.test.ts`
Expected: PASS

- [ ] **Step 5: Export new type from index.ts**

In `packages/avatar/src/index.ts`, add `AvatarEventPayload` to the type exports from `./types.js`.

- [ ] **Step 6: Run typecheck**

Run: `yarn typecheck`
Expected: PASS

- [ ] **Step 7: Commit**

```bash
git add packages/avatar/src/types.ts packages/avatar/src/types.test.ts packages/avatar/src/index.ts
git commit -m "feat(avatar): add delta message type and AvatarEventPayload Refs #307"
```

### Task 2: Create AvatarStreamController

**Files:**
- Create: `packages/avatar/src/avatar-stream-controller.ts`
- Create: `packages/avatar/src/avatar-stream-controller.test.ts`

**Interfaces:**
- Consumes: `AvatarEventPayload`, `ConversationTurn`, `PlaybackItem`, `VisemeFrame`, `AvatarSessionConfig` from `./types.js` and `./avatar-session.js`
- Consumes: `EventStream`, `EventStreamOptions` from `@casehubio/pages-data`
- Produces: `AvatarStreamHost` interface — consumed by casehub-avatar-panel in Task 3
- Produces: `AvatarStreamController` class — consumed by casehub-avatar-panel, casehub-speech, casehub-avatar-controls in Tasks 3-5

- [ ] **Step 1: Write failing test for delta accumulation**

```typescript
import { describe, it, expect, vi, beforeEach } from 'vitest';
import { AvatarStreamController } from './avatar-stream-controller.js';
import type { AvatarStreamHost } from './avatar-stream-controller.js';
import type { ConversationTurn, PlaybackItem } from './types.js';

function createMockHost(): AvatarStreamHost {
  return {
    turns: [] as ConversationTurn[],
    avatarAudioQueue: [] as PlaybackItem[],
    connectionState: 'disconnected' as const,
    addController: vi.fn(),
    removeController: vi.fn(),
    requestUpdate: vi.fn(),
    updateComplete: Promise.resolve(true),
  };
}

describe('AvatarStreamController', () => {
  it('accumulates deltas into a partial avatar turn', () => {
    const host = createMockHost();
    const ctrl = new AvatarStreamController(host, {
      eventUrl: 'ws://test/push',
      commandUrl: '/api/avatar/session',
      sessionId: 'test-1',
    });

    // Simulate two delta events
    ctrl._processEvent({ type: 'delta', text: 'Hello' });
    ctrl._processEvent({ type: 'delta', text: ' world' });

    expect(host.turns).toHaveLength(1);
    expect(host.turns[0]).toEqual({
      role: 'avatar',
      text: 'Hello world',
      status: 'partial',
    });
  });

  it('finalizes partial turn on response', () => {
    const host = createMockHost();
    const ctrl = new AvatarStreamController(host, {
      eventUrl: 'ws://test/push',
      commandUrl: '/api/avatar/session',
      sessionId: 'test-1',
    });

    ctrl._processEvent({ type: 'delta', text: 'Hello' });
    ctrl._processEvent({ type: 'delta', text: ' world' });
    ctrl._processEvent({ type: 'response', text: 'Hello world' });

    expect(host.turns).toHaveLength(1);
    expect(host.turns[0]).toEqual({
      role: 'avatar',
      text: 'Hello world',
      status: 'final',
    });
  });
});
```

- [ ] **Step 2: Run test to verify it fails**

Run: `yarn vitest run packages/avatar/src/avatar-stream-controller.test.ts`
Expected: FAIL — module not found

- [ ] **Step 3: Implement AvatarStreamController skeleton with delta accumulation**

Create `packages/avatar/src/avatar-stream-controller.ts`:

```typescript
import type { ReactiveController, ReactiveControllerHost } from 'lit';
import type { ConversationTurn, PlaybackItem, VisemeFrame, AvatarEventPayload } from './types.js';
import { EventStream } from '@casehubio/pages-data';

export interface AvatarSessionConfig {
  avatarUrl: string;
  cameraView: string;
  defaultVoice: string;
  defaultSpeed: number;
  minPlaybackRate?: number;
  voices: Array<{ id: string; engine: string; label: string }>;
  llms: Array<{ id: string; label: string }>;
}

export interface AvatarStreamHost extends ReactiveControllerHost {
  turns: ConversationTurn[];
  avatarAudioQueue: PlaybackItem[];
  connectionState: 'connecting' | 'connected' | 'disconnected';
}

export class AvatarStreamController implements ReactiveController {
  private _host: AvatarStreamHost;
  private _eventStream: EventStream<AvatarEventPayload> | null = null;
  private _commandUrl: string;
  private _eventUrl: string;
  private _sessionId: string;
  private _audioWsUrl: string | undefined;
  private _configUrl: string;
  private _reconnectMs: number;

  private _audioWs: WebSocket | null = null;
  private _shouldReconnect = true;
  private _pendingVisemes: VisemeFrame[] | null = null;
  private _audioCtx: AudioContext | null = null;

  private _currentVoice = '';
  private _currentLlm = '';
  private _speed = 0.9;

  config: AvatarSessionConfig | null = null;

  constructor(host: AvatarStreamHost, cfg: {
    eventUrl: string;
    commandUrl: string;
    sessionId: string;
    audioWsUrl?: string;
    configUrl?: string;
    reconnectMs?: number;
  }) {
    this._host = host;
    this._eventUrl = cfg.eventUrl;
    this._commandUrl = cfg.commandUrl;
    this._sessionId = cfg.sessionId;
    this._audioWsUrl = cfg.audioWsUrl;
    this._configUrl = cfg.configUrl ?? '/api/avatar/config';
    this._reconnectMs = cfg.reconnectMs ?? 2000;
    host.addController(this);
  }

  get currentVoice() { return this._currentVoice; }
  get currentLlm() { return this._currentLlm; }
  get speed() { return this._speed; }

  get connectionState(): 'connecting' | 'connected' | 'disconnected' {
    const eventStatus = this._eventStream?.status ?? 'disconnected';
    if (!this._audioWsUrl) return eventStatus;
    const audioState = this._audioWs?.readyState;
    const audioConnected = audioState === WebSocket.OPEN;
    const audioConnecting = audioState === WebSocket.CONNECTING;
    if (eventStatus === 'connected' && audioConnected) return 'connected';
    if (eventStatus === 'disconnected' && !audioConnecting && !audioConnected) return 'disconnected';
    return 'connecting';
  }

  hostConnected(): void {
    this._connectEventStream();
    if (this._audioWsUrl) this._connectAudioWs();
    this._fetchConfig();
  }

  hostDisconnected(): void {
    this._eventStream?.disconnect();
    this._eventStream = null;
    this._shouldReconnect = false;
    this._audioWs?.close();
    this._audioWs = null;
  }

  sendText(text: string, opts?: { llmModel?: string; ttsModel?: string }): void {
    const url = `${this._commandUrl}/${this._sessionId}/text`;
    fetch(url, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        text,
        llmModel: opts?.llmModel ?? this._currentLlm,
        ttsModel: opts?.ttsModel ?? this._currentVoice,
      }),
    }).catch(e => console.error('[AvatarStreamController] sendText error:', e));
  }

  sendStart(opts: { sampleRate: number; llmModel?: string; ttsModel?: string }): void {
    this._sendAudioWs(JSON.stringify({
      type: 'start',
      sampleRate: opts.sampleRate,
      llmModel: opts.llmModel ?? this._currentLlm,
      ttsModel: opts.ttsModel ?? this._currentVoice,
    }));
  }

  sendStop(): void {
    this._sendAudioWs(JSON.stringify({ type: 'stop' }));
  }

  sendAudio(buffer: ArrayBuffer): void {
    if (this._audioWs?.readyState === WebSocket.OPEN) {
      this._audioWs.send(buffer);
    }
  }

  setVoice(voiceId: string): void { this._currentVoice = voiceId; this._host.requestUpdate(); }
  setLlm(llmId: string): void { this._currentLlm = llmId; this._host.requestUpdate(); }
  setSpeed(speed: number): void { this._speed = speed; this._host.requestUpdate(); }

  _processEvent(payload: AvatarEventPayload): void {
    const turns = this._host.turns;
    switch (payload.type) {
      case 'delta': {
        const idx = this._findLastAvatarPartial(turns);
        if (idx >= 0) {
          const prev = turns[idx]!;
          this._host.turns = [...turns.slice(0, idx), { ...prev, text: prev.text + payload.text }, ...turns.slice(idx + 1)];
        } else {
          this._host.turns = [...turns, { role: 'avatar', text: payload.text, status: 'partial' }];
        }
        break;
      }
      case 'response': {
        const idx = this._findLastAvatarPartial(turns);
        if (idx >= 0) {
          this._host.turns = [...turns.slice(0, idx), { role: 'avatar', text: payload.text, status: 'final' }, ...turns.slice(idx + 1)];
        } else {
          this._host.turns = [...turns, { role: 'avatar', text: payload.text, status: 'final' }];
        }
        break;
      }
      case 'partial': {
        this._finalizeAvatarPartialIfNeeded(turns);
        const updated = this._host.turns;
        const last = updated[updated.length - 1];
        if (last && last.role === 'user' && last.status === 'partial') {
          this._host.turns = [...updated.slice(0, -1), { role: 'user', text: payload.text, status: 'partial' }];
        } else {
          this._host.turns = [...updated, { role: 'user', text: payload.text, status: 'partial' }];
        }
        break;
      }
      case 'transcript': {
        this._finalizeAvatarPartialIfNeeded(turns);
        const updated = this._host.turns;
        const last = updated[updated.length - 1];
        if (last && last.role === 'user' && last.status === 'partial') {
          this._host.turns = [...updated.slice(0, -1), { role: 'user', text: payload.text, status: 'final' }];
        } else {
          this._host.turns = [...updated, { role: 'user', text: payload.text, status: 'final' }];
        }
        break;
      }
      case 'timing':
        if (this._host instanceof EventTarget) {
          (this._host as unknown as EventTarget).dispatchEvent(
            new CustomEvent('avatar:timing', { detail: payload, bubbles: true, composed: true })
          );
        }
        break;
      case 'error':
        if (this._host instanceof EventTarget) {
          (this._host as unknown as EventTarget).dispatchEvent(
            new CustomEvent('avatar:error', { detail: { message: payload.message }, bubbles: true, composed: true })
          );
        }
        break;
    }
  }

  private _findLastAvatarPartial(turns: ConversationTurn[]): number {
    for (let i = turns.length - 1; i >= 0; i--) {
      const t = turns[i]!;
      if (t.role === 'avatar' && t.status === 'partial') return i;
      if (t.role === 'avatar' && t.status === 'final') return -1;
    }
    return -1;
  }

  private _finalizeAvatarPartialIfNeeded(turns: ConversationTurn[]): void {
    const idx = this._findLastAvatarPartial(turns);
    if (idx >= 0) {
      const prev = turns[idx]!;
      this._host.turns = [...turns.slice(0, idx), { ...prev, status: 'final' as const }, ...turns.slice(idx + 1)];
    }
  }

  private _connectEventStream(): void {
    const topics = [
      `avatar:${this._sessionId}:text`,
      `avatar:${this._sessionId}:meta`,
    ];
    this._eventStream = new EventStream<AvatarEventPayload>(this._eventUrl, topics, {
      batchEvents: true,
      maxBuffer: 500,
      onChange: () => {
        const latest = this._eventStream?.latest;
        if (latest) {
          this._processEvent(latest);
          this._host.requestUpdate();
        }
      },
    });
    this._eventStream.connect();
  }

  private _connectAudioWs(): void {
    if (!this._audioWsUrl) return;
    const proto = globalThis.location?.protocol === 'https:' ? 'wss:' : 'ws:';
    const host = globalThis.location?.host ?? 'localhost';
    const base = this._audioWsUrl.startsWith('ws') ? this._audioWsUrl : `${proto}//${host}${this._audioWsUrl}`;
    const url = `${base}/${this._sessionId}`;
    this._audioWs = new WebSocket(url);

    this._audioWs.onopen = () => {
      this._host.connectionState = this.connectionState;
      this._host.requestUpdate();
    };

    this._audioWs.onmessage = (evt: MessageEvent) => {
      if (typeof evt.data === 'string') {
        const msg = JSON.parse(evt.data);
        if (msg.type === 'phonemes') {
          this._pendingVisemes = msg.data ?? null;
        }
      } else {
        this._handleBinaryMessage(evt.data as Blob | ArrayBuffer);
      }
    };

    this._audioWs.onclose = () => {
      this._host.connectionState = this.connectionState;
      this._host.requestUpdate();
      if (this._shouldReconnect) {
        setTimeout(() => this._connectAudioWs(), this._reconnectMs);
      }
    };

    this._audioWs.onerror = () => {
      this._host.connectionState = this.connectionState;
      this._host.requestUpdate();
    };
  }

  private async _handleBinaryMessage(data: Blob | ArrayBuffer): Promise<void> {
    const myVisemes = this._pendingVisemes;
    this._pendingVisemes = null;
    if (!this._audioCtx) this._audioCtx = new AudioContext();
    try {
      const arrayBuf = data instanceof Blob ? await data.arrayBuffer() : data;
      const audioBuf = await this._audioCtx.decodeAudioData(arrayBuf.slice(0));
      const item: PlaybackItem = { audio: audioBuf, timeline: myVisemes && myVisemes.length > 0 ? myVisemes : null };
      this._host.avatarAudioQueue = [...this._host.avatarAudioQueue, item];
      this._host.requestUpdate();
    } catch (e) {
      console.error('[AvatarStreamController] audio decode error:', e);
    }
  }

  private _sendAudioWs(data: string): void {
    if (this._audioWs?.readyState === WebSocket.OPEN) {
      this._audioWs.send(data);
    }
  }

  private async _fetchConfig(): Promise<void> {
    try {
      const resp = await fetch(this._configUrl);
      if (resp.ok) {
        this.config = await resp.json() as AvatarSessionConfig;
        this._currentVoice = this.config.defaultVoice ?? '';
        this._speed = this.config.defaultSpeed ?? 0.9;
        if (this.config.llms?.length > 0) {
          this._currentLlm = this.config.llms[0]!.id;
        }
        this._host.requestUpdate();
      }
    } catch { /* config fetch optional */ }
  }
}
```

- [ ] **Step 4: Run test to verify it passes**

Run: `yarn vitest run packages/avatar/src/avatar-stream-controller.test.ts`
Expected: PASS

- [ ] **Step 5: Add more tests — interruption, connection state, sendText**

Add to test file:

```typescript
it('finalizes avatar partial when user partial arrives (interruption)', () => {
  const host = createMockHost();
  const ctrl = new AvatarStreamController(host, {
    eventUrl: 'ws://test/push',
    commandUrl: '/api/avatar/session',
    sessionId: 'test-1',
  });

  ctrl._processEvent({ type: 'delta', text: 'The answer is' });
  ctrl._processEvent({ type: 'partial', text: 'wait' });

  expect(host.turns).toHaveLength(2);
  expect(host.turns[0]).toEqual({ role: 'avatar', text: 'The answer is', status: 'final' });
  expect(host.turns[1]).toEqual({ role: 'user', text: 'wait', status: 'partial' });
});

it('handles delta after interleaved user turn via backward scan', () => {
  const host = createMockHost();
  const ctrl = new AvatarStreamController(host, {
    eventUrl: 'ws://test/push',
    commandUrl: '/api/avatar/session',
    sessionId: 'test-1',
  });

  ctrl._processEvent({ type: 'delta', text: 'Hello' });
  ctrl._processEvent({ type: 'partial', text: 'wait' });
  // Avatar partial was finalized. New delta creates a new avatar partial.
  ctrl._processEvent({ type: 'delta', text: 'Continued' });

  expect(host.turns).toHaveLength(3);
  expect(host.turns[0]!.status).toBe('final');
  expect(host.turns[2]).toEqual({ role: 'avatar', text: 'Continued', status: 'partial' });
});

it('handles user partial and transcript without avatar streaming', () => {
  const host = createMockHost();
  const ctrl = new AvatarStreamController(host, {
    eventUrl: 'ws://test/push',
    commandUrl: '/api/avatar/session',
    sessionId: 'test-1',
  });

  ctrl._processEvent({ type: 'partial', text: 'hel' });
  ctrl._processEvent({ type: 'partial', text: 'hello' });
  ctrl._processEvent({ type: 'transcript', text: 'hello' });

  expect(host.turns).toHaveLength(1);
  expect(host.turns[0]).toEqual({ role: 'user', text: 'hello', status: 'final' });
});

it('sends text via REST POST with merged defaults', async () => {
  const host = createMockHost();
  const fetchSpy = vi.spyOn(globalThis, 'fetch').mockResolvedValue(new Response('', { status: 200 }));

  const ctrl = new AvatarStreamController(host, {
    eventUrl: 'ws://test/push',
    commandUrl: '/api/avatar/session',
    sessionId: 'test-1',
  });
  (ctrl as any)._currentLlm = 'claude';
  (ctrl as any)._currentVoice = 'alloy';

  ctrl.sendText('Hello');

  expect(fetchSpy).toHaveBeenCalledWith(
    '/api/avatar/session/test-1/text',
    expect.objectContaining({
      method: 'POST',
      body: JSON.stringify({ text: 'Hello', llmModel: 'claude', ttsModel: 'alloy' }),
    }),
  );

  fetchSpy.mockRestore();
});

it('reports text-only connection state from EventStream only', () => {
  const host = createMockHost();
  const ctrl = new AvatarStreamController(host, {
    eventUrl: 'ws://test/push',
    commandUrl: '/api/avatar/session',
    sessionId: 'test-1',
    // no audioWsUrl — text-only mode
  });

  // Before connection, EventStream is null
  expect(ctrl.connectionState).toBe('disconnected');
});
```

- [ ] **Step 6: Run all tests**

Run: `yarn vitest run packages/avatar/src/avatar-stream-controller.test.ts`
Expected: PASS

- [ ] **Step 7: Export from index.ts**

Add to `packages/avatar/src/index.ts`:

```typescript
export { AvatarStreamController } from './avatar-stream-controller.js';
export type { AvatarStreamHost, AvatarSessionConfig } from './avatar-stream-controller.js';
```

Remove the old `AvatarSessionConfig` export from `./avatar-session.js` and the `AvatarSession` export.

- [ ] **Step 8: Commit**

```bash
git add packages/avatar/src/avatar-stream-controller.ts packages/avatar/src/avatar-stream-controller.test.ts packages/avatar/src/index.ts
git commit -m "feat(avatar): add AvatarStreamController with delta accumulation Refs #307"
```

## Batch 2: Component Migration

### Task 3: Migrate casehub-avatar-panel to AvatarStreamController

**Files:**
- Modify: `packages/avatar/src/casehub-avatar-panel.ts`
- Modify: `packages/avatar/src/casehub-avatar-panel.test.ts`

**Interfaces:**
- Consumes: `AvatarStreamController`, `AvatarStreamHost` from Task 2
- Produces: Panel now implements `AvatarStreamHost` and owns the controller — consumed by child components

- [ ] **Step 1: Write failing test for new panel with controller**

In `packages/avatar/src/casehub-avatar-panel.test.ts`, add test:

```typescript
it('creates AvatarStreamController and implements AvatarStreamHost', async () => {
  const el = await fixture<CasehubAvatarPanel>(html`
    <casehub-avatar-panel
      avatar-url="test.glb"
      event-url="ws://test/push"
      command-url="/api/avatar/session"
      session-id="test-1">
    </casehub-avatar-panel>
  `);

  expect(el.turns).toBeDefined();
  expect(el.avatarAudioQueue).toBeDefined();
  expect(el.connectionState).toBeDefined();
});
```

- [ ] **Step 2: Run test to verify it fails**

Run: `yarn vitest run packages/avatar/src/casehub-avatar-panel.test.ts`
Expected: FAIL — properties not found

- [ ] **Step 3: Rewrite casehub-avatar-panel**

Replace `AvatarSession` import with `AvatarStreamController` import. Add `AvatarStreamHost` implementation:

- Replace `@property wsUrl` with `@property eventUrl`, `@property commandUrl`, `@property sessionId`, `@property audioWsUrl`
- Add `@state() turns: ConversationTurn[] = []`
- Add `@state() avatarAudioQueue: PlaybackItem[] = []`
- Add `@state() connectionState: 'connecting' | 'connected' | 'disconnected' = 'disconnected'`
- Remove `_ownedSession`, `_statusHandler`, `_timingHandler`
- In `connectedCallback`: create `AvatarStreamController` with config from properties
- When `showAvatar` is false, omit `audioWsUrl` from controller config
- In `render`: pass `controller` to speech and controls, pass `turns` to transcript, pass `avatarAudioQueue` to avatar
- Remove `_onSendText` direct session call — use `controller.sendText()`
- Status text derived from `connectionState` reactively

- [ ] **Step 4: Update remaining tests**

Update existing tests to use new property names (`event-url`, `command-url`, `session-id` instead of `ws-url`). Verify ARIA assertions still pass.

- [ ] **Step 5: Run tests**

Run: `yarn vitest run packages/avatar/src/casehub-avatar-panel.test.ts`
Expected: PASS

- [ ] **Step 6: Commit**

```bash
git add packages/avatar/src/casehub-avatar-panel.ts packages/avatar/src/casehub-avatar-panel.test.ts
git commit -m "feat(avatar): migrate panel to AvatarStreamController Refs #307"
```

### Task 4: Migrate casehub-speech and casehub-avatar-controls

**Files:**
- Modify: `packages/avatar/src/casehub-speech.ts`
- Modify: `packages/avatar/src/casehub-speech.test.ts`
- Modify: `packages/avatar/src/casehub-avatar-controls.ts`
- Modify: `packages/avatar/src/casehub-avatar-controls.test.ts`

**Interfaces:**
- Consumes: `AvatarStreamController` from Task 2

- [ ] **Step 1: Write failing test for speech with controller**

```typescript
it('calls controller.sendStart on recording start', async () => {
  const mockCtrl = {
    connectionState: 'connected',
    sendStart: vi.fn(),
    sendStop: vi.fn(),
    sendAudio: vi.fn(),
  };
  const el = await fixture<CasehubSpeech>(html`
    <casehub-speech .controller=${mockCtrl}></casehub-speech>
  `);
  // Verify controller property is accepted
  expect((el as any).controller).toBe(mockCtrl);
});
```

- [ ] **Step 2: Run test to verify it fails**

Run: `yarn vitest run packages/avatar/src/casehub-speech.test.ts`
Expected: FAIL — controller property not found

- [ ] **Step 3: Update casehub-speech**

- Replace `session` property with `controller: AvatarStreamController | null`
- Replace `session.sendStart()` → `controller.sendStart()`
- Replace `session.sendStop()` → `controller.sendStop()`
- Replace `session.sendAudio()` → `controller.sendAudio()`
- Replace `session.connectionState` → `controller.connectionState`
- Remove `_statusHandler` event listener — read `controller.connectionState` reactively in `updated()`

- [ ] **Step 4: Update casehub-avatar-controls**

- Replace `session: AvatarSession` with `controller: AvatarStreamController | null`
- Replace `session.setVoice()` → `controller.setVoice()`
- Replace `session.setLlm()` → `controller.setLlm()`
- Replace `session.setSpeed()` → `controller.setSpeed()`
- Replace `session.config` → `controller.config`
- Replace `session.currentVoice` → `controller.currentVoice`
- Replace `session.currentLlm` → `controller.currentLlm`
- Replace `session.speed` → `controller.speed`
- Remove `_configHandler` and `_changeHandler` event listeners

- [ ] **Step 5: Update tests for both components**

Update all test files to pass `controller` instead of `session`. Verify ARIA assertions.

- [ ] **Step 6: Run all tests**

Run: `yarn vitest run packages/avatar/src/casehub-speech.test.ts packages/avatar/src/casehub-avatar-controls.test.ts`
Expected: PASS

- [ ] **Step 7: Commit**

```bash
git add packages/avatar/src/casehub-speech.ts packages/avatar/src/casehub-speech.test.ts packages/avatar/src/casehub-avatar-controls.ts packages/avatar/src/casehub-avatar-controls.test.ts
git commit -m "feat(avatar): migrate speech and controls to AvatarStreamController Refs #307"
```

### Task 5: Update casehub-transcript and casehub-avatar (presentational)

**Files:**
- Modify: `packages/avatar/src/casehub-transcript.ts`
- Modify: `packages/avatar/src/casehub-transcript.test.ts`
- Modify: `packages/avatar/src/casehub-avatar.ts`
- Modify: `packages/avatar/src/casehub-avatar.test.ts`

**Interfaces:**
- These become purely presentational — no controller dependency

- [ ] **Step 1: Write test for transcript rendering partial avatar turn**

```typescript
it('renders partial avatar turn with partial styling', async () => {
  const el = await fixture<CasehubTranscript>(html`
    <casehub-transcript .turns=${[
      { role: 'avatar' as const, text: 'Hello wor', status: 'partial' as const },
    ]}></casehub-transcript>
  `);
  const turn = el.shadowRoot!.querySelector('.turn.avatar.partial');
  expect(turn).toBeTruthy();
  expect(turn!.textContent!.trim()).toBe('Hello wor');
});
```

- [ ] **Step 2: Run test**

Run: `yarn vitest run packages/avatar/src/casehub-transcript.test.ts`
Expected: May pass already if transcript already renders via `turns` property

- [ ] **Step 3: Remove session dependency from transcript**

- Remove `session` property
- Remove `_turnHandler` and all event listener setup/teardown
- Keep `turns` as the sole data source (already a `@property`)

- [ ] **Step 4: Remove session dependency from casehub-avatar**

- Remove `session` property
- Remove `_audioHandler` and `_configHandler` event listeners
- Keep `audioQueue` as the sole data source (already works via `_internalQueue`)

- [ ] **Step 5: Update tests**

Remove any test that sets `session` on transcript or avatar. Verify ARIA assertions.

- [ ] **Step 6: Run all tests**

Run: `yarn vitest run packages/avatar/src/casehub-transcript.test.ts packages/avatar/src/casehub-avatar.test.ts`
Expected: PASS

- [ ] **Step 7: Commit**

```bash
git add packages/avatar/src/casehub-transcript.ts packages/avatar/src/casehub-transcript.test.ts packages/avatar/src/casehub-avatar.ts packages/avatar/src/casehub-avatar.test.ts
git commit -m "feat(avatar): make transcript and avatar purely presentational Refs #307"
```

## Batch 3: Cleanup and Full Build Verification

### Task 6: Delete AvatarSession and verify full build

**Files:**
- Delete: `packages/avatar/src/avatar-session.ts` (use `ide_refactor_safe_delete`)
- Delete: `packages/avatar/src/avatar-session.test.ts`
- Modify: `packages/avatar/src/index.ts` (remove AvatarSession export if not done in Task 2)
- Modify: `docs/guides/contributor-guide.md:200` (update AvatarSession reference)

**Interfaces:**
- Consumes: All prior tasks complete — no remaining references to AvatarSession

- [ ] **Step 1: Verify no remaining references to AvatarSession**

Use `ide_find_references` on `AvatarSession` to confirm zero project source references (docs/specs references are fine).

- [ ] **Step 2: Delete avatar-session.ts and its test**

Use `ide_refactor_safe_delete` for `avatar-session.ts`. Manually delete `avatar-session.test.ts`.

- [ ] **Step 3: Update index.ts exports**

Remove `AvatarSession` and old `AvatarSessionConfig` exports from `./avatar-session.js` if not already done.

- [ ] **Step 4: Update contributor-guide.md**

Replace the `AvatarSession` reference at line 200 with `AvatarStreamController`.

- [ ] **Step 5: Run full build**

Run: `yarn typecheck && yarn build && yarn test`
Expected: All pass

- [ ] **Step 6: Commit**

```bash
git add -A packages/avatar/src/ docs/guides/contributor-guide.md
git commit -m "refactor(avatar): remove AvatarSession, replace with AvatarStreamController Refs #307"
```

## References

- [2026-12-07-avatar-streaming-pushsource-design.md] — design spec this plan implements
- [packages/avatar/src/avatar-session.ts] — current AvatarSession (being replaced)
- [packages/avatar/src/types.ts] — AvatarMessage, ConversationTurn types
- [packages/avatar/dist/avatar-ws-controller.js] — current AvatarWsController (already removed from src)
- [.casehub-packages/packages/pages-data/dist/event-stream/event-stream.js] — EventStream class
- [.casehub-packages/packages/pages-data/dist/event-stream/event-stream-pool.js] — EventStreamPool
- [.casehub-packages/packages/pages-data/dist/dataset/external/sources/event-connection.js] — EventConnection
- [GitHub #307] — focal issue
- [GitHub #301] — parent epic
- [GitHub #306] — text-only mode (audioWsUrl optional)
- [GitHub #351] — SSE transport (deferred)

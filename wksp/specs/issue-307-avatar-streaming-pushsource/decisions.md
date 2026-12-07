## D1: Transport architecture

**Choice:** Hybrid — EventConnection for the wire, custom AvatarStreamController (Lit ReactiveController) for avatar-specific semantics
**Alternatives:**
- EventConnection only — simpler but no ReactiveController lifecycle, manual connect/disconnect management
- Full PushSource stack — forces avatar data into dataset semantics (columns/rows) which is unnatural for streaming tokens and audio
**Rationale:** EventConnection provides reconnection, topic routing, and status tracking. A domain-specific ReactiveController provides the same lifecycle pattern as EventStreamController (hostConnected/hostDisconnected) while keeping avatar semantics (turn management, audio dispatch, token accumulation) in domain-appropriate code.
**Trade-offs:** Introduces a new controller type alongside EventStreamController — two controller patterns in the platform.
**Sources:** packages/avatar/dist/avatar-ws-controller.js (existing pattern), .casehub-packages/packages/pages-component/dist/controller/event-stream-controller.js (reference pattern), .casehub-packages/packages/pages-data/dist/dataset/external/sources/event-connection.js (transport)
**Exploration:** quick
**Status:** captured

## D2: Token streaming model

**Choice:** Reuse ConversationTurn with status: 'partial' → 'final', same pattern as user speech recognition
**Alternatives:**
- Separate StreamingResponse type — adds complexity without clear benefit since the transcript already handles partial/final rendering
**Rationale:** The transcript component already renders partial turns with italic/opacity styling. Accumulating deltas into a partial avatar turn and flipping to final on completion reuses this existing UI pattern symmetrically for both user (speech→partial→transcript) and avatar (delta→partial→response).
**Trade-offs:** Partial avatar turns are mutable (text grows with each delta) which means more array copies in the turns list.
**Sources:** packages/avatar/src/types.ts:14-18 (TurnBase with status), packages/avatar/src/casehub-transcript.ts (partial rendering)
**Exploration:** quick
**Status:** captured

## D3: Audio transport

**Choice:** Base64-encode audio in EventConnection payloads — single connection for everything
**Alternatives:**
- Separate raw WebSocket for binary audio — zero encoding overhead but two connections to manage
- Audio out of scope — leaves the architecture split between two transports
**Rationale:** Single connection simplifies the architecture. The ~33% size overhead of base64 is acceptable for speech audio (small chunks, not high-bitrate streaming).
**Trade-offs:** Encoding overhead on both upstream (mic frames) and downstream (TTS audio). CPU cost of base64 encode/decode on every audio frame.
**Sources:** packages/avatar/src/avatar-session.ts:73-76 (current binary send), packages/avatar/src/avatar-session.ts:181-194 (current binary receive)
**Exploration:** quick
**Status:** captured

## D4: Upstream audio

**Choice:** EventConnection for everything — upstream audio also base64-encoded via EventConnection.send()
**Alternatives:**
- Keep raw WebSocket for upstream audio — avoids encoding on the hot mic path but maintains two connections
**Rationale:** Consistency. One transport for all avatar communication. The mic sends frames every 4096 samples at 16kHz (~256ms intervals) — base64 encoding at that rate is negligible.
**Trade-offs:** Slight latency increase on the mic path from base64 encoding.
**Depends on:** D3 (audio transport)
**Sources:** packages/avatar/src/casehub-speech.ts:89-101 (mic frame processing)
**Exploration:** quick
**Status:** captured

## D5: SSE scope

**Choice:** Abstraction boundary is enough — avatar code programs against EventConnection, SSE is a future pages-level concern
**Alternatives:**
- Implement SSE transport in this issue — delivers transport interchangeability but broadens scope significantly
**Rationale:** EventConnection is the abstraction boundary. If pages adds SSE as a transport backend to EventConnection, avatar gets it for free with zero code changes. This keeps the issue focused on the streaming migration.
**Trade-offs:** SSE support is deferred — avatar will only work over WebSocket until pages adds SSE to EventConnection.
**Sources:** .casehub-packages/packages/pages-data/dist/dataset/external/sources/event-connection.js (WebSocket-only internally)
**Exploration:** quick
**Status:** captured

## D6: Replacement scope

**Choice:** Replace both AvatarSession and AvatarWsController with a single AvatarStreamController
**Alternatives:**
- Replace AvatarWsController only — keeps two overlapping abstractions (AvatarSession EventTarget + controller)
**Rationale:** AvatarSession and AvatarWsController overlap significantly. Both manage WebSocket state, turns, and audio. A single AvatarStreamController as a Lit ReactiveController eliminates the duplication and gives components one clear dependency.
**Trade-offs:** Larger refactoring surface — all components that reference AvatarSession need updating. casehub-speech, casehub-avatar, casehub-transcript, casehub-avatar-controls, casehub-avatar-panel all need changes.
**Sources:** packages/avatar/src/avatar-session.ts (EventTarget-based), packages/avatar/dist/avatar-ws-controller.js (ReactiveController-based)
**Exploration:** quick
**Status:** captured

## D7: Topic structure

**Choice:** Single topic per avatar session (e.g. `avatar:{sessionId}`) with message-type dispatch via payload.type
**Alternatives:**
- Multiple topics by category (text, audio, meta) — allows selective subscription but adds coordination complexity without current benefit
- One topic per message type — maximum granularity but 7+ topics per session, overkill
**Rationale:** All current components consume all message types. Single topic preserves sequencing guarantees (phonemes must arrive before matching audio). Selective subscription can be introduced later by splitting topics — EventConnection supports it without client code changes.
**Trade-offs:** All message types share one sequence counter. Cannot selectively subscribe to a subset of message types.
**Sources:** .casehub-packages/packages/pages-data/dist/dataset/external/sources/event-connection.js:159-199 (topic-based event dispatch)
**Exploration:** quick
**Status:** captured

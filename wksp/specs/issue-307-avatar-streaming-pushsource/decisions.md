## D1: Transport architecture

**Choice:** Split transport — EventStreamController (via EventStreamPool) for downstream JSON events (token deltas, final responses, timing, errors), raw WebSocket for bidirectional audio stream (phonemes, binary audio frames) and session commands (start/stop/text)
**Alternatives:**
- EventConnection-only with custom AvatarStreamController — reimplements EventStreamController lifecycle, loses connection pooling, forces base64 for binary (original D1)
- Full PushSource stack — forces avatar data into dataset semantics (columns/rows), wrong pattern (Pattern A, not Pattern B)
- EventStreamController for all downstream, raw WebSocket for upstream only — downstream TTS audio would still require base64 encoding in JSON event payloads, and phoneme/audio pairing across two transports creates ordering challenges
**Rationale:** Issue-153 established two push patterns: Pattern A (dataset mutations via PushSource) and Pattern B (domain event notifications via EventStreamController). Avatar's text streaming fits Pattern B exactly — domain events dispatched on topics. EventStreamController provides Lit lifecycle (hostConnected/hostDisconnected), EventStreamPool provides ref-counted connection sharing, EventStream provides topic matching and event buffering. Binary audio and phonemes stay on a raw WebSocket where native ArrayBuffer frames work and phoneme→audio ordering is guaranteed by WebSocket message sequencing.
**Trade-offs:** Two connections per avatar session — one pooled via EventStreamPool (shared with other push consumers), one dedicated for audio. Acceptable: the audio WebSocket is session-specific and can't be shared (avatar-specific binary protocol).
**Sources:** EventStreamController (pages-component), EventStream/EventStreamPool (pages-data), issue-153 spec (two push patterns), ARC42 §6, event-connection.js (JSON-only: handleMessage uses JSON.parse, send uses JSON.stringify)
**Exploration:** quick → revised after R1-02
**Status:** revised — changed from EventConnection+custom controller to EventStreamController for JSON events + raw WebSocket for binary audio. The Pattern A vs Pattern B distinction from issue-153 was not considered during brainstorming.

## D2: Token streaming model

**Choice:** Reuse ConversationTurn with status: 'partial' → 'final' for the accumulated turn model. Add explicit `delta` AvatarMessage type for the wire protocol as issue #307 requires. Controller accumulates deltas into partial turns.
**Alternatives:**
- Separate StreamingResponse type — adds a parallel type hierarchy without clear benefit since the transcript already handles partial/final rendering
- Delta-only model with no accumulated state — pushes accumulation logic to every consumer
**Rationale:** The transcript component already renders partial turns with italic/opacity styling. Accumulating deltas into a partial avatar turn reuses this existing UI pattern symmetrically. The `role` field disambiguates replacement semantics (user partial: speech recognition replaces entire text) from append semantics (avatar partial: text only grows with each delta). The `delta` wire type satisfies the issue #307 requirement while keeping the accumulated state model clean. Rendering frequency at 30-50 tokens/second is handled by EventStreamController's batchEvents option (requestAnimationFrame coalescing) for the event path, plus standard Lit batching for host requestUpdate.
**Trade-offs:** Partial avatar turns are mutable (text grows with each delta) which means array copies in the turns list. At 50 turns, this is 50 reference copies per token — sub-microsecond cost, negligible vs rendering.
**Sources:** packages/avatar/src/types.ts:14-18 (TurnBase with status), packages/avatar/src/casehub-transcript.ts (partial rendering), issue #307 body ("add delta type for incremental tokens"), event-connection.js:180-194 (batchEvents via requestAnimationFrame)
**Exploration:** quick → revised after R1-05
**Status:** revised — added explicit delta wire type (was silently dropped), documented accumulation model and role-based disambiguation.

## D3: Audio transport

**Choice:** No encoding — binary audio stays on raw WebSocket as native ArrayBuffer frames in both directions. EventStreamController handles only JSON events (text, timing, errors). Zero encoding overhead on any audio path.
**Alternatives:**
- Base64-encode audio in EventConnection payloads (original D3) — 33% size overhead, continuous encode/decode CPU cost on every audio frame, forced by EventConnection's JSON-only constraint
- Separate binary WebSocket for audio only — same as the revised D1 split, which is what we're adopting
**Rationale:** Base64 encoding was forced by D1's choice of EventConnection for everything, not an independent design choice. With the split transport (revised D1), binary audio stays on the raw WebSocket path — the same zero-copy transfer the current AvatarWsController uses. TTS audio chunks (decoded audio buffers) and mic frames (Float32Array as ArrayBuffer) transfer without encoding overhead.
**Trade-offs:** None — this preserves the current zero-overhead binary path while adding platform event semantics for the JSON path.
**Depends on:** D1 (split transport)
**Sources:** packages/avatar/src/avatar-session.ts:73-76 (current binary send), packages/avatar/src/avatar-session.ts:181-194 (current binary receive)
**Exploration:** quick → revised after R1-03
**Status:** revised — eliminated base64 encoding entirely. Original D3 was a forced consequence of D1's EventConnection-only choice, not an independent design decision.

## D4: Upstream audio

**Choice:** Folded into D3. Raw WebSocket for upstream mic audio — same as today. No base64, no JSON wrapping.
**Alternatives:**
- Base64 via EventConnection (original D4) — encoding overhead on the hot mic path at ~85ms intervals (4096 samples at browser-native 48kHz, not 256ms as originally claimed)
**Rationale:** With the split transport, upstream audio continues to use `WebSocket.send(buffer)` for raw ArrayBuffer frames. The original timing claim of "~256ms intervals" was incorrect — ScriptProcessorNode fires every 4096/48000 ≈ 85ms at typical browser sample rates, then resamples to 16kHz before sending. At 12 frames/second, base64 encoding was an unnecessary cost.
**Depends on:** D1 (split transport), D3 (no encoding)
**Sources:** packages/avatar/src/casehub-speech.ts:87-101 (ScriptProcessorNode 4096 buffer, onaudioprocess, _resampleTo16k)
**Exploration:** quick → revised after R1-03
**Status:** revised — eliminated as independent decision, folded into D3. Original timing claim corrected.

## D5: SSE scope

**Choice:** EventStreamController is the correct abstraction boundary for downstream text/meta events. SSE transport for EventStream is a pages-level concern. When pages adds an SSE transport option to EventStream, avatar's text/meta event path gets SSE for free with zero avatar code changes. The life app's SSE endpoint (casehubio/life#143) requires this pages enhancement — track as a prerequisite pages issue.
**Alternatives:**
- Implement SSE in avatar directly — bypasses platform abstraction, duplicates transport logic
- Defer SSE indefinitely (original D5) — contradicts issue #307 and epic #301 requirements, ignores existing life app SSE endpoint
- Implement SSE transport in EventStream as part of this issue — broadens scope beyond avatar, but correctly scoped as a platform concern
**Rationale:** Issue #307 requires "Support both SSE and WebSocket as interchangeable transport backends." Epic #301 says "Use pages PushSource transport abstraction (SSE + WebSocket)." The life app has a landed SSE endpoint (casehubio/life#143). These are real requirements, not future concerns. With EventStreamController (revised D1), avatar programs against the right abstraction — but EventStream currently only supports WebSocket internally. The SSE gap is at the platform level (EventStream needs an SSE transport option alongside EventConnection), not at the avatar level. This is a contained pages enhancement: EventStream.connect() selects transport based on URL scheme or config.
**Trade-offs:** Cross-repo dependency — pages must add EventStream SSE transport before avatar can support SSE backends. This should be tracked as a blocking issue on pages.
**Depends on:** D1 (EventStreamController as the downstream abstraction)
**Sources:** Issue #307 body ("Support both SSE and WebSocket"), epic #301 body ("Use pages PushSource transport abstraction (SSE + WebSocket)"), casehubio/life#143 (landed SSE endpoint), event-connection.js:63 (new WebSocket hardcoded), sse-source.js and websocket-source.js (siblings under dataset/external/sources — parallel transports, not pluggable backends)
**Exploration:** quick → revised after R1-04
**Status:** revised — acknowledged SSE requirement from issue #307 and life app dependency. Correctly scoped as pages-level EventStream enhancement. Original D5 incorrectly claimed EventConnection was the abstraction boundary (it's WebSocket-only internally).

## D6: Replacement scope

**Choice:** Replace both AvatarSession and AvatarWsController with a single AvatarStreamController that composes EventStreamController (for text/meta events) and a raw WebSocket manager (for audio/phonemes/commands)
**Alternatives:**
- Replace AvatarWsController only — keeps two overlapping abstractions (AvatarSession EventTarget + controller)
- Keep separate controllers for text and audio — exposes transport split to consumers
**Rationale:** AvatarSession and AvatarWsController overlap significantly. Both manage WebSocket state, turns, and audio. A single AvatarStreamController as a Lit ReactiveController eliminates the duplication and gives components one clear dependency. Internally, it composes an EventStreamController for platform-standard text/meta events and manages a raw WebSocket for the audio stream. The transport split is an internal implementation detail — consumers see one controller with turns, connectionState, sendText(), sendAudio(), etc.
**Trade-offs:** Larger refactoring surface — all components that reference AvatarSession need updating. casehub-speech, casehub-avatar, casehub-transcript, casehub-avatar-controls, casehub-avatar-panel all need changes.
**Sources:** packages/avatar/src/avatar-session.ts (EventTarget-based), packages/avatar/dist/avatar-ws-controller.js (ReactiveController-based)
**Exploration:** quick
**Status:** revised — updated internal composition to reflect split transport from D1. External API unchanged.

## D7: Topic structure

**Choice:** Multi-topic hierarchy for EventStreamController events: `avatar:{sessionId}:text` for token deltas and final responses, `avatar:{sessionId}:meta` for timing, errors, and config changes. Phonemes stay on the raw WebSocket alongside binary audio (preserving lipsync pairing order). Each sub-component can subscribe to only its relevant topics via its own EventStreamController instance. PushPool shares the WebSocket connection.
**Alternatives:**
- Single mega-topic `avatar:{sessionId}` with payload.type dispatch (original D7) — every component receives all message types, filters in application code, bypasses platform topic routing
- One topic per message type — 7+ topics, overkill for the current component set
**Rationale:** EventStreamController is built around topic-based filtering via EventStream's matchesTopic(). Multi-topic leverages this: casehub-transcript subscribes to `avatar:{sessionId}:text`, casehub-avatar-controls subscribes to `avatar:{sessionId}:meta`. Phonemes must arrive before their matching audio chunk — keeping both on the raw WebSocket (phoneme as JSON text frame, audio as binary frame) preserves WebSocket message ordering without cross-transport coordination. If a future component needs only meta events, it subscribes to only that topic via its own EventStreamController — no wasted event processing.
**Trade-offs:** Server must publish on the correct topic per event type. Two topic subscriptions per avatar session (via EventStreamPool — single WebSocket, multiple listen registrations).
**Depends on:** D1 (split transport with EventStreamController)
**Sources:** event-stream.js:67-68 (matchesTopic filtering), event-stream-pool.js:33-43 (topic-based listen registration), event-connection.js:66-79 (reconnect with per-topic cursor recovery)
**Exploration:** quick → revised after R1-06
**Status:** revised — changed from single mega-topic to multi-topic hierarchy. Phonemes explicitly kept on raw WebSocket for ordering with binary audio.

## D8: Server-side protocol migration

**Choice:** Backend adopts EventBroadcaster for text/meta events, publishing on avatar topics with the EventConnection wire format ({op: "event", topic: "avatar:{sessionId}:text", seq: N, payload: {type: "delta", text: "..."}}). Binary audio and phonemes continue as raw WebSocket frames (JSON text + binary, same as today). Session commands (start/stop/text) continue as plain JSON on the raw WebSocket.
**Alternatives:**
- Full protocol migration (all messages through EventConnection wire format) — forces base64 for audio, adds unnecessary wrapping for commands
- No protocol change — avatar can't use EventStreamController without the event wire format
**Rationale:** The split transport requires the server to speak two protocols on two connections: (1) EventConnection wire format for text/meta events (op/topic/seq envelope), and (2) current raw format for audio/phonemes/commands. This is the same EventBroadcaster pattern issue-153 established — backend services wire broadcaster.publish(topic, payload) alongside existing endpoints. The life app's avatar backend (casehubio/life#143) already has the WebSocket endpoint; adding EventBroadcaster for text events is a contained change.
**Trade-offs:** Cross-repo dependency — backend must wire EventBroadcaster before avatar can use EventStreamController for text events. Same sequencing pattern as issue-153: backend PRs land first.
**Depends on:** D1 (split transport)
**Sources:** Issue-153 spec (EventBroadcaster pattern, zero-regression sequencing), event-connection.js:118-201 (expected wire format: op, topic, seq, payload), casehubio/life#143 (existing avatar backend)
**Exploration:** surfaced by R1-07
**Status:** captured

## D9: Binary capability and connection pooling

**Choice:** Binary WebSocket capability explicitly preserved by the split architecture. Raw WebSocket retains native binary frames for zero-copy audio transfer (ArrayBuffer in both directions). EventStreamPool provides ref-counted connection sharing for the text/meta event path — if a pages dashboard embeds avatar alongside other push-driven components (work-item-inbox, kpi-metric-row), they share one WebSocket via the pool.
**Alternatives:**
- EventConnection for everything (original D1) — loses binary capability (JSON.parse/JSON.stringify only), loses connection pooling (standalone connection per avatar)
- Custom pooling — reimplements EventStreamPool, unnecessary since the platform already provides it
**Rationale:** These are two implicit decisions surfaced by review (R1-08, R1-09) that the split architecture resolves. Avatar's audio WebSocket is session-specific and cannot be pooled (avatar-specific binary protocol). The text/meta event path uses EventStreamPool and CAN be pooled. Both capabilities preserved without trade-off.
**Trade-offs:** None — the split architecture preserves both capabilities that the original single-transport approach would have sacrificed.
**Depends on:** D1 (split transport)
**Sources:** EventStreamPool (pages-data, ref-counted connection sharing), event-connection.js:206-209 (send: JSON.stringify, no binary), avatar-session.ts:73-76 (sendAudio: raw ArrayBuffer)
**Exploration:** surfaced by R1-08, R1-09
**Status:** captured

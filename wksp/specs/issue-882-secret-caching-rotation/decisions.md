# Decisions — #882 Secret Caching, Rotation, and Audit

## D1: Priority order

**Choice:** Caching is the primary driver; rotation and audit are secondary
**Alternatives:**
- Equal priority across all three — over-scopes the initial implementation
**Rationale:** Every JQ evaluation currently hits the backend. Caching eliminates this. Rotation and audit solve less urgent problems (sub-TTL staleness and compliance visibility).
**Trade-offs:** Rotation watchers are deferred — stale secrets possible for up to TTL seconds during rotation
**Sources:** Issue #882 body — "No caching - every JQ evaluation hits backend"
**Exploration:** quick
**Status:** captured

## D2: Decorator pattern for cross-cutting concerns

**Choice:** Generic `CachingSecretManager` decorator wrapping any `SecretManager`, following the platform's `@Decorator` pattern (not `@Interceptor`)
**Alternatives:**
- Per-backend caching (build cache into Vault, Config, etc.) — duplicates logic across backends
- `@Interceptor` (as issue spec suggests) — zero interceptor usage in platform; decorators are the established pattern
**Rationale:** Matches how observability works (`InstrumentedAgentBackend` / `ObservedAgentBackend`). Add `casehub-platform-secrets-cache` to classpath and every SecretManager gets caching automatically.
**Trade-offs:** Cannot customise cache behaviour per backend (e.g., different TTL for Vault vs. Config). Acceptable because the secret count is small and TTL uniformity is simpler to reason about.
**Sources:** `platform-observability-core/InstrumentedAgentBackend.java`, `platform-observability/ObservedAgentBackend.java` — established decorator pattern
**Exploration:** quick
**Status:** captured

## D3: Cache implementation — Caffeine

**Choice:** Caffeine cache with configurable TTL and max size
**Alternatives:**
- `ConcurrentHashMap` + scheduled eviction — zero dependency, but Caffeine is already used across casehub (qhorus, eidos, work, pages)
**Rationale:** Caffeine is an established casehub dependency (managed in BOM). Provides TTL, size-based eviction, and stats with no custom eviction logic needed.
**Trade-offs:** Adds Caffeine as a dependency to the platform repo (first usage there), but not new to the ecosystem
**Sources:** `qhorus/cache/pom.xml` — existing Caffeine usage in casehub
**Exploration:** quick
**Status:** captured

## D4: Rotation — TTL-only, no active watchers

**Choice:** TTL-based cache expiry only. Define `SecretChangedEvent` API for future invalidation but do not build K8s or Vault watchers.
**Alternatives:**
- K8s Secret watcher + Vault lease renewal — immediate invalidation on rotation, but adds persistent connections, reconnect logic, and new dependencies
**Rationale:** Secrets rotate on the order of hours/days. A 5-minute TTL means the stale window is a tiny fraction of any rotation period. Active watchers solve a theoretical problem at significant complexity cost. The event API is cheap to define and enables watchers as a follow-up if needed.
**Trade-offs:** Up to TTL seconds of staleness during rotation. Self-healing — next cache miss loads fresh secret. Even in a security rotation scenario, the compromised secret was already in use; 5 minutes of additional exposure is marginal.
**Sources:** First-principles analysis of rotation frequency vs. TTL window
**Exploration:** deep-analysis
**Status:** captured

## D5: Audit — logging decorator, no metrics

**Choice:** `@Decorator` for audit logging (SLF4J structured logs). Log secret name, timestamp, source. No Micrometer metrics in this module.
**Alternatives:**
- `@Interceptor` for audit — platform uses zero interceptors; decorators are the pattern
- Logging + Micrometer counters — violates single responsibility; metrics can follow the observability decorator pattern separately if needed
**Rationale:** Audit decorator logs what it knows (secret name, timestamp). Calling context (user, caseId) is application-layer — not available at the platform SPI level without coupling. Metrics on secret access can be a separate decorator following the observability pattern.
**Trade-offs:** No per-secret access counters out of the box. No user/case context in audit logs (would need to be added at the application layer).
**Sources:** `platform-observability/ObservedAgentBackend.java` — single-concern decorator precedent
**Exploration:** quick
**Status:** captured

## D6: Decorator priority ordering

**Choice:** Audit at `@Priority(1800)`, caching at `@Priority(1700)`. Call chain: audit → cache → backend.
**Alternatives:**
- Audit inside caching (lower priority than cache) — only logs cache misses, not all access. Compliance wants full access trail.
**Rationale:** Every `secret()` call is logged, including cache hits. Compliance needs visibility into who accessed what, not just when secrets were loaded from the backend.
**Trade-offs:** Higher log volume (every access, not just backend fetches). Acceptable for a small secret space.
**Sources:** `platform-observability/ObservedAgentBackend.java:18` — `@Priority(1900)` precedent
**Exploration:** quick
**Status:** captured

## D7: Module structure — single module triplet

**Choice:** One module triplet: `secrets-cache-core` (pure Java), `secrets-cache` (Quarkus `@Decorator`), `secrets-cache-spring` (Spring auto-config). Both caching and audit decorators live in the same modules.
**Alternatives:**
- Separate module triplets per concern (`secrets-cache-*` + `secrets-audit-*`) — 6 modules for two simple decorators on a single-method interface. The observability module bundles all instrumented wrappers together.
**Rationale:** Both concerns are lightweight decorators on `SecretManager.secret()`. Bundling follows the `platform-observability` precedent. Internal package structure supports later extraction if needed.
**Trade-offs:** Cannot add caching without audit or vice versa. Acceptable — both are cheap and generally wanted together.
**Sources:** `platform-observability/pom.xml` — bundles all observed SPIs in one module
**Exploration:** quick
**Status:** captured

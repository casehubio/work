## D1: Authentication model for the fixture

**Choice:** Use `casehub-pages-auth` library (DevAuthResource + SmallRye JWT) with a ChatAppCurrentPrincipal-style JWT-backed CurrentPrincipal
**Alternatives:**
- Header-based identity — simpler but non-standard, no JWT, no session management
- Config-based single user — can't demonstrate multi-user credential partitioning
- Quarkus OIDC dev services — too heavy for a fixture, adds Keycloak container dependency
**Rationale:** Chat-app already proves this pattern works. `DevAuthResource` provides `POST /dev/auth/login` for free (excluded in prod). The JWT carries `subject` (actorId) and `tenant_id` (tenancyId), which `SecurityIdentity` makes available to a `CurrentPrincipal` implementation. No custom auth code needed.
**Trade-offs:** Requires `quarkus-smallrye-jwt` and `smallrye-jwt-build` dependencies. JWT keys auto-generated in dev mode.
**Sources:** `pages/backend/auth/src/main/java/io/casehub/pages/auth/DevAuthResource.java`, `chat-app/src/main/java/io/casehub/chat/app/ChatAppCurrentPrincipal.java`
**Exploration:** quick
**Status:** captured

## D2: Credential store persistence model

**Choice:** File-backed per-user storage under `~/.casehub/fixture/credentials/`
**Alternatives:**
- In-memory ConcurrentHashMap — credentials lost on restart, OAuth tokens need re-consent each time
- SQLite via platform SPI — heavier than needed for a fixture
**Rationale:** File-backed storage is simple, inspectable, survives restarts, and matches the existing `ProviderCredentialFacade` pattern of YAML-backed credential files. Both `StaticCredentialStore` and `OAuthTokenStore` implementations share the same file-backed approach, one JSON file per user-provider combination.
**Trade-offs:** File I/O on every credential operation. No query support — must load and filter in memory. Acceptable for a fixture with low concurrency.
**Sources:** `platform/authn/src/main/java/io/casehub/platform/authn/credential/PersistentCredentialFacade.java`
**Exploration:** quick
**Status:** captured

## D3: OAuthConsentService actorId fix scope

**Choice:** Fix the hardcoded `actorId="system"` in `OAuthConsentService.storeToken()` as part of this issue
**Alternatives:**
- Separate issue — leaves OAuth consent flow broken for per-user partitioning until that fix lands
**Rationale:** `OAuthConsentService.storeToken()` hardcodes `actorId="system"` when storing tokens. Without fixing this, OAuth tokens stored through the consent flow won't be partitioned by user even with the new auth wiring. It's directly blocking the fixture's per-user credential story.
**Trade-offs:** Slightly widens the issue scope beyond the fixture module, but the fix is small (inject `CurrentPrincipal` and use its `actorId()`).
**Sources:** `OAuthConsentService.java` lines 213-219
**Exploration:** quick
**Status:** captured

## D4: Fixture login UI approach

**Choice:** Use `pages-ui` reusable `dev-auth-gate` and `identity-widget` web components
**Alternatives:**
- Inline minimal login — duplicates what pages-ui provides
- Copy ChatDemoLogin — tested pattern but still code duplication
**Rationale:** `pages-ui` already has production-quality reusable dev-auth-gate (login overlay) and identity-widget (user switching) components. Chat-app evolved to use these. No reason to duplicate.
**Trade-offs:** Adds `pages-ui` as a frontend dependency. The fixture already uses pages components (provider-status-row, credential-row), so this is consistent.
**Sources:** `pages/packages/pages-ui/src/auth/dev-auth-gate.ts`, `pages/packages/pages-ui/src/auth/identity-widget.ts`
**Exploration:** quick
**Status:** captured

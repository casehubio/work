# Named OAuth Connections Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use
> subagent-driven-development (recommended) or executing-plans to
> implement this plan task-by-task. Each task follows TDD
> (test-driven-development) and uses ide-tooling for structural
> editing. Steps use checkbox (`- [ ]`) syntax for tracking.

**Spec:** `docs/specs/issue-832-wire-named-oauth-conn/2026-12-19-named-oauth-connections-design.md`
**Focal issue:** #832 — wire named OAuth connections
**Issue group:** #832

**Goal:** Wire the platform's named OAuth connection API end-to-end so users can maintain 1..N OAuth connections per provider.

**Architecture:** Two platform fixes (listConnections deduplication, connectionName through OAuth verify), then pages backend endpoints for named disconnect and named callback, then TS type additions and controller wiring, then UI rendering of connection names with a name prompt on "+ OAuth" for providers that already have credentials.

**Tech Stack:** Java/Quarkus (platform + examples server), TypeScript/Lit (pages-auth)

## Global Constraints

- Platform version: Quarkus 3.39.3, JDK 21
- Yarn Berry 4.x — no npm
- All commits reference issue: `Refs #832`
- IntelliJ MCP for all code navigation and structural edits
- TDD: failing test before implementation

---

## Batch 1: Platform fixes

### Task 1: Fix `ServiceConnectionProviderCore.listConnections()` deduplication

**Files:**
- Modify: `~/claude/casehub/platform/authn-social-core/src/main/java/io/casehub/platform/authn/social/ServiceConnectionProviderCore.java:59-75`
- Test: `~/claude/casehub/platform/authn-social-core/src/test/java/io/casehub/platform/authn/social/ServiceConnectionProviderCoreTest.java`

**Interfaces:**
- Consumes: `OAuthTokenStore.findAllByActorId()`, `ScopeRegistry.missingScopes()`
- Produces: `listConnections()` returns all named connections with correct `name` and `isDefault` fields (no duplicates)

- [ ] **Step 1: Write failing test — two connections for same provider**

Find or create `ServiceConnectionProviderCoreTest.java`. Write a test that stores two `OAuthTokenRecord` entries for the same provider with different names ("default" and "work"), calls `listConnections()`, and asserts two distinct connections are returned with their respective names.

```java
@Test
void listConnections_returnsAllNamedConnections() {
    tokenStore.store(new OAuthTokenRecord(
        "actor1", "tenant1", "google",
        "access1", "refresh1", Set.of("email"), Instant.now().plusSeconds(3600),
        Instant.now(), "default", true));
    tokenStore.store(new OAuthTokenRecord(
        "actor1", "tenant1", "google",
        "access2", "refresh2", Set.of("email"), Instant.now().plusSeconds(3600),
        Instant.now(), "work", false));

    var connections = provider.listConnections("actor1", "tenant1");

    var googleConns = connections.stream()
        .filter(c -> c.provider().equals("google"))
        .toList();
    assertEquals(2, googleConns.size());
    var names = googleConns.stream().map(ServiceConnection::name).collect(Collectors.toSet());
    assertTrue(names.contains("default"));
    assertTrue(names.contains("work"));
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `mvn --batch-mode test -pl authn-social-core -Dtest=ServiceConnectionProviderCoreTest#listConnections_returnsAllNamedConnections -f ~/claude/casehub/platform/pom.xml`
Expected: FAIL — returns two copies of "default" instead of "default" and "work"

- [ ] **Step 3: Fix listConnections to build from records directly**

In `ServiceConnectionProviderCore.listConnections()`, replace the loop body that calls `getConnection(actorId, record.provider(), tenancyId)` with inline construction from the record:

```java
@Override
public List<ServiceConnection> listConnections(String actorId, String tenancyId) {
    var tokenRecords = tokenStore.findAllByActorId(actorId, tenancyId);
    var providersWithTokens = tokenRecords.stream()
        .map(OAuthTokenRecord::provider)
        .collect(Collectors.toSet());

    var connections = new ArrayList<ServiceConnection>();
    for (var record : tokenRecords) {
        var missing = scopeRegistry.missingScopes(record.provider(), record.grantedScopes());
        var status = missing.isEmpty() ? ServiceConnectionStatus.CONNECTED
                                       : ServiceConnectionStatus.PARTIAL;
        connections.add(new ServiceConnection(actorId, record.provider(), tenancyId,
            status, record.grantedScopes(), missing, record.createdAt(),
            record.name(), record.isDefault()));
    }
    for (var provider : scopeRegistry.registeredProviders()) {
        if (!providersWithTokens.contains(provider)) {
            connections.add(getConnection(actorId, provider, tenancyId));
        }
    }
    return List.copyOf(connections);
}
```

- [ ] **Step 4: Run test to verify it passes**

Run: `mvn --batch-mode test -pl authn-social-core -Dtest=ServiceConnectionProviderCoreTest -f ~/claude/casehub/platform/pom.xml`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git -C ~/claude/casehub/platform add authn-social-core/
git -C ~/claude/casehub/platform commit -m "fix: listConnections builds from token records directly

Avoids N redundant findByName lookups and correctly returns all named
connections instead of duplicating the default.

Refs casehubio/casehub-pages#832

Co-Authored-By: Claude Opus 4.6 (1M context) <noreply@anthropic.com>"
```

### Task 2: Pass connectionName through OAuth verify

**Files:**
- Modify: `~/claude/casehub/platform/authn-social-core/src/main/java/io/casehub/platform/authn/social/AbstractOAuthAuthenticationProvider.java:148-155`
- Test: extend existing test for `AbstractOAuthAuthenticationProvider.verify()` or create one

**Interfaces:**
- Consumes: `data` map from `AuthenticationRouterCore.verify()` — existing key: `"code"`, new key: `"connectionName"`
- Produces: `OAuthTokenRecord` stored with caller-specified `name` and `isDefault`

- [ ] **Step 1: Find existing tests for AbstractOAuthAuthenticationProvider**

Use `ide_find_file` to locate test files for the OAuth provider. Check what test infrastructure exists (mock token store, mock HTTP client, concrete test subclass).

- [ ] **Step 2: Write failing test — verify stores with connection name from data map**

Write a test that calls `verify()` with `data = Map.of("code", "auth_code", "connectionName", "work")`, then asserts the token store received a record with `name="work"` and `isDefault=false`.

```java
@Test
void verify_storesTokenWithConnectionNameFromData() {
    // Setup: initiate challenge, mock token exchange
    var challenge = setupChallenge();
    mockTokenExchange("auth_code", "access_tok", "refresh_tok", 3600, "email");
    mockIdentityExtraction("ext-id-1", "user@example.com", "Test User");

    var data = Map.<String, Object>of(
        "code", "auth_code",
        "connectionName", "work");
    provider.verify(challenge, data);

    var stored = tokenStore.findByName("actor1", "google", "tenant1", "work");
    assertTrue(stored.isPresent());
    assertEquals("work", stored.get().name());
    assertFalse(stored.get().isDefault());
}
```

- [ ] **Step 3: Run test to verify it fails**

Expected: FAIL — token stored with name="default", not "work"

- [ ] **Step 4: Implement — read connectionName from data map**

In `AbstractOAuthAuthenticationProvider.verify()`, replace the `tokenStore.store(...)` call (around line 148):

```java
String connName = data.containsKey("connectionName")
    ? String.valueOf(data.get("connectionName")) : "default";
boolean isDefault = "default".equals(connName);

tokenStore.store(new OAuthTokenRecord(
    actorId, tenancyId, method(),
    tokens.accessToken(), tokens.refreshToken(),
    grantedScopes,
    tokens.expiresIn() > 0
    ? Instant.now().plusSeconds(tokens.expiresIn())
    : null,
    Instant.now(),
    connName, isDefault));
```

- [ ] **Step 5: Write test — verify defaults to "default" when connectionName absent**

```java
@Test
void verify_defaultsToDefaultNameWhenNoConnectionName() {
    var challenge = setupChallenge();
    mockTokenExchange("auth_code", "access_tok", "refresh_tok", 3600, "email");
    mockIdentityExtraction("ext-id-1", "user@example.com", "Test User");

    var data = Map.<String, Object>of("code", "auth_code");
    provider.verify(challenge, data);

    var stored = tokenStore.findByActorId("actor1", "google", "tenant1");
    assertTrue(stored.isPresent());
    assertEquals("default", stored.get().name());
    assertTrue(stored.get().isDefault());
}
```

- [ ] **Step 6: Run all tests to verify they pass**

Run: `mvn --batch-mode test -pl authn-social-core -f ~/claude/casehub/platform/pom.xml`
Expected: PASS

- [ ] **Step 7: Commit**

```bash
git -C ~/claude/casehub/platform add authn-social-core/
git -C ~/claude/casehub/platform commit -m "feat: read connectionName from OAuth verify data map

Stores OAuthTokenRecord with caller-specified name and isDefault.
Defaults to name='default', isDefault=true when absent — backward
compatible.

Refs casehubio/casehub-pages#832

Co-Authored-By: Claude Opus 4.6 (1M context) <noreply@anthropic.com>"
```

## Batch 2: Pages backend — named disconnect and callback

### Task 3: Add named disconnect endpoint to ConnectionResource

**Files:**
- Modify: `examples/server/src/main/java/io/casehub/pages/examples/ConnectionResource.java`
- Test: `examples/server/src/test/java/io/casehub/pages/examples/ConnectionResourceTest.java` (create if needed)

**Interfaces:**
- Consumes: `ServiceConnectionProvider.disconnect(actorId, provider, tenancyId, connectionName)`
- Produces: `POST /connections/disconnect/{provider}/{name}` endpoint

- [ ] **Step 1: Write failing test — disconnect by name**

```java
@Test
void disconnectByName_deletesOnlyNamedConnection() {
    // Store two connections for the same provider
    tokenStore.store(new OAuthTokenRecord(
        AuthnProducer.ACTOR_ID, AuthnProducer.TENANCY_ID, "google",
        "access1", "refresh1", Set.of("email"), null, Instant.now(), "default", true));
    tokenStore.store(new OAuthTokenRecord(
        AuthnProducer.ACTOR_ID, AuthnProducer.TENANCY_ID, "google",
        "access2", "refresh2", Set.of("email"), null, Instant.now(), "work", false));

    given().post("/connections/disconnect/google/work")
        .then().statusCode(200);

    var remaining = tokenStore.findAllForProvider(
        AuthnProducer.ACTOR_ID, "google", AuthnProducer.TENANCY_ID);
    assertEquals(1, remaining.size());
    assertEquals("default", remaining.get(0).name());
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `mvn --batch-mode test -pl examples/server -Dtest=ConnectionResourceTest#disconnectByName_deletesOnlyNamedConnection -f pom.xml`
Expected: FAIL — 404, endpoint doesn't exist

- [ ] **Step 3: Add disconnectByName endpoint**

```java
@POST
@Path("/disconnect/{provider}/{name}")
public java.util.Map<String, Object> disconnectByName(
        @PathParam("provider") String provider,
        @PathParam("name") String name) {
    authnService.connectionProvider().disconnect(
        AuthnProducer.ACTOR_ID, provider, AuthnProducer.TENANCY_ID, name);
    return java.util.Map.of();
}
```

- [ ] **Step 4: Run test to verify it passes**

Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add examples/server/
git commit -m "feat: add named disconnect endpoint

POST /connections/disconnect/{provider}/{name} deletes a specific named
connection. Existing /disconnect/{provider} still deletes the default.

Refs #832

Co-Authored-By: Claude Opus 4.6 (1M context) <noreply@anthropic.com>"
```

### Task 4: Pass connectionName through OAuth callback

**Files:**
- Modify: `examples/server/src/main/java/io/casehub/pages/examples/SocialAuthResource.java`

**Interfaces:**
- Consumes: `AuthnService.createSession(method, challengeId, data)` — `data` map gains `"connectionName"` key
- Produces: `CallbackRequest.connectionName` field, passed through data map to platform

- [ ] **Step 1: Write failing test — callback stores with connection name**

```java
@Test
void callback_passesConnectionNameToDataMap() {
    // Initiate OAuth flow
    var authResponse = given().get("/social-auth/authorize/mock-google")
        .then().statusCode(200)
        .extract().as(SocialAuthResource.AuthorizeResponse.class);

    // Complete with connectionName
    given().contentType("application/json")
        .body(Map.of(
            "provider", "mock-google",
            "code", "mock-code",
            "state", authResponse.state(),
            "connectionName", "personal"))
        .post("/social-auth/callback")
        .then().statusCode(200);

    var stored = tokenStore.findByName(
        AuthnProducer.ACTOR_ID, "mock-google", AuthnProducer.TENANCY_ID, "personal");
    assertTrue(stored.isPresent());
    assertEquals("personal", stored.get().name());
}
```

- [ ] **Step 2: Run test to verify it fails**

Expected: FAIL — token stored with name="default" because connectionName not passed through

- [ ] **Step 3: Update CallbackRequest and callback method**

Update the `CallbackRequest` record to include `connectionName`:

```java
public record CallbackRequest(String provider, String code, String state,
                               String connectionName) {}
```

Update `callback()` to pass `connectionName` in the data map:

```java
@POST
@Path("/callback")
@Consumes(MediaType.APPLICATION_JSON)
public jakarta.ws.rs.core.Response callback(CallbackRequest request) {
    var data = new java.util.HashMap<String, Object>();
    data.put("code", request.code());
    if (request.connectionName() != null && !request.connectionName().isBlank()) {
        data.put("connectionName", request.connectionName());
    }
    var tokens = authnService.createSession(
        request.provider(), request.state(), data);
    var expiresAt = Instant.now().plusSeconds(tokens.expiresInSeconds());
    return jakarta.ws.rs.core.Response.ok(new SessionTokenResponse(
        tokens.accessToken(), expiresAt.toString(), tokens.refreshToken())).build();
}
```

- [ ] **Step 4: Run test to verify it passes**

Expected: PASS

- [ ] **Step 5: Run full backend tests**

Run: `mvn --batch-mode test -f examples/server/pom.xml`
Expected: PASS — existing tests unaffected (connectionName is null/absent, defaults to "default")

- [ ] **Step 6: Commit**

```bash
git add examples/server/
git commit -m "feat: pass connectionName through OAuth callback to platform

CallbackRequest gains connectionName field. When present, included in
the data map so AbstractOAuthAuthenticationProvider stores the token
with the specified name.

Refs #832

Co-Authored-By: Claude Opus 4.6 (1M context) <noreply@anthropic.com>"
```

## Batch 3: TypeScript types and controller wiring

### Task 5: Add name and isDefault to ServiceConnection type

**Files:**
- Modify: `packages/pages-auth/src/types/connection.ts`

**Interfaces:**
- Produces: `ServiceConnection.name: string`, `ServiceConnection.isDefault: boolean` — consumed by all downstream tasks

- [ ] **Step 1: Add fields to ServiceConnection interface**

```typescript
export interface ServiceConnection {
  readonly provider: string;
  readonly status: ServiceConnectionStatus;
  readonly grantedScopes: readonly string[];
  readonly missingScopes: readonly string[];
  readonly connectedAt: string | null;
  readonly name: string;
  readonly isDefault: boolean;
}
```

- [ ] **Step 2: Run build to check for type errors**

Run: `yarn build` from repo root.
Expected: May surface type errors in test files that construct `ServiceConnection` objects without `name`/`isDefault`. Fix those by adding defaults.

- [ ] **Step 3: Fix any test fixtures that construct ServiceConnection**

Search for test files that create `ServiceConnection` objects. Add `name: 'default', isDefault: true` to each fixture.

Use `ide_search_text` to find all `ServiceConnection` object literals across test files.

- [ ] **Step 4: Run build and tests**

Run: `yarn build && yarn test`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add packages/pages-auth/
git commit -m "feat: add name and isDefault to ServiceConnection type

Matches platform ServiceConnection record fields added in
platform#1176.

Refs #832

Co-Authored-By: Claude Opus 4.6 (1M context) <noreply@anthropic.com>"
```

### Task 6: Wire connectionName through AuthController

**Files:**
- Modify: `packages/pages-auth/src/controllers/auth-controller.ts`
- Modify: `packages/pages-auth/src/controllers/auth-controller.test.ts`

**Interfaces:**
- Consumes: `ServiceConnection.name` from types
- Produces: `handleConnect` accepts `connectionName`, `completeOAuth` passes it in callback body, `handleDisconnect` calls named endpoint, `handleCredentialDelete` passes connection name

- [ ] **Step 1: Write failing test — connect with connectionName passes it in callback**

```typescript
it('passes connectionName in OAuth callback body', async () => {
    fetchMock.get('/social-auth/authorize/google', {
      authorizationUrl: 'https://auth.example.com', state: 'state123' });
    fetchMock.post('/social-auth/callback', {
      accessToken: 'tok', expiresAt: '2026-12-31', refreshToken: 'ref' });

    // Simulate connect with connectionName
    emitPagesEvent(element, AuthTopics.CONNECT, {
      provider: 'google', connectionName: 'work' });

    // After OAuth completes, verify callback body includes connectionName
    await waitForFetch('/social-auth/callback');
    const callBody = JSON.parse(fetchMock.lastCall('/social-auth/callback')![1]!.body as string);
    expect(callBody.connectionName).toBe('work');
});
```

- [ ] **Step 2: Run test to verify it fails**

Run: `yarn test --filter pages-auth`
Expected: FAIL — connectionName not in callback body

- [ ] **Step 3: Update handleConnect to accept and pass connectionName**

Update `handleConnect` to extract `connectionName` from payload:

```typescript
private async handleConnect(
    payload: { provider: string; connectionName?: string }, el: Element,
): Promise<void> {
    await this.withLoading(el, async () => {
        const { authorizationUrl, state } = await this.fetchJson<AuthorizeResponse>(
            `/social-auth/authorize/${encodeURIComponent(payload.provider)}`);
        const result = await this.oauthFlow.start({
            authorizationUrl, state,
            expectedOrigin: this.expectedOrigin, redirectFallback: false });
        await this.completeOAuth(
            payload.provider, result.code, result.state, el, payload.connectionName);
        await this.refresh();
    });
}
```

Update `completeOAuth` to accept and pass `connectionName`:

```typescript
private async completeOAuth(
    provider: string, code: string, state: string,
    el: Element, connectionName?: string,
): Promise<void> {
    const body: Record<string, unknown> = { provider, code, state };
    if (connectionName) body.connectionName = connectionName;
    const session = await this.postJson<AuthSessionCreatedDetail>(
        '/social-auth/callback', body);
    emitPagesEvent(el, 'auth.session-created', session);
}
```

- [ ] **Step 4: Run test to verify it passes**

Expected: PASS

- [ ] **Step 5: Write failing test — disconnect with connectionName calls named endpoint**

```typescript
it('calls named disconnect endpoint when connectionName provided', async () => {
    fetchMock.post('/connections/disconnect/google/work', {});

    emitPagesEvent(element, AuthTopics.DISCONNECT, {
      provider: 'google', connectionName: 'work' });

    await waitForFetch('/connections/disconnect/google/work');
    expect(fetchMock.called('/connections/disconnect/google/work')).toBe(true);
});
```

- [ ] **Step 6: Update handleDisconnect**

```typescript
private async handleDisconnect(
    payload: { provider: string; connectionName?: string }, el: Element,
): Promise<void> {
    await this.withLoading(el, async () => {
        const providerEnc = encodeURIComponent(payload.provider);
        const path = payload.connectionName
            ? `/connections/disconnect/${providerEnc}/${encodeURIComponent(payload.connectionName)}`
            : `/connections/disconnect/${providerEnc}`;
        await this.postJson(path, {});
        await this.refresh();
    });
}
```

- [ ] **Step 7: Run test to verify it passes**

Expected: PASS

- [ ] **Step 8: Update handleCredentialDelete for OAuth**

Change the `kind === 'oauth'` branch to pass `connectionName`:

```typescript
private async handleCredentialDelete(
    payload: { provider?: string; credentialId?: string; kind?: string; connectionName?: string },
    el: Element,
): Promise<void> {
    await this.withLoading(el, async () => {
        if (payload.kind === 'oauth' && payload.provider) {
            const providerEnc = encodeURIComponent(payload.provider);
            const path = payload.connectionName
                ? `/connections/disconnect/${providerEnc}/${encodeURIComponent(payload.connectionName)}`
                : `/connections/disconnect/${providerEnc}`;
            await this.postJson(path, {});
        } else if (payload.credentialId) {
            await this.deleteJson(`/credentials/revoke/${encodeURIComponent(payload.credentialId)}`);
        }
        await this.refresh();
    });
}
```

Also update `handleConsent` to pass through `connectionName` the same way as `handleConnect`.

- [ ] **Step 9: Run all auth controller tests**

Run: `yarn test --filter pages-auth`
Expected: PASS

- [ ] **Step 10: Commit**

```bash
git add packages/pages-auth/
git commit -m "feat: wire connectionName through AuthController

handleConnect and completeOAuth pass connectionName in callback body.
handleDisconnect and handleCredentialDelete call the named disconnect
endpoint when connectionName is present.

Refs #832

Co-Authored-By: Claude Opus 4.6 (1M context) <noreply@anthropic.com>"
```

## Batch 4: UI — connection name display and name prompt

### Task 7: Display connection name on credential rows

**Files:**
- Modify: `packages/pages-auth/src/primitives/credential-row.ts`
- Modify: `packages/pages-auth/src/primitives/credential-row.test.ts`

**Interfaces:**
- Consumes: `ServiceConnection.name` from types, `ProviderCredential.providerId` for fallback display name
- Produces: visible connection name in OAuth credential rows

- [ ] **Step 1: Write failing test — renders user-given name**

```typescript
it('renders user-given connection name for OAuth entry', async () => {
    const el = await fixture<PagesCredentialRow>(html`<pages-credential-row></pages-credential-row>`);
    el.entry = {
        kind: 'oauth', providerId: 'google',
        connection: {
            provider: 'google', status: 'CONNECTED',
            grantedScopes: ['email'], missingScopes: [],
            connectedAt: '2026-12-01', name: 'Work', isDefault: false }
    };
    await el.updateComplete;

    const nameEl = el.shadowRoot!.querySelector('.name');
    expect(nameEl?.textContent?.trim()).toBe('Work');
});
```

- [ ] **Step 2: Write failing test — renders provider name when "default"**

```typescript
it('renders provider id as name when connection name is default', async () => {
    const el = await fixture<PagesCredentialRow>(html`<pages-credential-row></pages-credential-row>`);
    el.entry = {
        kind: 'oauth', providerId: 'google',
        connection: {
            provider: 'google', status: 'CONNECTED',
            grantedScopes: ['email'], missingScopes: [],
            connectedAt: '2026-12-01', name: 'default', isDefault: true }
    };
    await el.updateComplete;

    const nameEl = el.shadowRoot!.querySelector('.name');
    expect(nameEl?.textContent?.trim()).toBe('google');
});
```

- [ ] **Step 3: Run tests to verify they fail**

Expected: FAIL — no `.name` element rendered in OAuth rows

- [ ] **Step 4: Update renderOAuth to show connection name**

```typescript
private renderOAuth(conn: ServiceConnection) {
    const displayName = conn.name === 'default'
        ? (this.entry?.providerId ?? conn.provider)
        : conn.name;
    const statusLabel = { CONNECTED: 'Connected', PARTIAL: 'Partial', DISCONNECTED: 'Disconnected' }[conn.status];
    const actionLabel = { CONNECTED: 'Disconnect', PARTIAL: 'Grant Access', DISCONNECTED: 'Connect' }[conn.status];
    const badgeStyle = {
        CONNECTED: { bg: 'var(--pages-success-3, rgba(40,167,69,0.15))', fg: 'var(--pages-success-11, #155724)' },
        PARTIAL: { bg: 'var(--pages-warning-3, rgba(255,193,7,0.15))', fg: 'var(--pages-warning-11, #856404)' },
        DISCONNECTED: { bg: 'var(--pages-neutral-3, rgba(108,117,125,0.15))', fg: 'var(--pages-neutral-11, #495057)' },
    }[conn.status];

    return html`
      <span class="name">${displayName}</span>
      <span class="badge" style="background:${badgeStyle?.bg};color:${badgeStyle?.fg}">${statusLabel}</span>
      ${conn.connectedAt ? html`<span class="date">${formatDate(conn.connectedAt)}</span>` : nothing}
      <button class="action-btn" ?disabled=${this.loading} @click=${() => this.handleOAuthAction(conn)}>
        ${actionLabel}
      </button>
      <button class="delete-btn" ?disabled=${this.loading} aria-label="Delete OAuth credential"
              @click=${() => this.handleDeleteOAuth(conn)}>Delete</button>
      ${this.error ? html`<span class="error" role="alert">${this.error}</span>` : nothing}
    `;
}
```

- [ ] **Step 5: Update handleDeleteOAuth to pass connection name**

```typescript
private handleDeleteOAuth(conn: ServiceConnection): void {
    emitPagesEvent(this, AuthTopics.CREDENTIAL_DELETE, {
        provider: conn.provider, kind: 'oauth', connectionName: conn.name });
}
```

- [ ] **Step 6: Update handleOAuthAction to pass connection name**

```typescript
private handleOAuthAction(conn: ServiceConnection): void {
    const { status, provider, name: connectionName } = conn;
    switch (status) {
        case 'CONNECTED':
            emitPagesEvent(this, AuthTopics.DISCONNECT, { provider, connectionName });
            break;
        case 'PARTIAL':
            emitPagesEvent(this, AuthTopics.CONSENT, {
                provider, connectionName, missingScopes: [...conn.missingScopes] });
            break;
        case 'DISCONNECTED':
            emitPagesEvent(this, AuthTopics.CONNECT, { provider, connectionName });
            break;
    }
}
```

- [ ] **Step 7: Update aria-label for OAuth entries to include name**

```typescript
if (this.entry.kind === 'oauth') {
    const displayName = this.entry.connection.name === 'default'
        ? this.entry.providerId
        : this.entry.connection.name;
    this.setAttribute('aria-label', `OAuth: ${displayName}`);
}
```

- [ ] **Step 8: Run tests to verify they pass**

Run: `yarn test --filter pages-auth`
Expected: PASS

- [ ] **Step 9: Commit**

```bash
git add packages/pages-auth/
git commit -m "feat: display connection name on OAuth credential rows

Shows user-given name, or provider id when name is 'default'.
Delete and action events include connectionName for named operations.

Refs #832

Co-Authored-By: Claude Opus 4.6 (1M context) <noreply@anthropic.com>"
```

### Task 8: Name prompt on "+ OAuth" when credentials exist

**Files:**
- Modify: `packages/pages-auth/src/primitives/provider-status-row.ts`
- Modify: `packages/pages-auth/src/primitives/provider-status-row.test.ts`

**Interfaces:**
- Consumes: `ProviderRow.credentials` to detect existing OAuth entries
- Produces: inline name input before `CONNECT` event when OAuth credentials already exist

- [ ] **Step 1: Write failing test — shows name input when OAuth credentials exist**

```typescript
it('shows name input on +OAuth when provider already has OAuth credentials', async () => {
    const el = await fixture<PagesProviderStatusRow>(html`<pages-provider-status-row></pages-provider-status-row>`);
    el.providerRow = {
        config: { providerId: 'google', displayName: 'Google', type: 'oauth',
                  scopes: new Set(['email']), configured: true, setupInfo: null, credentials: null },
        providerId: 'google', displayName: 'Google',
        credentials: [{
            kind: 'oauth', providerId: 'google',
            connection: { provider: 'google', status: 'CONNECTED',
                grantedScopes: ['email'], missingScopes: [],
                connectedAt: '2026-12-01', name: 'default', isDefault: true }
        }],
    };
    await el.updateComplete;

    const addBtn = el.shadowRoot!.querySelector('.add-btn') as HTMLButtonElement;
    addBtn.click();
    await el.updateComplete;

    const nameInput = el.shadowRoot!.querySelector('.oauth-name-input') as HTMLInputElement;
    expect(nameInput).toBeTruthy();
});
```

- [ ] **Step 2: Write failing test — fires CONNECT with connectionName after name entered**

```typescript
it('fires CONNECT with connectionName when name entered and saved', async () => {
    // ... setup providerRow with existing OAuth credential (same as above)
    const events: CustomEvent[] = [];
    el.addEventListener('pages-event', (e) => events.push(e as CustomEvent));

    // Click + OAuth, enter name, click Save
    const addBtn = el.shadowRoot!.querySelector('.add-btn') as HTMLButtonElement;
    addBtn.click();
    await el.updateComplete;

    const nameInput = el.shadowRoot!.querySelector('.oauth-name-input') as HTMLInputElement;
    nameInput.value = 'Work';
    nameInput.dispatchEvent(new Event('input'));
    await el.updateComplete;

    const saveBtn = el.shadowRoot!.querySelector('.oauth-save-btn') as HTMLButtonElement;
    saveBtn.click();
    await el.updateComplete;

    const connectEvent = events.find(e => e.detail.topic === AuthTopics.CONNECT);
    expect(connectEvent).toBeTruthy();
    expect(connectEvent!.detail.payload.connectionName).toBe('Work');
});
```

- [ ] **Step 3: Write failing test — fires CONNECT directly when no existing OAuth credentials**

```typescript
it('fires CONNECT directly on +OAuth when no existing OAuth credentials', async () => {
    // ... setup providerRow with no credentials
    const events: CustomEvent[] = [];
    el.addEventListener('pages-event', (e) => events.push(e as CustomEvent));

    const addBtn = el.shadowRoot!.querySelector('.add-btn') as HTMLButtonElement;
    addBtn.click();
    await el.updateComplete;

    // No name input shown — CONNECT fired directly
    const nameInput = el.shadowRoot!.querySelector('.oauth-name-input');
    expect(nameInput).toBeNull();
    const connectEvent = events.find(e => e.detail.topic === AuthTopics.CONNECT);
    expect(connectEvent).toBeTruthy();
    expect(connectEvent!.detail.payload.connectionName).toBeUndefined();
});
```

- [ ] **Step 4: Run tests to verify they fail**

Expected: FAIL

- [ ] **Step 5: Add state for OAuth name prompt**

Add state properties:

```typescript
@state() private _showOAuthNameInput = false;
@state() private _oauthName = '';
```

- [ ] **Step 6: Update "+ OAuth" button click handler**

In `renderUnified`, change the "+ OAuth" button to check for existing OAuth credentials:

```typescript
${oauthConfigured ? html`
    <button class="add-btn" @click=${() => this.handleAddOAuth(row)}>+ OAuth</button>
` : nothing}
```

Add handler method:

```typescript
private handleAddOAuth(row: ProviderRow): void {
    const hasExistingOAuth = row.credentials.some(c => c.kind === 'oauth');
    if (hasExistingOAuth) {
        this._showOAuthNameInput = true;
        this._oauthName = '';
    } else {
        emitPagesEvent(this, AuthTopics.CONNECT, { provider: row.providerId });
    }
}
```

- [ ] **Step 7: Render inline name input**

Add after the "+ OAuth" / "+ Token" buttons, before the credential list:

```typescript
${this._showOAuthNameInput ? html`
    <div class="paste-form">
        <label>Connection Name</label>
        <input type="text" class="oauth-name-input" placeholder="e.g. Work, Personal"
               .value=${this._oauthName}
               @input=${(e: Event) => { this._oauthName = (e.target as HTMLInputElement).value; }} />
        <div class="paste-actions">
            <button class="method-btn oauth-save-btn"
                    ?disabled=${!this._oauthName.trim()}
                    @click=${() => this.submitOAuthWithName(row)}>Connect</button>
            <button class="method-btn"
                    @click=${() => { this._showOAuthNameInput = false; }}>Cancel</button>
        </div>
    </div>
` : nothing}
```

Note: `row` must be passed through — capture it in a closure or pass as parameter. The `renderUnified` method already has `row` in scope; use `this.providerRow` or bind it.

Add submit method:

```typescript
private submitOAuthWithName(row: ProviderRow): void {
    const name = this._oauthName.trim();
    if (!name) return;
    emitPagesEvent(this, AuthTopics.CONNECT, {
        provider: row.providerId, connectionName: name });
    this._showOAuthNameInput = false;
    this._oauthName = '';
}
```

- [ ] **Step 8: Run tests to verify they pass**

Run: `yarn test --filter pages-auth`
Expected: PASS

- [ ] **Step 9: Run full build and test suite**

Run: `yarn build && yarn test`
Expected: PASS

- [ ] **Step 10: Commit**

```bash
git add packages/pages-auth/
git commit -m "feat: prompt for connection name on +OAuth when credentials exist

Shows inline name input when clicking +OAuth for a provider that already
has OAuth credentials. First connection goes straight to OAuth flow
without prompting.

Refs #832

Co-Authored-By: Claude Opus 4.6 (1M context) <noreply@anthropic.com>"
```

## References

- `2026-12-19-named-oauth-connections-design.md` — design spec this plan implements
- `ServiceConnectionProviderCore.java:59-75` — listConnections deduplication bug
- `AbstractOAuthAuthenticationProvider.java:148-155` — token storage in OAuth verify
- `ConnectionResource.java:55-60` — existing listConnections endpoint
- `SocialAuthResource.java:39-46` — existing OAuth callback endpoint
- `auth-controller.ts:266-279` — handleConnect flow
- `auth-controller.ts:425-437` — completeOAuth
- `credential-row.ts:121-139` — renderOAuth
- `provider-status-row.ts:286-311` — renderUnified "+ OAuth" handler
- `connection.ts` — ServiceConnection TS type
- GitHub #832 — focal issue

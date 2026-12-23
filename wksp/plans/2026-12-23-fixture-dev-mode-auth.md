# Fixture Dev Mode Auth + Per-User Credential Store Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use
> subagent-driven-development (recommended) or executing-plans to
> implement this plan task-by-task. Each task follows TDD
> (test-driven-development) and uses ide-tooling for structural
> editing. Steps use checkbox (`- [ ]`) syntax for tracking.

**Spec:** `docs/specs/issue-459-fixture-dev-mode-auth/2026-12-23-fixture-dev-mode-auth-design.md`
**Focal issue:** #459 — Fixture dev mode auth + per-user credential store
**Issue group:** #459

**Goal:** Replace the fixture's MockCurrentPrincipal with JWT-backed dev auth and wire file-backed credential stores so credentials are partitioned by user identity.

**Architecture:** Add `casehub-pages-auth` for JWT dev-auth. Create `FixtureCurrentPrincipal` modelled on chat-app's pattern. Implement `FileBackedStaticCredentialStore` and `FileBackedOAuthTokenStore` with JSON persistence under `~/.casehub/fixture/credentials/`. Fix `OAuthConsentService.storeToken()` to use `CurrentPrincipal` instead of hardcoded "system". Gate the fixture dashboard behind `pages-dev-auth` login overlay.

**Tech Stack:** Java 21, Quarkus 3.39.3, SmallRye JWT, Jackson JSON, Pages web components (esbuild bundle)

## Global Constraints

- Quarkus `3.39.3`, casehub `0.4-SNAPSHOT`
- `casehub-pages-auth` provides `DevAuthResource` — do not reimplement
- Credential config ownership protocol: credentials passed at call time, not held on shared clients
- SPI identifier naming: use `id()`, not `connectorId()` etc.
- File storage under `~/.casehub/fixture/credentials/` — no database
- `@UnlessBuildProfile("prod")` on dev auth — intentional, fixture is dev-only

---

## Batch 1: Authentication wiring

### Task 1: FixtureCurrentPrincipal + pages-auth dependency

**Files:**
- Modify: `connector-test-fixture/pom.xml` — add `casehub-pages-auth` dependency
- Create: `connector-test-fixture/src/main/java/io/casehub/connectors/fixture/FixtureCurrentPrincipal.java`
- Modify: `connector-test-fixture/src/main/java/io/casehub/connectors/fixture/FixtureBeans.java:57-62` — remove MockCurrentPrincipal producer
- Modify: `connector-test-fixture/src/main/resources/application.properties` — add JWT + auth config
- Test: `connector-test-fixture/src/test/java/io/casehub/connectors/fixture/FixtureCurrentPrincipalTest.java`

**Interfaces:**
- Consumes: `CurrentPrincipal` SPI from `casehub-platform-api` (`actorId()`, `tenancyId()`, `groups()`, `isCrossTenantAdmin()`)
- Produces: `FixtureCurrentPrincipal` CDI bean (`@ApplicationScoped`, reads from `SecurityIdentity`)

- [ ] **Step 1: Write failing test for FixtureCurrentPrincipal**

```java
package io.casehub.connectors.fixture;

import io.casehub.platform.api.identity.CurrentPrincipal;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.enterprise.inject.Instance;
import org.junit.jupiter.api.Test;

import java.security.Principal;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class FixtureCurrentPrincipalTest {

    @Test
    void authenticatedUser_returnsSubjectAsActorId() {
        var identity = mock(SecurityIdentity.class);
        when(identity.isAnonymous()).thenReturn(false);
        var principal = mock(Principal.class);
        when(principal.getName()).thenReturn("alice");
        when(identity.getPrincipal()).thenReturn(principal);
        when(identity.getRoles()).thenReturn(Set.of("user"));

        @SuppressWarnings("unchecked")
        var instance = (Instance<SecurityIdentity>) mock(Instance.class);
        when(instance.isResolvable()).thenReturn(true);
        when(instance.get()).thenReturn(identity);

        var cp = new FixtureCurrentPrincipal(instance);

        assertThat(cp.actorId()).isEqualTo("alice");
        assertThat(cp.groups()).containsExactly("user");
        assertThat(cp.isCrossTenantAdmin()).isFalse();
    }

    @Test
    void noIdentity_returnsAnonymous() {
        @SuppressWarnings("unchecked")
        var instance = (Instance<SecurityIdentity>) mock(Instance.class);
        when(instance.isResolvable()).thenReturn(false);

        var cp = new FixtureCurrentPrincipal(instance);

        assertThat(cp.actorId()).isEqualTo("anonymous");
        assertThat(cp.groups()).isEmpty();
    }

    @Test
    void anonymousIdentity_returnsAnonymous() {
        var identity = mock(SecurityIdentity.class);
        when(identity.isAnonymous()).thenReturn(true);

        @SuppressWarnings("unchecked")
        var instance = (Instance<SecurityIdentity>) mock(Instance.class);
        when(instance.isResolvable()).thenReturn(true);
        when(instance.get()).thenReturn(identity);

        var cp = new FixtureCurrentPrincipal(instance);

        assertThat(cp.actorId()).isEqualTo("anonymous");
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `mvn test -pl connector-test-fixture -Dtest=FixtureCurrentPrincipalTest -Dsurefire.failIfNoSpecifiedTests=false`
Expected: Compilation error — `FixtureCurrentPrincipal` class not found

- [ ] **Step 3: Implement FixtureCurrentPrincipal**

```java
package io.casehub.connectors.fixture;

import io.casehub.platform.api.identity.CurrentPrincipal;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;

import java.util.Collections;
import java.util.Set;

@ApplicationScoped
public class FixtureCurrentPrincipal implements CurrentPrincipal {

    private static final String DEFAULT_TENANT = "fixture";

    private final Instance<SecurityIdentity> identityInstance;

    @Inject
    public FixtureCurrentPrincipal(Instance<SecurityIdentity> identityInstance) {
        this.identityInstance = identityInstance;
    }

    private SecurityIdentity identity() {
        try {
            if (identityInstance.isResolvable()) {
                var id = identityInstance.get();
                id.isAnonymous();
                return id;
            }
        } catch (Exception e) {
            return null;
        }
        return null;
    }

    @Override
    public String actorId() {
        var id = identity();
        return (id != null && !id.isAnonymous()) ? id.getPrincipal().getName() : "anonymous";
    }

    @Override
    public Set<String> groups() {
        var id = identity();
        return (id != null && !id.isAnonymous()) ? id.getRoles() : Collections.emptySet();
    }

    @Override
    public String tenancyId() {
        return DEFAULT_TENANT;
    }

    @Override
    public boolean isCrossTenantAdmin() {
        return false;
    }
}
```

- [ ] **Step 4: Remove MockCurrentPrincipal producer from FixtureBeans**

In `FixtureBeans.java`, delete the `currentPrincipal()` producer method (lines 57-62). `FixtureCurrentPrincipal` is `@ApplicationScoped` so CDI discovers it automatically.

- [ ] **Step 5: Add casehub-pages-auth dependency to pom.xml**

Add to `connector-test-fixture/pom.xml` in the dependencies section:

```xml
<!-- Dev mode JWT auth (login endpoint + SmallRye JWT) -->
<dependency>
    <groupId>io.casehub</groupId>
    <artifactId>casehub-pages-auth</artifactId>
    <version>${project.version}</version>
</dependency>
```

- [ ] **Step 6: Add JWT and auth config to application.properties**

Append to `connector-test-fixture/src/main/resources/application.properties`:

```properties
# --- JWT dev auth (provided by casehub-pages-auth) ---
smallrye.jwt.new-token.issuer=casehub-dev
mp.jwt.verify.issuer=casehub-dev
casehub.pages.auth.default-tenant=fixture

# --- Auth permissions ---
quarkus.http.auth.permission.fixture-api.paths=/api/fixture/*
quarkus.http.auth.permission.fixture-api.policy=authenticated
quarkus.http.auth.permission.static-resources.paths=/index.html,/fixture.js,/fixture.css,/pages-bundle.js,/bundle-entry.js
quarkus.http.auth.permission.static-resources.policy=permit
quarkus.http.auth.permission.dev-auth.paths=/dev/*
quarkus.http.auth.permission.dev-auth.policy=permit
```

- [ ] **Step 7: Add mockito test dependency if not present**

Check `pom.xml` for `mockito-core` in test scope. If absent, add:

```xml
<dependency>
    <groupId>org.mockito</groupId>
    <artifactId>mockito-core</artifactId>
    <scope>test</scope>
</dependency>
```

- [ ] **Step 8: Run test to verify it passes**

Run: `mvn test -pl connector-test-fixture -Dtest=FixtureCurrentPrincipalTest`
Expected: 3 tests PASS

- [ ] **Step 9: Commit**

```bash
git add connector-test-fixture/pom.xml \
      connector-test-fixture/src/main/java/io/casehub/connectors/fixture/FixtureCurrentPrincipal.java \
      connector-test-fixture/src/main/java/io/casehub/connectors/fixture/FixtureBeans.java \
      connector-test-fixture/src/main/resources/application.properties \
      connector-test-fixture/src/test/java/io/casehub/connectors/fixture/FixtureCurrentPrincipalTest.java
git commit -m "feat(#459): replace MockCurrentPrincipal with JWT-backed FixtureCurrentPrincipal

Add casehub-pages-auth dependency for DevAuthResource (/dev/auth/login).
FixtureCurrentPrincipal reads actorId from SecurityIdentity JWT subject.
Configure SmallRye JWT issuer and HTTP auth permissions.

Refs #459"
```

---

## Batch 2: File-backed credential stores

### Task 2: FileBackedStaticCredentialStore

**Files:**
- Create: `connector-test-fixture/src/main/java/io/casehub/connectors/fixture/FileBackedStaticCredentialStore.java`
- Modify: `connector-test-fixture/src/main/java/io/casehub/connectors/fixture/FixtureBeans.java:64-85` — remove anonymous no-op StaticCredentialStore producer
- Test: `connector-test-fixture/src/test/java/io/casehub/connectors/fixture/FileBackedStaticCredentialStoreTest.java`

**Interfaces:**
- Consumes: `StaticCredentialStore` SPI, `StaticCredentialRecord` record from `casehub-platform-api`
- Produces: `FileBackedStaticCredentialStore` CDI bean (`@ApplicationScoped`) implementing full `StaticCredentialStore` SPI

- [ ] **Step 1: Write failing tests**

```java
package io.casehub.connectors.fixture;

import io.casehub.platform.api.authn.CredentialType;
import io.casehub.platform.api.authn.StaticCredentialRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class FileBackedStaticCredentialStoreTest {

    @TempDir Path tempDir;
    FileBackedStaticCredentialStore store;

    @BeforeEach
    void setUp() {
        store = new FileBackedStaticCredentialStore(tempDir);
    }

    @Test
    void storeAndFind_roundTrips() {
        var now = Instant.now();
        var record = new StaticCredentialRecord("alice", "fixture", "slack",
                "xoxb-token", CredentialType.API_KEY, now, now);
        store.store(record);

        var found = store.find("alice", "slack", "fixture");
        assertThat(found).isPresent();
        assertThat(found.get().credential()).isEqualTo("xoxb-token");
        assertThat(found.get().actorId()).isEqualTo("alice");
    }

    @Test
    void find_wrongActor_returnsEmpty() {
        var now = Instant.now();
        store.store(new StaticCredentialRecord("alice", "fixture", "slack",
                "token", CredentialType.API_KEY, now, now));

        assertThat(store.find("bob", "slack", "fixture")).isEmpty();
    }

    @Test
    void findAll_returnsAllForActor() {
        var now = Instant.now();
        store.store(new StaticCredentialRecord("alice", "fixture", "slack",
                "t1", CredentialType.API_KEY, now, now));
        store.store(new StaticCredentialRecord("alice", "fixture", "discord",
                "t2", CredentialType.API_KEY, now, now));
        store.store(new StaticCredentialRecord("bob", "fixture", "slack",
                "t3", CredentialType.API_KEY, now, now));

        assertThat(store.findAll("alice", "fixture")).hasSize(2);
        assertThat(store.findAll("bob", "fixture")).hasSize(1);
    }

    @Test
    void delete_removesCredential() {
        var now = Instant.now();
        store.store(new StaticCredentialRecord("alice", "fixture", "slack",
                "token", CredentialType.API_KEY, now, now));
        store.delete("alice", "slack", "fixture");

        assertThat(store.find("alice", "slack", "fixture")).isEmpty();
    }

    @Test
    void findAllForProvider_returnsAllNamesForProvider() {
        var now = Instant.now();
        store.store(new StaticCredentialRecord("alice", "fixture", "slack",
                "t1", CredentialType.API_KEY, now, now, null, null, "default", true));
        store.store(new StaticCredentialRecord("alice", "fixture", "slack",
                "t2", CredentialType.API_KEY, now, now, null, null, "work", false));

        assertThat(store.findAllForProvider("alice", "slack", "fixture")).hasSize(2);
    }

    @Test
    void findByName_returnsSpecificCredential() {
        var now = Instant.now();
        store.store(new StaticCredentialRecord("alice", "fixture", "slack",
                "t1", CredentialType.API_KEY, now, now, null, null, "default", true));
        store.store(new StaticCredentialRecord("alice", "fixture", "slack",
                "t2", CredentialType.API_KEY, now, now, null, null, "work", false));

        var found = store.findByName("alice", "slack", "fixture", "work");
        assertThat(found).isPresent();
        assertThat(found.get().credential()).isEqualTo("t2");
    }

    @Test
    void persistence_surviveNewInstance() {
        var now = Instant.now();
        store.store(new StaticCredentialRecord("alice", "fixture", "slack",
                "token", CredentialType.API_KEY, now, now));

        var store2 = new FileBackedStaticCredentialStore(tempDir);
        assertThat(store2.find("alice", "slack", "fixture")).isPresent();
    }
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `mvn test -pl connector-test-fixture -Dtest=FileBackedStaticCredentialStoreTest -Dsurefire.failIfNoSpecifiedTests=false`
Expected: Compilation error — class not found

- [ ] **Step 3: Implement FileBackedStaticCredentialStore**

```java
package io.casehub.connectors.fixture;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.casehub.platform.api.authn.CredentialType;
import io.casehub.platform.api.authn.StaticCredentialRecord;
import io.casehub.platform.api.authn.StaticCredentialStore;
import jakarta.enterprise.context.ApplicationScoped;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.logging.Logger;

@ApplicationScoped
public class FileBackedStaticCredentialStore implements StaticCredentialStore {

    private static final Logger LOG = Logger.getLogger(FileBackedStaticCredentialStore.class.getName());
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule());

    private final Path baseDir;

    public FileBackedStaticCredentialStore() {
        this(Path.of(System.getProperty("user.home"), ".casehub", "fixture", "credentials", "static"));
    }

    FileBackedStaticCredentialStore(Path baseDir) {
        this.baseDir = baseDir;
    }

    private Path providerFile(String actorId, String provider) {
        return baseDir.resolve(actorId).resolve(provider + ".json");
    }

    private synchronized List<StaticCredentialRecord> readRecords(String actorId, String provider) {
        Path file = providerFile(actorId, provider);
        if (!Files.exists(file)) return new ArrayList<>();
        try {
            return new ArrayList<>(MAPPER.readValue(file.toFile(),
                    new TypeReference<List<StaticCredentialRecord>>() {}));
        } catch (IOException e) {
            LOG.warning("Failed to read " + file + ": " + e.getMessage());
            return new ArrayList<>();
        }
    }

    private synchronized void writeRecords(String actorId, String provider,
                                            List<StaticCredentialRecord> records) {
        Path file = providerFile(actorId, provider);
        try {
            Files.createDirectories(file.getParent());
            if (records.isEmpty()) {
                Files.deleteIfExists(file);
            } else {
                MAPPER.writerWithDefaultPrettyPrinter().writeValue(file.toFile(), records);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public synchronized void store(StaticCredentialRecord record) {
        var records = readRecords(record.actorId(), record.provider());
        records.removeIf(r -> r.name().equals(record.name())
                && r.tenancyId().equals(record.tenancyId()));
        records.add(record);
        writeRecords(record.actorId(), record.provider(), records);
    }

    @Override
    public Optional<StaticCredentialRecord> find(String actorId, String provider, String tenancyId) {
        return readRecords(actorId, provider).stream()
                .filter(r -> r.tenancyId().equals(tenancyId))
                .filter(r -> r.isDefault())
                .findFirst();
    }

    @Override
    public List<StaticCredentialRecord> findAll(String actorId, String tenancyId) {
        List<StaticCredentialRecord> result = new ArrayList<>();
        Path actorDir = baseDir.resolve(actorId);
        if (!Files.exists(actorDir)) return result;
        try (var files = Files.list(actorDir)) {
            files.filter(f -> f.toString().endsWith(".json")).forEach(f -> {
                String provider = f.getFileName().toString().replace(".json", "");
                readRecords(actorId, provider).stream()
                        .filter(r -> r.tenancyId().equals(tenancyId))
                        .forEach(result::add);
            });
        } catch (IOException e) {
            LOG.warning("Failed to list credentials for " + actorId + ": " + e.getMessage());
        }
        return result;
    }

    @Override
    public void delete(String actorId, String provider, String tenancyId) {
        var records = readRecords(actorId, provider);
        records.removeIf(r -> r.tenancyId().equals(tenancyId));
        writeRecords(actorId, provider, records);
    }

    @Override
    public Optional<StaticCredentialRecord> findByName(String actorId, String provider,
                                                        String tenancyId, String name) {
        return readRecords(actorId, provider).stream()
                .filter(r -> r.tenancyId().equals(tenancyId))
                .filter(r -> r.name().equals(name))
                .findFirst();
    }

    @Override
    public List<StaticCredentialRecord> findAllForProvider(String actorId, String provider,
                                                           String tenancyId) {
        return readRecords(actorId, provider).stream()
                .filter(r -> r.tenancyId().equals(tenancyId))
                .toList();
    }

    @Override
    public void deleteByName(String actorId, String provider, String tenancyId, String name) {
        var records = readRecords(actorId, provider);
        records.removeIf(r -> r.tenancyId().equals(tenancyId) && r.name().equals(name));
        writeRecords(actorId, provider, records);
    }

    @Override
    public void setDefault(String actorId, String provider, String tenancyId, String name) {
        var records = readRecords(actorId, provider);
        List<StaticCredentialRecord> updated = new ArrayList<>();
        for (var r : records) {
            if (!r.tenancyId().equals(tenancyId)) {
                updated.add(r);
            } else {
                updated.add(new StaticCredentialRecord(r.actorId(), r.tenancyId(), r.provider(),
                        r.credential(), r.type(), r.createdAt(), r.updatedAt(), r.state(),
                        r.expiresAt(), r.name(), r.name().equals(name)));
            }
        }
        writeRecords(actorId, provider, updated);
    }
}
```

- [ ] **Step 4: Remove no-op StaticCredentialStore producer from FixtureBeans**

In `FixtureBeans.java`, delete the `staticCredentialStore()` producer method (lines 64-85). `FileBackedStaticCredentialStore` is `@ApplicationScoped` so CDI discovers it automatically.

- [ ] **Step 5: Run tests to verify they pass**

Run: `mvn test -pl connector-test-fixture -Dtest=FileBackedStaticCredentialStoreTest`
Expected: All 7 tests PASS

- [ ] **Step 6: Commit**

```bash
git add connector-test-fixture/src/main/java/io/casehub/connectors/fixture/FileBackedStaticCredentialStore.java \
      connector-test-fixture/src/main/java/io/casehub/connectors/fixture/FixtureBeans.java \
      connector-test-fixture/src/test/java/io/casehub/connectors/fixture/FileBackedStaticCredentialStoreTest.java
git commit -m "feat(#459): file-backed StaticCredentialStore for fixture

JSON persistence under ~/.casehub/fixture/credentials/static/<actorId>/<provider>.json.
Implements full SPI including findByName, findAllForProvider, deleteByName, setDefault.
Replaces the anonymous no-op producer in FixtureBeans.

Refs #459"
```

### Task 3: FileBackedOAuthTokenStore

**Files:**
- Create: `connector-test-fixture/src/main/java/io/casehub/connectors/fixture/FileBackedOAuthTokenStore.java`
- Test: `connector-test-fixture/src/test/java/io/casehub/connectors/fixture/FileBackedOAuthTokenStoreTest.java`

**Interfaces:**
- Consumes: `OAuthTokenStore` SPI, `OAuthTokenRecord` record from `casehub-platform-api`
- Produces: `FileBackedOAuthTokenStore` CDI bean (`@ApplicationScoped`) implementing full `OAuthTokenStore` SPI

- [ ] **Step 1: Write failing tests**

```java
package io.casehub.connectors.fixture;

import io.casehub.platform.api.authn.OAuthTokenRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FileBackedOAuthTokenStoreTest {

    @TempDir Path tempDir;
    FileBackedOAuthTokenStore store;

    @BeforeEach
    void setUp() {
        store = new FileBackedOAuthTokenStore(tempDir);
    }

    @Test
    void storeAndFind_roundTrips() {
        var now = Instant.now();
        var record = new OAuthTokenRecord("alice", "fixture", "google",
                "access-123", "refresh-456", Set.of("email", "profile"),
                now.plusSeconds(3600), now, "default", true, "alice@example.com");
        store.store(record);

        var found = store.findByActorId("alice", "google", "fixture");
        assertThat(found).isPresent();
        assertThat(found.get().accessToken()).isEqualTo("access-123");
        assertThat(found.get().email()).isEqualTo("alice@example.com");
    }

    @Test
    void find_wrongActor_returnsEmpty() {
        var now = Instant.now();
        store.store(new OAuthTokenRecord("alice", "fixture", "google",
                "access", "refresh", Set.of(), now, now, "default", true, null));

        assertThat(store.findByActorId("bob", "google", "fixture")).isEmpty();
    }

    @Test
    void findAllByActorId_returnsAll() {
        var now = Instant.now();
        store.store(new OAuthTokenRecord("alice", "fixture", "google",
                "a1", "r1", Set.of(), now, now, "default", true, null));
        store.store(new OAuthTokenRecord("alice", "fixture", "microsoft",
                "a2", "r2", Set.of(), now, now, "default", true, null));

        assertThat(store.findAllByActorId("alice", "fixture")).hasSize(2);
    }

    @Test
    void delete_removesToken() {
        var now = Instant.now();
        store.store(new OAuthTokenRecord("alice", "fixture", "google",
                "access", "refresh", Set.of(), now, now, "default", true, null));
        store.delete("alice", "google", "fixture");

        assertThat(store.findByActorId("alice", "google", "fixture")).isEmpty();
    }

    @Test
    void updateTokens_updatesExisting() {
        var now = Instant.now();
        store.store(new OAuthTokenRecord("alice", "fixture", "google",
                "old-access", "old-refresh", Set.of(), now, now, "default", true, null));
        var newExpiry = now.plusSeconds(7200);
        store.updateTokens("alice", "google", "fixture", "new-access", "new-refresh", newExpiry);

        var found = store.findByActorId("alice", "google", "fixture");
        assertThat(found).isPresent();
        assertThat(found.get().accessToken()).isEqualTo("new-access");
        assertThat(found.get().refreshToken()).isEqualTo("new-refresh");
    }

    @Test
    void store_rejectsAppName() {
        var now = Instant.now();
        assertThatThrownBy(() -> new OAuthTokenRecord("alice", "fixture", "google",
                "a", "r", Set.of(), now, now, "app", true, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void persistence_surviveNewInstance() {
        var now = Instant.now();
        store.store(new OAuthTokenRecord("alice", "fixture", "google",
                "access", "refresh", Set.of(), now, now, "default", true, null));

        var store2 = new FileBackedOAuthTokenStore(tempDir);
        assertThat(store2.findByActorId("alice", "google", "fixture")).isPresent();
    }
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `mvn test -pl connector-test-fixture -Dtest=FileBackedOAuthTokenStoreTest -Dsurefire.failIfNoSpecifiedTests=false`
Expected: Compilation error — class not found

- [ ] **Step 3: Implement FileBackedOAuthTokenStore**

```java
package io.casehub.connectors.fixture;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.casehub.platform.api.authn.OAuthTokenRecord;
import io.casehub.platform.api.authn.OAuthTokenStore;
import jakarta.enterprise.context.ApplicationScoped;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.logging.Logger;

@ApplicationScoped
public class FileBackedOAuthTokenStore implements OAuthTokenStore {

    private static final Logger LOG = Logger.getLogger(FileBackedOAuthTokenStore.class.getName());
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule());

    private final Path baseDir;

    public FileBackedOAuthTokenStore() {
        this(Path.of(System.getProperty("user.home"), ".casehub", "fixture", "credentials", "oauth"));
    }

    FileBackedOAuthTokenStore(Path baseDir) {
        this.baseDir = baseDir;
    }

    private Path providerFile(String actorId, String provider) {
        return baseDir.resolve(actorId).resolve(provider + ".json");
    }

    private synchronized List<OAuthTokenRecord> readRecords(String actorId, String provider) {
        Path file = providerFile(actorId, provider);
        if (!Files.exists(file)) return new ArrayList<>();
        try {
            return new ArrayList<>(MAPPER.readValue(file.toFile(),
                    new TypeReference<List<OAuthTokenRecord>>() {}));
        } catch (IOException e) {
            LOG.warning("Failed to read " + file + ": " + e.getMessage());
            return new ArrayList<>();
        }
    }

    private synchronized void writeRecords(String actorId, String provider,
                                            List<OAuthTokenRecord> records) {
        Path file = providerFile(actorId, provider);
        try {
            Files.createDirectories(file.getParent());
            if (records.isEmpty()) {
                Files.deleteIfExists(file);
            } else {
                MAPPER.writerWithDefaultPrettyPrinter().writeValue(file.toFile(), records);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public synchronized void store(OAuthTokenRecord record) {
        var records = readRecords(record.actorId(), record.provider());
        records.removeIf(r -> r.name().equals(record.name())
                && r.tenancyId().equals(record.tenancyId()));
        records.add(record);
        writeRecords(record.actorId(), record.provider(), records);
    }

    @Override
    public Optional<OAuthTokenRecord> findByActorId(String actorId, String provider, String tenancyId) {
        return readRecords(actorId, provider).stream()
                .filter(r -> r.tenancyId().equals(tenancyId))
                .filter(OAuthTokenRecord::isDefault)
                .findFirst();
    }

    @Override
    public List<OAuthTokenRecord> findAllByActorId(String actorId, String tenancyId) {
        List<OAuthTokenRecord> result = new ArrayList<>();
        Path actorDir = baseDir.resolve(actorId);
        if (!Files.exists(actorDir)) return result;
        try (var files = Files.list(actorDir)) {
            files.filter(f -> f.toString().endsWith(".json")).forEach(f -> {
                String provider = f.getFileName().toString().replace(".json", "");
                readRecords(actorId, provider).stream()
                        .filter(r -> r.tenancyId().equals(tenancyId))
                        .forEach(result::add);
            });
        } catch (IOException e) {
            LOG.warning("Failed to list tokens for " + actorId + ": " + e.getMessage());
        }
        return result;
    }

    @Override
    public void delete(String actorId, String provider, String tenancyId) {
        var records = readRecords(actorId, provider);
        records.removeIf(r -> r.tenancyId().equals(tenancyId));
        writeRecords(actorId, provider, records);
    }

    @Override
    public void updateTokens(String actorId, String provider, String tenancyId,
                             String accessToken, String refreshToken, Instant expiresAt) {
        var records = readRecords(actorId, provider);
        List<OAuthTokenRecord> updated = new ArrayList<>();
        for (var r : records) {
            if (r.tenancyId().equals(tenancyId) && r.isDefault()) {
                updated.add(new OAuthTokenRecord(r.actorId(), r.tenancyId(), r.provider(),
                        accessToken, refreshToken, r.grantedScopes(), expiresAt,
                        r.createdAt(), r.name(), r.isDefault(), r.email()));
            } else {
                updated.add(r);
            }
        }
        writeRecords(actorId, provider, updated);
    }

    @Override
    public Optional<OAuthTokenRecord> findByName(String actorId, String provider,
                                                  String tenancyId, String name) {
        return readRecords(actorId, provider).stream()
                .filter(r -> r.tenancyId().equals(tenancyId))
                .filter(r -> r.name().equals(name))
                .findFirst();
    }

    @Override
    public List<OAuthTokenRecord> findAllForProvider(String actorId, String provider,
                                                      String tenancyId) {
        return readRecords(actorId, provider).stream()
                .filter(r -> r.tenancyId().equals(tenancyId))
                .toList();
    }

    @Override
    public void deleteByName(String actorId, String provider, String tenancyId, String name) {
        var records = readRecords(actorId, provider);
        records.removeIf(r -> r.tenancyId().equals(tenancyId) && r.name().equals(name));
        writeRecords(actorId, provider, records);
    }

    @Override
    public void setDefault(String actorId, String provider, String tenancyId, String name) {
        var records = readRecords(actorId, provider);
        List<OAuthTokenRecord> updated = new ArrayList<>();
        for (var r : records) {
            if (!r.tenancyId().equals(tenancyId)) {
                updated.add(r);
            } else {
                updated.add(new OAuthTokenRecord(r.actorId(), r.tenancyId(), r.provider(),
                        r.accessToken(), r.refreshToken(), r.grantedScopes(), r.expiresAt(),
                        r.createdAt(), r.name(), r.name().equals(name), r.email()));
            }
        }
        writeRecords(actorId, provider, updated);
    }
}
```

- [ ] **Step 4: Run tests to verify they pass**

Run: `mvn test -pl connector-test-fixture -Dtest=FileBackedOAuthTokenStoreTest`
Expected: All 7 tests PASS

- [ ] **Step 5: Commit**

```bash
git add connector-test-fixture/src/main/java/io/casehub/connectors/fixture/FileBackedOAuthTokenStore.java \
      connector-test-fixture/src/test/java/io/casehub/connectors/fixture/FileBackedOAuthTokenStoreTest.java
git commit -m "feat(#459): file-backed OAuthTokenStore for fixture

JSON persistence under ~/.casehub/fixture/credentials/oauth/<actorId>/<provider>.json.
Implements full SPI including findByName, findAllForProvider, updateTokens, setDefault.

Refs #459"
```

---

## Batch 3: OAuthConsentService fix + frontend login

### Task 4: Fix OAuthConsentService.storeToken() actorId

**Files:**
- Modify: `graphql/src/main/java/io/casehub/connectors/graphql/OAuthConsentService.java:54-69` — add CurrentPrincipal to constructor
- Modify: `graphql/src/main/java/io/casehub/connectors/graphql/OAuthConsentService.java:212-220` — use currentPrincipal in storeToken
- Modify: `graphql/src/test/java/io/casehub/connectors/graphql/OAuthConsentServiceTest.java` — update tests for CurrentPrincipal
- Test: existing test class gets new test for per-user token storage

**Interfaces:**
- Consumes: `CurrentPrincipal` SPI (`actorId()`, `tenancyId()`)
- Produces: Updated `OAuthConsentService` with per-user credential storage

- [ ] **Step 1: Write failing test for per-user token storage**

Add to `OAuthConsentServiceTest.java`:

```java
@Test
void storeToken_usesCurrentPrincipalActorId() {
    // Existing test infrastructure should mock CurrentPrincipal
    // After exchangeCode, verify credentialStore.store() was called
    // with actorId from CurrentPrincipal, not "system"
}
```

The exact test shape depends on the existing test infrastructure. Read `OAuthConsentServiceTest.java` to understand the test helper pattern (`TestableOAuthConsentService`) and adapt.

- [ ] **Step 2: Run test to verify it fails**

Run: `mvn test -pl graphql -Dtest=OAuthConsentServiceTest#storeToken_usesCurrentPrincipalActorId`
Expected: FAIL — storeToken still uses hardcoded "system"

- [ ] **Step 3: Add CurrentPrincipal to OAuthConsentService constructor**

In `OAuthConsentService.java`:

1. Add field: `private final CurrentPrincipal currentPrincipal;`
2. Add `Instance<CurrentPrincipal>` to the CDI constructor (line 55-69)
3. Add `CurrentPrincipal` parameter to the test constructor (line 72-78)
4. Import `io.casehub.platform.api.identity.CurrentPrincipal`

- [ ] **Step 4: Update storeToken to use CurrentPrincipal**

Replace the `storeToken` method (lines 212-220):

```java
private void storeToken(String credentialKey, String field, String value,
                        Instant now, Instant expiresAt) {
    String actorId = currentPrincipal != null ? currentPrincipal.actorId() : "system";
    String tenancyId = currentPrincipal != null ? currentPrincipal.tenancyId() : "default";
    credentialStore.store(new StaticCredentialRecord(
            actorId, tenancyId, credentialKey + "." + field,
            value, CredentialType.API_KEY, now, now, null, expiresAt));
    if (credentialFacade != null) {
        credentialFacade.store(credentialKey, field, value);
    }
}
```

- [ ] **Step 5: Update test constructors for TestableOAuthConsentService**

Read `OAuthConsentServiceTest.java` to find `TestableOAuthConsentService` (line 345). Add `CurrentPrincipal` parameter to match the updated constructor. Update existing test setup to pass a mock `CurrentPrincipal`.

- [ ] **Step 6: Run all OAuthConsentService tests**

Run: `mvn test -pl graphql -Dtest=OAuthConsentServiceTest`
Expected: All tests PASS

- [ ] **Step 7: Commit**

```bash
git add graphql/src/main/java/io/casehub/connectors/graphql/OAuthConsentService.java \
      graphql/src/test/java/io/casehub/connectors/graphql/OAuthConsentServiceTest.java
git commit -m "fix(#459): OAuthConsentService uses CurrentPrincipal for token storage

storeToken() now reads actorId and tenancyId from CurrentPrincipal
instead of hardcoding 'system'/'default'. Falls back to 'system' when
no CurrentPrincipal is available (non-request contexts).

Refs #459"
```

### Task 5: Frontend login integration

**Files:**
- Modify: `connector-test-fixture/src/main/resources/META-INF/resources/bundle-entry.js` — add dev-auth-gate import
- Modify: `connector-test-fixture/src/main/resources/META-INF/resources/index.html` — add `<pages-dev-auth>` element
- Modify: `connector-test-fixture/src/main/resources/META-INF/resources/fixture.js` — add Bearer token to fetch calls
- Rebuild: `connector-test-fixture/src/main/resources/META-INF/resources/pages-bundle.js` — esbuild from updated entry

**Interfaces:**
- Consumes: `pages-dev-auth` custom element from `@casehubio/pages-ui`, `DevAuthResource` REST endpoint from `casehub-pages-auth`
- Produces: Authenticated fixture dashboard with login overlay and Bearer token on all API calls

- [ ] **Step 1: Add dev-auth-gate import to bundle-entry.js**

Add to `bundle-entry.js`:

```javascript
// Entry point for esbuild — imports Pages web components used by the fixture.
// The bundle registers custom elements: pages-provider-status-row, pages-credential-row,
// pages-status-step-list, pages-dev-auth
import '@casehubio/pages-auth/dist/primitives/provider-status-row.js';
import '@casehubio/pages-auth/dist/primitives/credential-row.js';
import '@casehubio/pages-primitives/dist/status-step/pages-status-step-list.js';
import '@casehubio/pages-ui/dist/auth/dev-auth-gate.js';
```

- [ ] **Step 2: Rebuild pages-bundle.js**

From the Pages repo, run esbuild against the updated entry point. Use the same esbuild invocation that created the original bundle in #454. The bundle output goes to `connector-test-fixture/src/main/resources/META-INF/resources/pages-bundle.js`.

```bash
# From the pages repo webui directory that has node_modules:
npx esbuild \
  /path/to/connectors/connector-test-fixture/src/main/resources/META-INF/resources/bundle-entry.js \
  --bundle --format=iife --outfile=/path/to/connectors/connector-test-fixture/src/main/resources/META-INF/resources/pages-bundle.js \
  --minify=false --target=es2022
```

Adapt the exact command to match how #454 built it. Check `git log --oneline -1 ecb76682` for context.

- [ ] **Step 3: Add pages-dev-auth element to index.html**

```html
<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>Connector Test Fixture</title>
    <link rel="stylesheet" href="fixture.css">
</head>
<body>
    <pages-dev-auth identities="alice,bob,charlie"></pages-dev-auth>
    <header>
        <h1>Connector Test Fixture</h1>
    </header>
    <main>
        <section id="dashboard"></section>
        <section id="detail" class="hidden"></section>
    </main>
    <script type="module" src="pages-bundle.js"></script>
    <script src="fixture.js?v=3"></script>
</body>
</html>
```

- [ ] **Step 4: Add authenticated fetch to fixture.js**

Replace the `fetchJson` function and add auth token handling:

```javascript
function getToken() {
    try { return sessionStorage.getItem('pages-dev-auth-token'); }
    catch (e) { return null; }
}

async function fetchJson(url, opts) {
    var headers = Object.assign({}, (opts && opts.headers) || {});
    var token = getToken();
    if (token) { headers['Authorization'] = 'Bearer ' + token; }
    var mergedOpts = Object.assign({}, opts || {}, { headers: headers });
    var res = await fetch(url, mergedOpts);
    if (res.status === 401) {
        document.dispatchEvent(new CustomEvent('pages-auth-expired'));
        throw new Error('Authentication required');
    }
    if (!res.ok && res.status !== 204) throw new Error(res.status + ' ' + res.statusText);
    if (res.status === 204) return null;
    return res.json();
}
```

Also gate `loadConnectors()` on auth success:

```javascript
// At bottom of fixture.js, replace the direct loadConnectors() call:
document.addEventListener('pages-auth-success', function() { loadConnectors(); });
if (getToken()) { loadConnectors(); }
```

- [ ] **Step 5: Manual test**

Start the fixture: `mvn quarkus:dev -pl connector-test-fixture`
1. Open `http://localhost:8085/` — should show login overlay with alice/bob/charlie dropdown
2. Select "alice" and click Login — overlay dismisses, dashboard loads
3. Open browser dev tools, check sessionStorage for `pages-dev-auth-token`
4. Check network tab — API calls include `Authorization: Bearer <jwt>`
5. Clear sessionStorage, refresh — login overlay reappears

- [ ] **Step 6: Commit**

```bash
git add connector-test-fixture/src/main/resources/META-INF/resources/bundle-entry.js \
      connector-test-fixture/src/main/resources/META-INF/resources/pages-bundle.js \
      connector-test-fixture/src/main/resources/META-INF/resources/index.html \
      connector-test-fixture/src/main/resources/META-INF/resources/fixture.js
git commit -m "feat(#459): integrate pages-dev-auth login overlay in fixture dashboard

Add pages-dev-auth element for JWT login with identity selection.
All fixture REST calls now include Bearer token from sessionStorage.
Dashboard gates on successful authentication before loading connectors.

Refs #459"
```

### Task 6: Full build verification

- [ ] **Step 1: Run full module build**

Run: `mvn clean install -pl connector-test-fixture`
Expected: BUILD SUCCESS

- [ ] **Step 2: Run full repo build to check for breakage**

Run: `mvn clean install`
Expected: BUILD SUCCESS (the OAuthConsentService change in graphql module must not break other modules)

- [ ] **Step 3: Commit if any fixups needed**

If the full build reveals issues, fix them and commit with appropriate message.

## References

- `docs/specs/issue-459-fixture-dev-mode-auth/2026-12-23-fixture-dev-mode-auth-design.md` — design spec
- `pages/backend/auth/src/main/java/io/casehub/pages/auth/DevAuthResource.java` — dev auth endpoint
- `chat-app/src/main/java/io/casehub/chat/app/ChatAppCurrentPrincipal.java` — JWT CurrentPrincipal pattern
- `platform-api/src/main/java/io/casehub/platform/api/authn/StaticCredentialStore.java` — SPI
- `platform-api/src/main/java/io/casehub/platform/api/authn/OAuthTokenStore.java` — SPI
- `graphql/src/main/java/io/casehub/connectors/graphql/OAuthConsentService.java:212-220` — storeToken fix target
- Protocol PP-20260609-0c3e24 — credential config ownership
- Protocol PP-20260609-e3a2bd — SPI identifier naming
- GitHub #459 — focal issue
- GitHub #437 — parent epic

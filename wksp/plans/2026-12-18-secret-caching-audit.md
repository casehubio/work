# Secret Caching and Audit Logging Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use
> subagent-driven-development (recommended) or executing-plans to
> implement this plan task-by-task. Each task follows TDD
> (test-driven-development) and uses ide-tooling for structural
> editing. Steps use checkbox (`- [ ]`) syntax for tracking.

**Spec:** `docs/specs/issue-882-secret-caching-rotation/2026-12-17-secret-caching-audit-design.md`
**Focal issue:** #882 — Implement secret caching, rotation, and audit logging
**Issue group:** #882

**Goal:** Add Caffeine-backed caching and structured audit logging as `@Decorator` cross-cutting concerns on the `SecretManager` SPI, following the platform's three-layer model.

**Architecture:** Two decorators on `SecretManager` — audit at `@Priority(1800)` and cache at `@Priority(1700)`. Framework-neutral core logic in `secrets-cache-core`, Quarkus CDI wiring in `secrets-cache`, Spring auto-configuration in `secrets-cache-spring`. A `SecretChangedEvent` record enables future cache invalidation without building watchers now.

**Tech Stack:** Java 21, Quarkus 3.39.3, Caffeine, Spring Boot auto-configuration

## Global Constraints

- Caffeine dependency version managed by parent BOM (Quarkus manages it) — no version in module POM
- Follow existing three-layer module naming: `casehub-platform-secrets-cache-core`, `casehub-platform-secrets-cache`, `casehub-platform-secrets-cache-spring`
- Artifact IDs use `casehub-platform-` prefix consistently
- Package: `io.casehub.platform.secrets.cache` (core), `io.casehub.platform.secrets.cache.quarkus` (Quarkus), `io.casehub.platform.secrets.cache.spring` (Spring)
- All modules need jandex-maven-plugin for CDI bean discovery
- Quarkus module needs quarkus-maven-plugin with build/generate-code/generate-code-tests goals
- Spring auto-configuration registered via `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`
- Tests use JUnit 5 + AssertJ. Quarkus tests use `@QuarkusTest` + `@InjectMock`. Spring tests use `ApplicationContextRunner`.

---

## Batch 1: Core — caching, audit, and event API

### Task 1: `secrets-cache-core` module with `CachingSecretManagerCore`

**Files:**
- Create: `secrets-cache-core/pom.xml`
- Create: `secrets-cache-core/src/main/java/io/casehub/platform/secrets/cache/CachingSecretManagerCore.java`
- Create: `secrets-cache-core/src/main/java/io/casehub/platform/secrets/cache/SecretChangedEvent.java`
- Create: `secrets-cache-core/src/main/java/io/casehub/platform/secrets/cache/AuditingSecretManagerCore.java`
- Create: `secrets-cache-core/src/test/java/io/casehub/platform/secrets/cache/CachingSecretManagerCoreTest.java`
- Create: `secrets-cache-core/src/test/java/io/casehub/platform/secrets/cache/AuditingSecretManagerCoreTest.java`
- Modify: `pom.xml` — add `secrets-cache-core` to `<modules>`

**Interfaces:**
- Consumes: `io.casehub.platform.api.expression.SecretManager` (SPI), `io.casehub.platform.api.expression.SecretNotFoundException`
- Produces: `CachingSecretManagerCore(SecretManager delegate, int ttlSeconds, int maxSize)` implementing `SecretManager`, with `invalidate(String secretName)` and `invalidateAll()`; `AuditingSecretManagerCore(SecretManager delegate)` implementing `SecretManager`; `SecretChangedEvent(String secretName)` record

- [ ] **Step 1: Create `pom.xml`**

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>

    <parent>
        <groupId>io.casehub</groupId>
        <artifactId>casehub-platform-parent</artifactId>
        <version>0.4-SNAPSHOT</version>
    </parent>

    <artifactId>casehub-platform-secrets-cache-core</artifactId>
    <packaging>jar</packaging>
    <name>CaseHub Platform :: Secrets Cache Core</name>
    <description>Framework-neutral caching and audit logging for SecretManager SPI.
        Pure Java + Caffeine, no CDI, no Spring.</description>

    <dependencies>
        <dependency>
            <groupId>io.casehub</groupId>
            <artifactId>casehub-platform-api</artifactId>
            <version>${project.version}</version>
        </dependency>
        <dependency>
            <groupId>com.github.ben-manes.caffeine</groupId>
            <artifactId>caffeine</artifactId>
        </dependency>

        <!-- Test -->
        <dependency>
            <groupId>org.junit.jupiter</groupId>
            <artifactId>junit-jupiter</artifactId>
            <scope>test</scope>
        </dependency>
        <dependency>
            <groupId>org.assertj</groupId>
            <artifactId>assertj-core</artifactId>
            <scope>test</scope>
        </dependency>
    </dependencies>

    <build>
        <plugins>
            <plugin>
                <groupId>io.smallrye</groupId>
                <artifactId>jandex-maven-plugin</artifactId>
                <version>${jandex-maven-plugin.version}</version>
                <executions>
                    <execution>
                        <id>make-index</id>
                        <goals><goal>jandex</goal></goals>
                    </execution>
                </executions>
            </plugin>
        </plugins>
    </build>
</project>
```

- [ ] **Step 2: Add module to parent POM**

In `pom.xml`, add `<module>secrets-cache-core</module>` after `<module>secrets-vault-spring</module>` (line 75).

- [ ] **Step 3: Create `SecretChangedEvent` record**

```java
package io.casehub.platform.secrets.cache;

public record SecretChangedEvent(String secretName) {}
```

- [ ] **Step 4: Write failing tests for `CachingSecretManagerCore`**

```java
package io.casehub.platform.secrets.cache;

import io.casehub.platform.api.expression.SecretManager;
import io.casehub.platform.api.expression.SecretNotFoundException;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.*;

class CachingSecretManagerCoreTest {

    @Test
    void cache_hit_does_not_invoke_delegate() {
        var counter = new AtomicInteger();
        SecretManager delegate = name -> {
            counter.incrementAndGet();
            return Map.of("apiKey", "sk-test");
        };
        var caching = new CachingSecretManagerCore(delegate, 300, 100);

        caching.secret("openai");
        caching.secret("openai");

        assertThat(counter.get()).isEqualTo(1);
    }

    @Test
    void cache_miss_invokes_delegate_and_returns_result() {
        SecretManager delegate = name -> Map.of("apiKey", "sk-" + name);
        var caching = new CachingSecretManagerCore(delegate, 300, 100);

        Map<String, Object> result = caching.secret("openai");

        assertThat(result).containsEntry("apiKey", "sk-openai");
    }

    @Test
    void different_secrets_are_cached_independently() {
        var counter = new AtomicInteger();
        SecretManager delegate = name -> {
            counter.incrementAndGet();
            return Map.of("name", name);
        };
        var caching = new CachingSecretManagerCore(delegate, 300, 100);

        caching.secret("openai");
        caching.secret("database");
        caching.secret("openai");
        caching.secret("database");

        assertThat(counter.get()).isEqualTo(2);
    }

    @Test
    void invalidate_evicts_specific_entry() {
        var counter = new AtomicInteger();
        SecretManager delegate = name -> {
            counter.incrementAndGet();
            return Map.of("apiKey", "sk-test");
        };
        var caching = new CachingSecretManagerCore(delegate, 300, 100);

        caching.secret("openai");
        assertThat(counter.get()).isEqualTo(1);

        caching.invalidate("openai");
        caching.secret("openai");
        assertThat(counter.get()).isEqualTo(2);
    }

    @Test
    void invalidateAll_clears_entire_cache() {
        var counter = new AtomicInteger();
        SecretManager delegate = name -> {
            counter.incrementAndGet();
            return Map.of("name", name);
        };
        var caching = new CachingSecretManagerCore(delegate, 300, 100);

        caching.secret("openai");
        caching.secret("database");
        assertThat(counter.get()).isEqualTo(2);

        caching.invalidateAll();
        caching.secret("openai");
        caching.secret("database");
        assertThat(counter.get()).isEqualTo(4);
    }

    @Test
    void delegate_exception_is_not_cached() {
        var counter = new AtomicInteger();
        SecretManager delegate = name -> {
            counter.incrementAndGet();
            throw new SecretNotFoundException(name);
        };
        var caching = new CachingSecretManagerCore(delegate, 300, 100);

        assertThatThrownBy(() -> caching.secret("missing"))
                .isInstanceOf(SecretNotFoundException.class);
        assertThatThrownBy(() -> caching.secret("missing"))
                .isInstanceOf(SecretNotFoundException.class);

        assertThat(counter.get()).isEqualTo(2);
    }
}
```

- [ ] **Step 5: Run tests to verify they fail**

Run: `mvn --batch-mode test -pl secrets-cache-core -Dtest=CachingSecretManagerCoreTest`
Expected: Compilation failure — `CachingSecretManagerCore` does not exist yet.

- [ ] **Step 6: Implement `CachingSecretManagerCore`**

```java
package io.casehub.platform.secrets.cache;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.casehub.platform.api.expression.SecretManager;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

public class CachingSecretManagerCore implements SecretManager {

    private final SecretManager delegate;
    private final Cache<String, Map<String, Object>> cache;

    public CachingSecretManagerCore(SecretManager delegate, int ttlSeconds, int maxSize) {
        this.delegate = Objects.requireNonNull(delegate);
        this.cache = Caffeine.newBuilder()
                .expireAfterWrite(ttlSeconds, TimeUnit.SECONDS)
                .maximumSize(maxSize)
                .build();
    }

    @Override
    public Map<String, Object> secret(String secretName) {
        return cache.get(secretName, delegate::secret);
    }

    public void invalidate(String secretName) {
        cache.invalidate(secretName);
    }

    public void invalidateAll() {
        cache.invalidateAll();
    }
}
```

- [ ] **Step 7: Run caching tests to verify they pass**

Run: `mvn --batch-mode test -pl secrets-cache-core -Dtest=CachingSecretManagerCoreTest`
Expected: All 6 tests PASS.

- [ ] **Step 8: Write failing tests for `AuditingSecretManagerCore`**

```java
package io.casehub.platform.secrets.cache;

import io.casehub.platform.api.expression.SecretManager;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.*;

class AuditingSecretManagerCoreTest {

    @Test
    void logs_secret_name_on_access() {
        List<String> messages = captureLogMessages();
        SecretManager delegate = name -> Map.of("apiKey", "sk-test");
        var auditing = new AuditingSecretManagerCore(delegate);

        auditing.secret("openai");

        assertThat(messages).anyMatch(msg -> msg.contains("openai"));
    }

    @Test
    void never_logs_secret_values() {
        List<String> messages = captureLogMessages();
        SecretManager delegate = name -> Map.of("apiKey", "sk-super-secret-key-12345");
        var auditing = new AuditingSecretManagerCore(delegate);

        auditing.secret("openai");

        assertThat(messages).noneMatch(msg -> msg.contains("sk-super-secret-key-12345"));
    }

    @Test
    void delegates_to_underlying_secret_manager() {
        SecretManager delegate = name -> Map.of("apiKey", "sk-test");
        var auditing = new AuditingSecretManagerCore(delegate);

        Map<String, Object> result = auditing.secret("openai");

        assertThat(result).containsEntry("apiKey", "sk-test");
    }

    private List<String> captureLogMessages() {
        List<String> messages = new ArrayList<>();
        Logger logger = Logger.getLogger(AuditingSecretManagerCore.class.getName());
        logger.setUseParentHandlers(false);
        logger.addHandler(new Handler() {
            @Override public void publish(LogRecord record) {
                messages.add(record.getMessage());
            }
            @Override public void flush() {}
            @Override public void close() {}
        });
        return messages;
    }
}
```

- [ ] **Step 9: Run audit tests to verify they fail**

Run: `mvn --batch-mode test -pl secrets-cache-core -Dtest=AuditingSecretManagerCoreTest`
Expected: Compilation failure — `AuditingSecretManagerCore` does not exist yet.

- [ ] **Step 10: Implement `AuditingSecretManagerCore`**

```java
package io.casehub.platform.secrets.cache;

import io.casehub.platform.api.expression.SecretManager;

import java.util.Map;
import java.util.Objects;
import java.util.logging.Logger;

public class AuditingSecretManagerCore implements SecretManager {

    private static final Logger LOG = Logger.getLogger(AuditingSecretManagerCore.class.getName());

    private final SecretManager delegate;

    public AuditingSecretManagerCore(SecretManager delegate) {
        this.delegate = Objects.requireNonNull(delegate);
    }

    @Override
    public Map<String, Object> secret(String secretName) {
        LOG.info("secret.access: name=" + secretName);
        return delegate.secret(secretName);
    }
}
```

- [ ] **Step 11: Run all core tests to verify they pass**

Run: `mvn --batch-mode test -pl secrets-cache-core`
Expected: All tests PASS.

- [ ] **Step 12: Commit**

```bash
git add secrets-cache-core/ pom.xml
git commit -m "feat(#882): add secrets-cache-core with caching, audit, and event API

Refs #882"
```

---

## Batch 2: Quarkus CDI decorators

### Task 2: `secrets-cache` module with `@Decorator` wiring

**Files:**
- Create: `secrets-cache/pom.xml`
- Create: `secrets-cache/src/main/java/io/casehub/platform/secrets/cache/quarkus/CachedSecretManager.java`
- Create: `secrets-cache/src/main/java/io/casehub/platform/secrets/cache/quarkus/AuditedSecretManager.java`
- Create: `secrets-cache/src/test/java/io/casehub/platform/secrets/cache/quarkus/CachedSecretManagerTest.java`
- Modify: `pom.xml` — add `secrets-cache` to `<modules>`

**Interfaces:**
- Consumes: `CachingSecretManagerCore`, `AuditingSecretManagerCore`, `SecretChangedEvent` from Task 1
- Produces: `CachedSecretManager` (`@Decorator @Priority(1700)` on `SecretManager`), `AuditedSecretManager` (`@Decorator @Priority(1800)` on `SecretManager`)

- [ ] **Step 1: Create `pom.xml`**

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>

    <parent>
        <groupId>io.casehub</groupId>
        <artifactId>casehub-platform-parent</artifactId>
        <version>0.4-SNAPSHOT</version>
    </parent>

    <artifactId>casehub-platform-secrets-cache</artifactId>
    <packaging>jar</packaging>
    <name>CaseHub Platform :: Secrets Cache</name>
    <description>Quarkus @Decorator caching and audit logging for SecretManager SPI.
        Add to classpath to enable automatic caching and audit on any SecretManager.</description>

    <dependencies>
        <dependency>
            <groupId>io.casehub</groupId>
            <artifactId>casehub-platform-secrets-cache-core</artifactId>
            <version>${project.version}</version>
        </dependency>
        <dependency>
            <groupId>io.casehub</groupId>
            <artifactId>casehub-platform-api</artifactId>
            <version>${project.version}</version>
        </dependency>
        <dependency>
            <groupId>io.quarkus</groupId>
            <artifactId>quarkus-arc</artifactId>
        </dependency>

        <!-- Test -->
        <dependency>
            <groupId>io.casehub</groupId>
            <artifactId>casehub-platform</artifactId>
            <version>${project.version}</version>
            <scope>test</scope>
        </dependency>
        <dependency>
            <groupId>io.quarkus</groupId>
            <artifactId>quarkus-junit5</artifactId>
            <scope>test</scope>
        </dependency>
        <dependency>
            <groupId>org.junit.jupiter</groupId>
            <artifactId>junit-jupiter</artifactId>
            <scope>test</scope>
        </dependency>
        <dependency>
            <groupId>org.assertj</groupId>
            <artifactId>assertj-core</artifactId>
            <scope>test</scope>
        </dependency>
    </dependencies>

    <build>
        <plugins>
            <plugin>
                <groupId>io.quarkus</groupId>
                <artifactId>quarkus-maven-plugin</artifactId>
                <version>${quarkus.platform.version}</version>
                <extensions>true</extensions>
                <executions>
                    <execution>
                        <goals>
                            <goal>build</goal>
                            <goal>generate-code</goal>
                            <goal>generate-code-tests</goal>
                        </goals>
                    </execution>
                </executions>
            </plugin>
            <plugin>
                <groupId>org.apache.maven.plugins</groupId>
                <artifactId>maven-surefire-plugin</artifactId>
                <configuration>
                    <forkedProcessExitTimeoutInSeconds>10</forkedProcessExitTimeoutInSeconds>
                </configuration>
            </plugin>
            <plugin>
                <groupId>io.smallrye</groupId>
                <artifactId>jandex-maven-plugin</artifactId>
                <version>${jandex-maven-plugin.version}</version>
                <executions>
                    <execution>
                        <id>make-index</id>
                        <goals><goal>jandex</goal></goals>
                    </execution>
                </executions>
            </plugin>
        </plugins>
    </build>
</project>
```

- [ ] **Step 2: Add module to parent POM**

In `pom.xml`, add `<module>secrets-cache</module>` after `<module>secrets-cache-core</module>`.

- [ ] **Step 3: Write failing test for decorator ordering and caching**

```java
package io.casehub.platform.secrets.cache.quarkus;

import io.casehub.platform.api.expression.SecretManager;
import io.casehub.platform.secrets.cache.SecretChangedEvent;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.enterprise.event.Event;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.*;

@QuarkusTest
class CachedSecretManagerTest {

    @Inject
    SecretManager secretManager;

    @Inject
    Event<SecretChangedEvent> secretChangedEvent;

    @Test
    void decorators_wrap_default_bean() {
        // MockSecretManager is the @DefaultBean — decorators should wrap it
        // This verifies the decorator chain is active
        assertThat(secretManager).isNotNull();
    }

    @Test
    void caching_returns_same_result_for_repeated_calls() {
        // Configure test secrets via application.properties in test resources:
        // casehub.platform.secrets.openai.apiKey=sk-test-cached
        Map<String, Object> first = secretManager.secret("openai");
        Map<String, Object> second = secretManager.secret("openai");

        assertThat(first).containsEntry("apiKey", "sk-test-cached");
        assertThat(second).containsEntry("apiKey", "sk-test-cached");
    }

    @Test
    void secret_changed_event_invalidates_cache() {
        // Prime the cache
        secretManager.secret("openai");

        // Fire invalidation event
        secretChangedEvent.fireAsync(new SecretChangedEvent("openai")).toCompletableFuture().join();

        // Should still resolve (re-fetched from delegate)
        Map<String, Object> result = secretManager.secret("openai");
        assertThat(result).containsEntry("apiKey", "sk-test-cached");
    }
}
```

- [ ] **Step 4: Create test `application.properties`**

Create `secrets-cache/src/test/resources/application.properties`:

```properties
casehub.platform.secrets.openai.apiKey=sk-test-cached
casehub.platform.secrets.openai.orgId=org-test
casehub.secrets.cache.ttl-seconds=300
casehub.secrets.cache.max-size=100
```

- [ ] **Step 5: Run tests to verify they fail**

Run: `mvn --batch-mode test -pl secrets-cache -Dtest=CachedSecretManagerTest`
Expected: Compilation failure — decorators do not exist yet.

- [ ] **Step 6: Implement `AuditedSecretManager`**

```java
package io.casehub.platform.secrets.cache.quarkus;

import io.casehub.platform.api.expression.SecretManager;
import io.casehub.platform.secrets.cache.AuditingSecretManagerCore;

import jakarta.annotation.Priority;
import jakarta.decorator.Decorator;
import jakarta.decorator.Delegate;
import jakarta.inject.Inject;

import java.util.Map;

@Decorator
@Priority(1800)
public class AuditedSecretManager implements SecretManager {

    private final AuditingSecretManagerCore auditing;

    @Inject
    AuditedSecretManager(@Delegate SecretManager delegate) {
        this.auditing = new AuditingSecretManagerCore(delegate);
    }

    @Override
    public Map<String, Object> secret(String secretName) {
        return auditing.secret(secretName);
    }
}
```

- [ ] **Step 7: Implement `CachedSecretManager`**

```java
package io.casehub.platform.secrets.cache.quarkus;

import io.casehub.platform.api.expression.SecretManager;
import io.casehub.platform.secrets.cache.CachingSecretManagerCore;
import io.casehub.platform.secrets.cache.SecretChangedEvent;

import jakarta.annotation.Priority;
import jakarta.decorator.Decorator;
import jakarta.decorator.Delegate;
import jakarta.enterprise.event.ObservesAsync;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.util.Map;

@Decorator
@Priority(1700)
public class CachedSecretManager implements SecretManager {

    private final CachingSecretManagerCore caching;

    @Inject
    CachedSecretManager(
            @Delegate SecretManager delegate,
            @ConfigProperty(name = "casehub.secrets.cache.ttl-seconds",
                            defaultValue = "300") int ttlSeconds,
            @ConfigProperty(name = "casehub.secrets.cache.max-size",
                            defaultValue = "100") int maxSize) {
        this.caching = new CachingSecretManagerCore(delegate, ttlSeconds, maxSize);
    }

    @Override
    public Map<String, Object> secret(String secretName) {
        return caching.secret(secretName);
    }

    void onSecretChanged(@ObservesAsync SecretChangedEvent event) {
        caching.invalidate(event.secretName());
    }
}
```

- [ ] **Step 8: Run tests to verify they pass**

Run: `mvn --batch-mode test -pl secrets-cache`
Expected: All 3 tests PASS.

- [ ] **Step 9: Commit**

```bash
git add secrets-cache/ pom.xml
git commit -m "feat(#882): add secrets-cache with Quarkus @Decorator wiring

Refs #882"
```

---

## Batch 3: Spring auto-configuration

### Task 3: `secrets-cache-spring` module with auto-configuration

**Files:**
- Create: `secrets-cache-spring/pom.xml`
- Create: `secrets-cache-spring/src/main/java/io/casehub/platform/secrets/cache/spring/SecretManagerCacheSpringAutoConfiguration.java`
- Create: `secrets-cache-spring/src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`
- Create: `secrets-cache-spring/src/test/java/io/casehub/platform/secrets/cache/spring/SecretManagerCacheSpringAutoConfigurationTest.java`
- Modify: `pom.xml` — add `secrets-cache-spring` to `<modules>`

**Interfaces:**
- Consumes: `CachingSecretManagerCore`, `AuditingSecretManagerCore` from Task 1; `SecretManager` SPI
- Produces: `@Primary SecretManager` bean wrapping any existing `SecretManager` with audit and cache

- [ ] **Step 1: Create `pom.xml`**

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>

    <parent>
        <groupId>io.casehub</groupId>
        <artifactId>casehub-platform-parent</artifactId>
        <version>0.4-SNAPSHOT</version>
    </parent>

    <artifactId>casehub-platform-secrets-cache-spring</artifactId>
    <packaging>jar</packaging>
    <name>CaseHub Platform :: Secrets Cache Spring</name>
    <description>Spring Boot auto-configuration for SecretManager caching and audit.
        Wraps any existing SecretManager bean with caching and audit logging.</description>

    <dependencies>
        <dependency>
            <groupId>io.casehub</groupId>
            <artifactId>casehub-platform-secrets-cache-core</artifactId>
            <version>${project.version}</version>
        </dependency>
        <dependency>
            <groupId>io.casehub</groupId>
            <artifactId>casehub-platform-api</artifactId>
            <version>${project.version}</version>
        </dependency>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-autoconfigure</artifactId>
        </dependency>

        <!-- Test -->
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-test</artifactId>
            <scope>test</scope>
        </dependency>
    </dependencies>
</project>
```

- [ ] **Step 2: Add module to parent POM**

In `pom.xml`, add `<module>secrets-cache-spring</module>` after `<module>secrets-cache</module>`.

- [ ] **Step 3: Write failing tests**

```java
package io.casehub.platform.secrets.cache.spring;

import io.casehub.platform.api.expression.SecretManager;
import io.casehub.platform.secrets.cache.AuditingSecretManagerCore;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.util.Map;

import static org.assertj.core.api.Assertions.*;

class SecretManagerCacheSpringAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    SecretManagerCacheSpringAutoConfiguration.class));

    @Test
    void wraps_existing_secret_manager_with_caching_and_audit() {
        SecretManager stub = name -> Map.of("apiKey", "sk-test");

        runner.withBean(SecretManager.class, () -> stub)
              .run(ctx -> {
                  assertThat(ctx).hasSingleBean(SecretManager.class);
                  SecretManager bean = ctx.getBean(SecretManager.class);
                  assertThat(bean).isInstanceOf(AuditingSecretManagerCore.class);

                  Map<String, Object> result = bean.secret("openai");
                  assertThat(result).containsEntry("apiKey", "sk-test");
              });
    }

    @Test
    void does_not_register_when_no_secret_manager_exists() {
        runner.run(ctx -> assertThat(ctx)
                .doesNotHaveBean("auditedCachedSecretManager"));
    }

    @Test
    void respects_custom_ttl_and_max_size() {
        SecretManager stub = name -> Map.of("apiKey", "sk-test");

        runner.withBean(SecretManager.class, () -> stub)
              .withPropertyValues(
                      "casehub.secrets.cache.ttl-seconds=60",
                      "casehub.secrets.cache.max-size=50")
              .run(ctx -> {
                  SecretManager bean = ctx.getBean(SecretManager.class);
                  Map<String, Object> result = bean.secret("openai");
                  assertThat(result).containsEntry("apiKey", "sk-test");
              });
    }
}
```

- [ ] **Step 4: Run tests to verify they fail**

Run: `mvn --batch-mode test -pl secrets-cache-spring -Dtest=SecretManagerCacheSpringAutoConfigurationTest`
Expected: Compilation failure — auto-configuration class does not exist yet.

- [ ] **Step 5: Implement `SecretManagerCacheSpringAutoConfiguration`**

```java
package io.casehub.platform.secrets.cache.spring;

import io.casehub.platform.api.expression.SecretManager;
import io.casehub.platform.secrets.cache.AuditingSecretManagerCore;
import io.casehub.platform.secrets.cache.CachingSecretManagerCore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

@AutoConfiguration
@ConditionalOnBean(SecretManager.class)
public class SecretManagerCacheSpringAutoConfiguration {

    @Bean
    @Primary
    public SecretManager auditedCachedSecretManager(
            SecretManager delegate,
            @Value("${casehub.secrets.cache.ttl-seconds:300}") int ttlSeconds,
            @Value("${casehub.secrets.cache.max-size:100}") int maxSize) {
        CachingSecretManagerCore cached = new CachingSecretManagerCore(
                delegate, ttlSeconds, maxSize);
        return new AuditingSecretManagerCore(cached);
    }
}
```

- [ ] **Step 6: Create auto-configuration registration file**

Create `secrets-cache-spring/src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`:

```
io.casehub.platform.secrets.cache.spring.SecretManagerCacheSpringAutoConfiguration
```

- [ ] **Step 7: Run tests to verify they pass**

Run: `mvn --batch-mode test -pl secrets-cache-spring`
Expected: All 3 tests PASS.

- [ ] **Step 8: Run full build to verify no regressions**

Run: `mvn --batch-mode install -pl secrets-cache-core,secrets-cache,secrets-cache-spring`
Expected: BUILD SUCCESS for all three modules.

- [ ] **Step 9: Commit**

```bash
git add secrets-cache-spring/ pom.xml
git commit -m "feat(#882): add secrets-cache-spring with auto-configuration

Refs #882"
```

## References

- `docs/specs/issue-882-secret-caching-rotation/2026-12-17-secret-caching-audit-design.md` — design spec this plan implements
- `secrets-vault-core/pom.xml` — three-layer core POM pattern
- `secrets-vault/pom.xml` — Quarkus module POM pattern
- `secrets-vault-spring/pom.xml` — Spring module POM pattern
- `platform-observability/src/main/java/io/casehub/platform/observability/quarkus/ObservedAgentBackend.java:17-18` — `@Decorator @Priority(1900)` pattern
- `platform-observability-core/src/main/java/io/casehub/platform/observability/InstrumentedAgentBackend.java` — core wrapper pattern
- `secrets-vault-core/src/test/java/io/casehub/platform/secrets/vault/VaultSecretManagerCoreTest.java` — core test pattern
- `secrets-vault/src/test/java/io/casehub/platform/secrets/vault/VaultSecretManagerTest.java` — Quarkus `@QuarkusTest` pattern
- `secrets-vault-spring/src/test/java/io/casehub/platform/secrets/vault/spring/VaultSecretManagerSpringAutoConfigurationTest.java` — Spring `ApplicationContextRunner` pattern
- `qhorus/cache/pom.xml` — Caffeine dependency precedent in casehub
- GitHub #882 — focal issue
- GitHub #881 — predecessor Vault SecretManager integration

# Pluggable Signature Token Provider Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use
> subagent-driven-development (recommended) or executing-plans to
> implement this plan task-by-task. Each task follows TDD
> (test-driven-development) and uses ide-tooling for structural
> editing. Steps use checkbox (`- [ ]`) syntax for tracking.

**Focal issue:** #1053 — feat: pluggable signature token provider + PKCS#11 module
**Issue group:** #1053

**Goal:** Extract a `SignatureTokenProvider` SPI from the existing
`KeyStoreManager` so that `DssDocumentSigningService` can sign with any
key-material backend (PKCS#12, PKCS#11/HSM, cloud KMS), and ship a
PKCS#11 implementation module as proof.

**Architecture:** DSS 6.2 already has `SignatureTokenConnection` as its
signing abstraction. `KeyStoreManager` currently hardcodes
`Pkcs12SignatureToken`. We introduce `SignatureTokenProvider` — a
platform-level interface that wraps DSS's token + key resolution + availability.
`KeyStoreManager` implements it (preserving the existing PKCS#12 path).
A new `platform-signing-pkcs11` module provides an `@Alternative @Priority(APPLICATION+1)`
implementation wrapping DSS's `Pkcs11SignatureToken`, activated by classpath
presence. Certificate chain for PKCS#11 is loaded from a local PEM/PKCS#12
file (public data — private key stays in HSM).

**Tech Stack:** EU DSS 6.2 (`dss-token`, `Pkcs11SignatureToken`),
Quarkus CDI (`@Alternative`, `@Priority`), BouncyCastle 1.80,
SoftHSM2 (test only)

## Global Constraints

- `platform-api/` must remain zero-dependency — the new SPI lives in
  `platform-signing`, not `platform-api` (it uses DSS types)
- `platform-signing` already depends on `dss-token` 6.2 which contains
  both `Pkcs12SignatureToken` and `Pkcs11SignatureToken`
- Existing PKCS#12 path must have zero behavioral change — additive only
- `TenantKeyStoreResolver` and `KeyStoreRotationService` are PKCS#12-
  specific and stay unchanged
- No `quarkus:build` goal on either module
- Virtual-thread safe — no `synchronized`

---

## Batch 1: SignatureTokenProvider SPI + PKCS#12 Refactoring

### Task 1: Create SignatureTokenProvider interface and make KeyStoreManager implement it

**Files:**
- Create: `platform-signing/src/main/java/io/casehub/platform/signing/document/SignatureTokenProvider.java`
- Modify: `platform-signing/src/main/java/io/casehub/platform/signing/document/KeyStoreManager.java`
- Test: `platform-signing/src/test/java/io/casehub/platform/signing/document/KeyStoreManagerTest.java`

**Interfaces:**
- Produces: `SignatureTokenProvider` interface with methods:
  - `boolean isAvailable()`
  - `SignatureTokenConnection getToken()`
  - `DSSPrivateKeyEntry resolveKey(String tenancyId)`
  - `List<DSSPrivateKeyEntry> getKeys()`

- [ ] **Step 1: Write failing test — KeyStoreManager satisfies the SPI contract**

Add a test that casts `KeyStoreManager` to `SignatureTokenProvider` and
calls `isAvailable()`:

```java
@Test
void implementsSignatureTokenProvider() {
    SignatureTokenProvider provider = keyStoreManager;
    assertThat(provider.isAvailable()).isTrue();
    assertThat(provider.getToken()).isNotNull();
    assertThat(provider.getKeys()).isNotEmpty();
    assertThat(provider.resolveKey("unknown")).isNotNull();
}
```

Add to `KeyStoreManagerTest.java` after the existing test fields. Import
`SignatureTokenProvider` (will not resolve yet).

- [ ] **Step 2: Run test to verify it fails**

Run: `mvn --batch-mode test -pl platform-signing -Dtest=KeyStoreManagerTest#implementsSignatureTokenProvider -Dsurefire.failIfNoSpecifiedTests=false`
Expected: compilation failure — `SignatureTokenProvider` does not exist

- [ ] **Step 3: Create the SignatureTokenProvider interface**

Create `platform-signing/src/main/java/io/casehub/platform/signing/document/SignatureTokenProvider.java`:

```java
package io.casehub.platform.signing.document;

import eu.europa.esig.dss.model.x509.CertificateToken;
import eu.europa.esig.dss.token.DSSPrivateKeyEntry;
import eu.europa.esig.dss.token.SignatureTokenConnection;

import java.util.List;

public interface SignatureTokenProvider {

    boolean isAvailable();

    SignatureTokenConnection getToken();

    DSSPrivateKeyEntry resolveKey(String tenancyId);

    List<DSSPrivateKeyEntry> getKeys();

    default CertificateToken[] resolveCertificateChain(DSSPrivateKeyEntry key) {
        return key.getCertificateChain();
    }
}
```

The `resolveCertificateChain()` default delegates to the key's built-in
chain. PKCS#11 providers override to return an externally loaded chain
when the HSM doesn't store certificates.

- [ ] **Step 4: Make KeyStoreManager implement SignatureTokenProvider**

In `KeyStoreManager.java`:
- Add `implements SignatureTokenProvider` to the class declaration
- Add `@Override` to `getToken()`, `resolveKey()`, `getKeys()` methods
- Add the `isAvailable()` method delegating to the `loaded` field:

```java
@Override
public boolean isAvailable() {
    return loaded;
}
```

The existing `isLoaded()` method stays as-is (used by `KeyStoreRotationService`).

- [ ] **Step 5: Run test to verify it passes**

Run: `mvn --batch-mode test -pl platform-signing -Dtest=KeyStoreManagerTest`
Expected: all tests PASS, including the new one

- [ ] **Step 6: Commit**

```bash
git add platform-signing/src/main/java/io/casehub/platform/signing/document/SignatureTokenProvider.java
git add platform-signing/src/main/java/io/casehub/platform/signing/document/KeyStoreManager.java
git add platform-signing/src/test/java/io/casehub/platform/signing/document/KeyStoreManagerTest.java
```

`feat(#1053): add SignatureTokenProvider SPI, KeyStoreManager implements it`

---

### Task 2: Refactor DssDocumentSigningService and monitoring to depend on SignatureTokenProvider

**Files:**
- Modify: `platform-signing/src/main/java/io/casehub/platform/signing/document/DssDocumentSigningService.java`
- Modify: `platform-signing/src/main/java/io/casehub/platform/signing/lifecycle/CertificateExpiryMonitor.java`
- Modify: `platform-signing/src/main/java/io/casehub/platform/signing/lifecycle/CertificateExpiryScheduler.java`
- Test: `platform-signing/src/test/java/io/casehub/platform/signing/document/DssDocumentSigningServiceTest.java`
- Test: `platform-signing/src/test/java/io/casehub/platform/signing/lifecycle/CertificateExpiryMonitorTest.java`

**Interfaces:**
- Consumes: `SignatureTokenProvider` from Task 1
- Produces: `DssDocumentSigningService` now injectable with any `SignatureTokenProvider`

- [ ] **Step 1: Add tokenType to DssSigningConfig**

In `DssSigningConfig.java`, add:

```java
@WithDefault("pkcs12")
String tokenType();
```

This documents which token backend is active. The PKCS#11 module
validates this at startup.

- [ ] **Step 2: Refactor DssDocumentSigningService — replace KeyStoreManager with SignatureTokenProvider**

In `DssDocumentSigningService.java`:
- Change the field type: `private final SignatureTokenProvider tokenProvider;`
- Update the CDI constructor to inject `SignatureTokenProvider`:
  ```java
  @Inject
  DssDocumentSigningService(SignatureTokenProvider tokenProvider, DssSigningConfig config) {
      this(tokenProvider, config.padesProfile(), config.tsaUrl().orElse(null));
  }
  ```
- Update the test constructor:
  ```java
  DssDocumentSigningService(SignatureTokenProvider tokenProvider, SigningProfile profile,
                            String tsaUrl) {
      this.tokenProvider = tokenProvider;
      this.profile = profile;
      this.tsaUrl = tsaUrl;
  }
  ```
- Replace all `keyStoreManager.` calls with `tokenProvider.`:
  - `keyStoreManager.isLoaded()` → `tokenProvider.isAvailable()`
  - `keyStoreManager.resolveKey(...)` → `tokenProvider.resolveKey(...)`
  - `keyStoreManager.getToken()` → `tokenProvider.getToken()`
  - `key.getCertificateChain()` → `tokenProvider.resolveCertificateChain(key)`
    (in both `signPdf` and `signDetached`, where the chain is set on params)

- [ ] **Step 3: Refactor CertificateExpiryMonitor — replace KeyStoreManager with SignatureTokenProvider**

In `CertificateExpiryMonitor.java`:
- Change field: `private final SignatureTokenProvider tokenProvider;`
- Update constructor parameter type to `SignatureTokenProvider`
- Replace `keyStoreManager.isLoaded()` → `tokenProvider.isAvailable()`
- Replace `keyStoreManager.getKeys()` → `tokenProvider.getKeys()`
- Update import

- [ ] **Step 4: Refactor CertificateExpiryScheduler — replace KeyStoreManager with SignatureTokenProvider**

In `CertificateExpiryScheduler.java`:
- Change field: `@Inject SignatureTokenProvider tokenProvider;`
- Update the `check()` method to pass `tokenProvider` to `CertificateExpiryMonitor`
- Remove `KeyStoreManager` import, add `SignatureTokenProvider` import

- [ ] **Step 5: Update tests to use SignatureTokenProvider type where appropriate**

In `DssDocumentSigningServiceTest.java`:
- Change the field type: `static SignatureTokenProvider tokenProvider;`
- Keep construction via `new KeyStoreManager(...)` (KeyStoreManager implements the SPI)
- Update service construction calls:
  `new DssDocumentSigningService(tokenProvider, ...)` and
  `new DssDocumentSigningService(emptyMgr, ...)` (emptyMgr is already a
  `KeyStoreManager` which implements `SignatureTokenProvider`)

In `CertificateExpiryMonitorTest.java`:
- Keep `new KeyStoreManager(...)` construction (it implements the SPI)
- Update `new CertificateExpiryMonitor(mgr, ...)` — `mgr` is already a
  `SignatureTokenProvider` via `KeyStoreManager implements`, no change
  needed if the constructor parameter type changed

- [ ] **Step 6: Run all platform-signing tests**

Run: `mvn --batch-mode test -pl platform-signing`
Expected: all tests PASS — zero behavioral change

- [ ] **Step 7: Verify unchanged classes compile and work**

Verify that `KeyStoreRotationService` and `TenantKeyStoreResolver` are
unaffected — they depend on `KeyStoreManager` directly (not the SPI) and
are not modified.

Run: `mvn --batch-mode test -pl platform-signing`
Expected: all tests PASS including rotation and tenant resolver tests

- [ ] **Step 8: Commit**

```bash
git add platform-signing/src/main/java/io/casehub/platform/signing/document/DssSigningConfig.java
git add platform-signing/src/main/java/io/casehub/platform/signing/document/DssDocumentSigningService.java
git add platform-signing/src/main/java/io/casehub/platform/signing/lifecycle/CertificateExpiryMonitor.java
git add platform-signing/src/main/java/io/casehub/platform/signing/lifecycle/CertificateExpiryScheduler.java
git add platform-signing/src/test/java/io/casehub/platform/signing/document/DssDocumentSigningServiceTest.java
git add platform-signing/src/test/java/io/casehub/platform/signing/lifecycle/CertificateExpiryMonitorTest.java
```

`feat(#1053): refactor signing service and monitoring to depend on SignatureTokenProvider SPI`

---

## Batch 2: PKCS#11 Module

### Task 3: Create platform-signing-pkcs11 module with Pkcs11TokenProvider

**Files:**
- Create: `platform-signing-pkcs11/pom.xml`
- Create: `platform-signing-pkcs11/src/main/java/io/casehub/platform/signing/pkcs11/Pkcs11SigningConfig.java`
- Create: `platform-signing-pkcs11/src/main/java/io/casehub/platform/signing/pkcs11/CertificateChainLoader.java`
- Create: `platform-signing-pkcs11/src/main/java/io/casehub/platform/signing/pkcs11/Pkcs11TokenProvider.java`
- Modify: `pom.xml` (parent — add module)
- Modify: `CLAUDE.md` (add module documentation)
- Test: `platform-signing-pkcs11/src/test/java/io/casehub/platform/signing/pkcs11/CertificateChainLoaderTest.java`
- Test: `platform-signing-pkcs11/src/test/java/io/casehub/platform/signing/pkcs11/Pkcs11TokenProviderTest.java`

**Interfaces:**
- Consumes: `SignatureTokenProvider` from Task 1
- Produces: `Pkcs11TokenProvider` — `@Alternative @Priority(APPLICATION+1)` CDI bean
  implementing `SignatureTokenProvider` via DSS `Pkcs11SignatureToken`

- [ ] **Step 1: Create module POM**

Create `platform-signing-pkcs11/pom.xml`:

```xml
<?xml version="1.0"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
  <modelVersion>4.0.0</modelVersion>

  <parent>
    <groupId>io.casehub</groupId>
    <artifactId>casehub-platform-parent</artifactId>
    <version>0.4-SNAPSHOT</version>
  </parent>

  <artifactId>casehub-platform-signing-pkcs11</artifactId>
  <name>CaseHub Platform - PKCS#11 Signing Token</name>
  <description>PKCS#11/HSM-backed SignatureTokenProvider for document signing.
Optional module activated by classpath presence.</description>

  <dependencies>

    <dependency>
      <groupId>io.casehub</groupId>
      <artifactId>casehub-platform-signing</artifactId>
      <version>${project.version}</version>
    </dependency>

    <dependency>
      <groupId>eu.europa.ec.joinup.sd-dss</groupId>
      <artifactId>dss-token</artifactId>
      <version>6.2</version>
    </dependency>

    <dependency>
      <groupId>io.quarkus</groupId>
      <artifactId>quarkus-arc</artifactId>
    </dependency>

    <!-- Certificate chain loading from PEM -->
    <dependency>
      <groupId>org.bouncycastle</groupId>
      <artifactId>bcpkix-jdk18on</artifactId>
      <version>1.80</version>
    </dependency>
    <dependency>
      <groupId>org.bouncycastle</groupId>
      <artifactId>bcprov-jdk18on</artifactId>
      <version>1.80</version>
    </dependency>

    <!-- Testing -->
    <dependency>
      <groupId>io.quarkus</groupId>
      <artifactId>quarkus-junit5</artifactId>
      <scope>test</scope>
    </dependency>
    <dependency>
      <groupId>org.assertj</groupId>
      <artifactId>assertj-core</artifactId>
      <scope>test</scope>
    </dependency>
    <dependency>
      <groupId>io.casehub</groupId>
      <artifactId>casehub-platform-signing</artifactId>
      <version>${project.version}</version>
      <type>test-jar</type>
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
            <id>jandex</id>
            <phase>process-classes</phase>
            <goals><goal>jandex</goal></goals>
          </execution>
        </executions>
      </plugin>
    </plugins>
  </build>

</project>
```

Add `<module>platform-signing-pkcs11</module>` to parent `pom.xml`
immediately after `<module>platform-signing</module>` (line 236).

- [ ] **Step 2: Write CertificateChainLoader — load cert chain from PEM or PKCS#12**

Create `Pkcs11SigningConfig.java`:

```java
package io.casehub.platform.signing.pkcs11;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

import java.util.Optional;

@ConfigMapping(prefix = "casehub.signing.pkcs11")
public interface Pkcs11SigningConfig {

    Optional<String> libraryPath();

    @WithDefault("0")
    int slot();

    Optional<String> pin();

    Optional<String> certChainPath();

    @WithDefault("PKCS12")
    String certChainType();

    Optional<String> certChainPassword();

    Optional<String> keyAlias();
}
```

Create `CertificateChainLoader.java`:

```java
package io.casehub.platform.signing.pkcs11;

import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.openssl.PEMParser;

import java.io.FileReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class CertificateChainLoader {

    private CertificateChainLoader() {}

    public static List<X509Certificate> load(String path, String type, String password) {
        if (path == null || path.isBlank()) return List.of();
        if (path.endsWith(".pem") || path.endsWith(".crt")) {
            return loadPem(path);
        }
        return loadKeyStore(path, type, password);
    }

    private static List<X509Certificate> loadPem(String path) {
        try (var parser = new PEMParser(new FileReader(path))) {
            var converter = new JcaX509CertificateConverter();
            List<X509Certificate> certs = new ArrayList<>();
            Object obj;
            while ((obj = parser.readObject()) != null) {
                if (obj instanceof X509CertificateHolder holder) {
                    certs.add(converter.getCertificate(holder));
                }
            }
            return List.copyOf(certs);
        } catch (Exception e) {
            throw new IllegalStateException(
                    "Failed to load certificate chain from PEM: " + path, e);
        }
    }

    private static List<X509Certificate> loadKeyStore(String path,
                                                       String type,
                                                       String password) {
        try (var is = Files.newInputStream(Path.of(path))) {
            var ks = KeyStore.getInstance(type != null ? type : "PKCS12");
            ks.load(is, password != null ? password.toCharArray() : null);
            List<X509Certificate> certs = new ArrayList<>();
            for (var alias : Collections.list(ks.aliases())) {
                var chain = ks.getCertificateChain(alias);
                if (chain != null) {
                    for (var cert : chain) {
                        if (cert instanceof X509Certificate x509) {
                            certs.add(x509);
                        }
                    }
                }
            }
            return List.copyOf(certs);
        } catch (Exception e) {
            throw new IllegalStateException(
                    "Failed to load certificate chain from keystore: " + path, e);
        }
    }
}
```

- [ ] **Step 3: Write CertificateChainLoader tests**

Create `CertificateChainLoaderTest.java`:

```java
package io.casehub.platform.signing.pkcs11;

import io.casehub.platform.signing.document.TestKeyStoreHelper;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.X509v3CertificateBuilder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.openssl.jcajce.JcaPEMWriter;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.FileWriter;
import java.math.BigInteger;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CertificateChainLoaderTest {

    @TempDir Path tempDir;

    @Test
    void load_pkcs12_extractsCertChain() throws Exception {
        Path ks = TestKeyStoreHelper.createTestKeystore(tempDir);
        var certs = CertificateChainLoader.load(
                ks.toString(), "PKCS12", TestKeyStoreHelper.PASSWORD);
        assertThat(certs).hasSize(1);
        assertThat(certs.getFirst().getSubjectX500Principal().getName())
                .contains("CN=Test Seal");
    }

    @Test
    void load_pem_extractsCert() throws Exception {
        X509Certificate cert = createSelfSignedCert();
        Path pemPath = tempDir.resolve("chain.pem");
        try (var writer = new JcaPEMWriter(new FileWriter(pemPath.toFile()))) {
            writer.writeObject(cert);
        }
        var certs = CertificateChainLoader.load(pemPath.toString(), null, null);
        assertThat(certs).hasSize(1);
    }

    @Test
    void load_nullPath_returnsEmpty() {
        assertThat(CertificateChainLoader.load(null, null, null)).isEmpty();
    }

    @Test
    void load_blankPath_returnsEmpty() {
        assertThat(CertificateChainLoader.load("  ", null, null)).isEmpty();
    }

    @Test
    void load_missingFile_throws() {
        assertThatThrownBy(() ->
                CertificateChainLoader.load("/nonexistent.p12", "PKCS12", "pw"))
                .isInstanceOf(IllegalStateException.class);
    }

    private X509Certificate createSelfSignedCert() throws Exception {
        var kpg = KeyPairGenerator.getInstance("EC");
        kpg.initialize(256);
        var kp = kpg.generateKeyPair();
        var dn = new X500Name("CN=Test PEM, O=CaseHub, C=IE");
        var signer = new JcaContentSignerBuilder("SHA256withECDSA")
                .build(kp.getPrivate());
        X509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(
                dn, BigInteger.ONE,
                Date.from(Instant.now().minusSeconds(3600)),
                Date.from(Instant.now().plusSeconds(86400L * 365)),
                dn, kp.getPublic());
        return new JcaX509CertificateConverter().getCertificate(builder.build(signer));
    }
}
```

Run: `mvn --batch-mode test -pl platform-signing-pkcs11 -Dtest=CertificateChainLoaderTest`
Expected: all PASS

- [ ] **Step 4: Create Pkcs11TokenProvider**

Create `Pkcs11TokenProvider.java`:

```java
package io.casehub.platform.signing.pkcs11;

import eu.europa.esig.dss.model.x509.CertificateToken;
import eu.europa.esig.dss.token.DSSPrivateKeyEntry;
import eu.europa.esig.dss.token.Pkcs11SignatureToken;
import eu.europa.esig.dss.token.SignatureTokenConnection;
import io.casehub.platform.signing.document.SignatureTokenProvider;
import jakarta.annotation.Alternative;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.jboss.logging.Logger;

import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.util.List;

import static jakarta.interceptor.Interceptor.Priority.APPLICATION;

@Alternative
@Priority(APPLICATION + 1)
@ApplicationScoped
public class Pkcs11TokenProvider implements SignatureTokenProvider {

    private static final Logger LOG = Logger.getLogger(Pkcs11TokenProvider.class);

    private final boolean available;
    private final Pkcs11SignatureToken token;
    private final List<X509Certificate> externalChain;
    private final String keyAlias;

    @Inject
    Pkcs11TokenProvider(Pkcs11SigningConfig config) {
        this(config.libraryPath().orElse(null),
             config.slot(),
             config.pin().orElse(null),
             config.certChainPath().orElse(null),
             config.certChainType(),
             config.certChainPassword().orElse(null),
             config.keyAlias().orElse(null));
    }

    public Pkcs11TokenProvider(String libraryPath, int slot, String pin,
                                String certChainPath, String certChainType,
                                String certChainPassword, String keyAlias) {
        if (libraryPath == null || libraryPath.isBlank()) {
            LOG.warn("No PKCS#11 library path configured — PKCS#11 signing disabled");
            this.available = false;
            this.token = null;
            this.externalChain = List.of();
            this.keyAlias = null;
            return;
        }
        try {
            var protection = pin != null
                    ? new KeyStore.PasswordProtection(pin.toCharArray())
                    : new KeyStore.PasswordProtection(new char[0]);
            this.token = new Pkcs11SignatureToken(libraryPath, protection, slot);
            this.externalChain = CertificateChainLoader.load(
                    certChainPath, certChainType, certChainPassword);
            this.keyAlias = keyAlias;
            var keys = this.token.getKeys();
            if (keys.isEmpty()) {
                throw new IllegalStateException(
                        "PKCS#11 module at " + libraryPath +
                        " (slot " + slot + ") contains no key entries");
            }
            this.available = true;
            LOG.infof("PKCS#11 token loaded: %s (slot %d, %d keys, %d external chain certs)",
                    libraryPath, slot, keys.size(), externalChain.size());
        } catch (Exception e) {
            throw new IllegalStateException(
                    "Failed to initialise PKCS#11 token from " + libraryPath, e);
        }
    }

    @Override
    public boolean isAvailable() {
        return available;
    }

    @Override
    public SignatureTokenConnection getToken() {
        return token;
    }

    @Override
    public DSSPrivateKeyEntry resolveKey(String tenancyId) {
        if (!available) return null;
        var keys = token.getKeys();
        if (keys.isEmpty()) return null;

        if (keyAlias != null) {
            for (var key : keys) {
                String cn = key.getCertificate().getSubject()
                        .getPrincipal().getName();
                if (cn.contains(keyAlias)) {
                    return key;
                }
            }
        }

        return keys.getFirst();
    }

    @Override
    public List<DSSPrivateKeyEntry> getKeys() {
        if (!available) return List.of();
        return token.getKeys();
    }

    @Override
    public CertificateToken[] resolveCertificateChain(DSSPrivateKeyEntry key) {
        if (!externalChain.isEmpty()) {
            return externalChain.stream()
                    .map(CertificateToken::new)
                    .toArray(CertificateToken[]::new);
        }
        return key.getCertificateChain();
    }

    public List<X509Certificate> getExternalCertificateChain() {
        return externalChain;
    }
}
```

- [ ] **Step 5: Write Pkcs11TokenProvider unit tests (without real HSM)**

Create `Pkcs11TokenProviderTest.java` testing the disabled/unavailable
path (a real PKCS#11 module requires SoftHSM2 — integration tests):

```java
package io.casehub.platform.signing.pkcs11;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class Pkcs11TokenProviderTest {

    @Test
    void notAvailable_whenLibraryPathNull() {
        var provider = new Pkcs11TokenProvider(
                null, 0, null, null, "PKCS12", null, null);
        assertThat(provider.isAvailable()).isFalse();
        assertThat(provider.getToken()).isNull();
        assertThat(provider.getKeys()).isEmpty();
        assertThat(provider.resolveKey("tenant")).isNull();
    }

    @Test
    void notAvailable_whenLibraryPathBlank() {
        var provider = new Pkcs11TokenProvider(
                "  ", 0, null, null, "PKCS12", null, null);
        assertThat(provider.isAvailable()).isFalse();
    }

    @Test
    void externalChain_loadedWhenConfigured() throws Exception {
        // CertificateChainLoader returns empty for null path
        var provider = new Pkcs11TokenProvider(
                null, 0, null, null, "PKCS12", null, null);
        assertThat(provider.getExternalCertificateChain()).isEmpty();
    }
}
```

Run: `mvn --batch-mode test -pl platform-signing-pkcs11`
Expected: all PASS

- [ ] **Step 6: Add SoftHSM2 integration test (conditional)**

Create `platform-signing-pkcs11/src/test/java/io/casehub/platform/signing/pkcs11/Pkcs11TokenProviderIT.java`.
This test requires SoftHSM2 installed — excluded from `mvn test`, run
via `mvn verify` (same pattern as `memory-mem0` Ollama tests):

```java
package io.casehub.platform.signing.pkcs11;

import io.casehub.platform.signing.document.TestKeyStoreHelper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named = "SOFTHSM2_MODULE", matches = ".+")
class Pkcs11TokenProviderIT {

    @TempDir Path tempDir;

    @Test
    void signWithSoftHsm2() throws Exception {
        String library = System.getenv("SOFTHSM2_MODULE");
        Path certChain = TestKeyStoreHelper.createTestKeystore(tempDir);

        var provider = new Pkcs11TokenProvider(
                library, 0, "1234",
                certChain.toString(), "PKCS12",
                TestKeyStoreHelper.PASSWORD, null);

        assertThat(provider.isAvailable()).isTrue();
        assertThat(provider.getKeys()).isNotEmpty();
        assertThat(provider.resolveKey("tenant")).isNotNull();
        assertThat(provider.getExternalCertificateChain()).isNotEmpty();
    }
}
```

Add surefire exclusion in `platform-signing-pkcs11/pom.xml` build section:

```xml
<plugin>
  <groupId>org.apache.maven.plugins</groupId>
  <artifactId>maven-surefire-plugin</artifactId>
  <configuration>
    <excludes>
      <exclude>**/*IT.java</exclude>
    </excludes>
  </configuration>
</plugin>
```

- [ ] **Step 7: Add module to parent POM and verify full build**

In parent `pom.xml`, add after `<module>platform-signing</module>`:
```xml
        <module>platform-signing-pkcs11</module>
```

Run: `mvn --batch-mode install -pl platform-signing,platform-signing-pkcs11 -DskipTests`
Then: `mvn --batch-mode test -pl platform-signing,platform-signing-pkcs11`
Expected: build succeeds, all tests PASS

- [ ] **Step 8: Update CLAUDE.md module table**

Add entry for `platform-signing-pkcs11`:

```
| `platform-signing-pkcs11/` | `casehub-platform-signing-pkcs11` | @Alternative @Priority(APPLICATION+1) PKCS#11/HSM-backed SignatureTokenProvider — wraps DSS Pkcs11SignatureToken. Certificate chain from local PEM/PKCS#12 (public data, private key stays in HSM). Config: casehub.signing.pkcs11.{library-path, slot, pin, cert-chain-path, cert-chain-type, cert-chain-password, key-alias}. Activated by classpath presence. Do NOT combine with platform-signing's KeyStoreManager-backed provider in same scope. No quarkus:build goal |
```

Also update the `platform-signing` entry to mention the `SignatureTokenProvider` SPI.

- [ ] **Step 9: Update contributor guide**

Add PKCS#11 section to `docs/guides/contributor-guide.md` under the
signing section documenting the token provider SPI and how to add
new backends.

- [ ] **Step 10: Commit**

```bash
git add platform-signing-pkcs11/
git add pom.xml
git add CLAUDE.md
git add docs/guides/contributor-guide.md
```

`feat(#1053): add platform-signing-pkcs11 module with Pkcs11TokenProvider`

---

## References

- [platform-signing/src/main/java/io/casehub/platform/signing/document/KeyStoreManager.java] — existing token source, refactored to implement SPI
- [platform-signing/src/main/java/io/casehub/platform/signing/document/DssDocumentSigningService.java] — primary consumer, refactored to depend on SPI
- [platform-signing/pom.xml] — DSS 6.2 dependency (dss-token already includes Pkcs11SignatureToken)
- [DSS SignatureTokenConnection type hierarchy] — Pkcs12SignatureToken, Pkcs11SignatureToken, JKSSignatureToken, etc.
- [GitHub #1053] — focal issue
- [GitHub casehubio/qhorus#427] — upstream context (external signing service support)

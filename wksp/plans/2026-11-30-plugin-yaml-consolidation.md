# Plugin YAML Consolidation Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use
> subagent-driven-development (recommended) or executing-plans to
> implement this plan task-by-task. Each task follows TDD
> (test-driven-development) and uses ide-tooling for structural
> editing. Steps use checkbox (`- [ ]`) syntax for tracking.

**Focal issue:** #255 — Goal model: plugin YAML consolidation — adopt platform Walker, @Plugin, DomainVariableSource
**Issue group:** #255

**Goal:** Replace desiredstate's flat step parser with platform Walker for full control flow, convert domain primitives to @Plugin records with APT code generation, and unify variable resolution via DomainVariableSource.

**Architecture:** Three workstreams across two repos. Platform gets one additive change (move DomainVariableSource to yaml-core, add VariableResolver.withDomainSources()). Desiredstate's plugin module replaces PluginParser.parseSteps() with Walker.resolve(), converts 4 primitives to @Plugin records, and wires DomainVariableSource for ${spec.*}/${auth.*}. Goal module changes AchieveAction to Walker-resolved List<ResolvedStep>.

**Tech Stack:** Java 21, Quarkus (CDI), Maven, platform yaml-core/yaml-plugin-api/yaml-plugin-processor/yaml-step-runtime

## Global Constraints

- Pre-release: no backward-compatibility shims, full replacement, no technical debt
- All existing tests must pass after each batch
- Build with slot-local `.m2`: `./mvn clean install` from repo dir
- Platform must be `mvn install`ed to slot `.m2` before desiredstate can see changes
- Use `ide_move_file` for file moves, `ide_refactor_safe_delete` for deletions, `ide_refactor_rename` for renames

---

## Batch 1: Platform — VariableResolver DomainVariableSource bridge

### Task 1: Move DomainVariableSource to yaml-core and add withDomainSources()

DomainVariableSource is currently in yaml-plugin-api but has no plugin-specific dependencies — it's a pure variable resolution interface. Moving it to yaml-core allows VariableResolver to reference it directly.

**Files:**
- Move: `platform/yaml-plugin-api/src/main/java/io/casehub/yaml/plugin/api/DomainVariableSource.java` → `platform/yaml-core/src/main/java/io/casehub/yaml/core/resolver/DomainVariableSource.java` (use `ide_move_file`)
- Modify: `platform/yaml-core/src/main/java/io/casehub/yaml/core/resolver/VariableResolver.java` — add withDomainSources() method
- Modify: `platform/yaml-step-runtime/src/main/java/io/casehub/yaml/step/resolver/PlatformVariableSource.java` — update import
- Test: `platform/yaml-core/src/test/java/io/casehub/yaml/core/resolver/VariableResolverDomainSourceTest.java`

**Interfaces:**
- Produces: `VariableResolver.withDomainSources(List<DomainVariableSource>)` — returns new VariableResolver with all source prefixes registered as object scopes

- [ ] **Step 1: Write failing test for withDomainSources()**

```java
package io.casehub.yaml.core.resolver;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class VariableResolverDomainSourceTest {

    @Test
    void domainSourcesResolveByPrefix() {
        DomainVariableSource specSource = new DomainVariableSource() {
            @Override public String prefix() { return "spec"; }
            @Override public Object resolve(String path) {
                return Map.of("name", "test-service", "port", 8080).get(path);
            }
        };
        DomainVariableSource authSource = new DomainVariableSource() {
            @Override public String prefix() { return "auth"; }
            @Override public Object resolve(String path) {
                return Map.of("token", "secret-123").get(path);
            }
        };

        var resolver = new VariableResolver(Map.of(), Set.of())
                .withDomainSources(List.of(specSource, authSource));

        assertEquals("test-service", resolver.resolve("${spec.name}"));
        assertEquals(8080, resolver.resolve("${spec.port}"));
        assertEquals("secret-123", resolver.resolve("${auth.token}"));
    }

    @Test
    void domainSourcesComposeWithExistingScopes() {
        DomainVariableSource specSource = new DomainVariableSource() {
            @Override public String prefix() { return "spec"; }
            @Override public Object resolve(String path) { return "spec-value"; }
        };

        var resolver = new VariableResolver(Map.of(), Set.of())
                .withObjectScope("existing", name -> "existing-value")
                .withDomainSources(List.of(specSource));

        assertEquals("spec-value", resolver.resolve("${spec.anything}"));
        assertEquals("existing-value", resolver.resolve("${existing.anything}"));
    }

    @Test
    void emptyDomainSourcesListIsNoOp() {
        var base = new VariableResolver(Map.of(), Set.of());
        var result = base.withDomainSources(List.of());
        assertNotNull(result);
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./mvn test -pl yaml-core -Dtest=VariableResolverDomainSourceTest -f platform/pom.xml`
Expected: compilation error — `withDomainSources` method does not exist

- [ ] **Step 3: Move DomainVariableSource to yaml-core**

Use `ide_move_file` to move `DomainVariableSource.java` from `platform/yaml-plugin-api/src/main/java/io/casehub/yaml/plugin/api/` to `platform/yaml-core/src/main/java/io/casehub/yaml/core/resolver/`. IntelliJ will update the package declaration and all import references automatically.

Verify the interface after move:
```java
package io.casehub.yaml.core.resolver;

public interface DomainVariableSource {
    String prefix();
    Object resolve(String path);
}
```

- [ ] **Step 4: Add withDomainSources() to VariableResolver**

Add after the existing `withObjectScope` methods (around line 65 of VariableResolver.java):

```java
public VariableResolver withDomainSources(List<DomainVariableSource> sources) {
    VariableResolver r = this;
    for (DomainVariableSource source : sources) {
        r = r.withObjectScope(source.prefix(), source::resolve);
    }
    return r;
}
```

Add import: `import java.util.List;` (if not already present).

- [ ] **Step 5: Run tests to verify they pass**

Run: `./mvn test -pl yaml-core -Dtest=VariableResolverDomainSourceTest -f platform/pom.xml`
Expected: 3 tests PASS

- [ ] **Step 6: Verify PlatformVariableSource import updated**

Check that `PlatformVariableSource.java` in yaml-step-runtime now imports `io.casehub.yaml.core.resolver.DomainVariableSource` (should have been updated by `ide_move_file`). If not, update manually.

- [ ] **Step 7: Full platform build**

Run: `./mvn clean install -f platform/pom.xml`
Expected: BUILD SUCCESS — all existing tests pass

- [ ] **Step 8: Commit**

```bash
git -C platform add -A
git commit -m "feat: move DomainVariableSource to yaml-core, add VariableResolver.withDomainSources() Refs casehubio/casehub-desiredstate#255"
```

---

## Batch 2: @Plugin record conversions + registrar cleanup

### Task 2: Convert domain primitives to @Plugin records

Convert CompareStatePrimitive, JsonExtractPrimitive, GraphqlCallPrimitive, and ApprovalGatePrimitive from hand-coded Action implementations to @Plugin records with APT code generation.

**Files:**
- Modify: `desiredstate/plugin/runtime/pom.xml` — add yaml-plugin-processor annotation processor
- Create: `desiredstate/plugin/runtime/src/main/java/io/casehub/desiredstate/plugin/runtime/primitives/CompareStatePlugin.java`
- Create: `desiredstate/plugin/runtime/src/main/java/io/casehub/desiredstate/plugin/runtime/primitives/JsonExtractPlugin.java`
- Create: `desiredstate/plugin/runtime/src/main/java/io/casehub/desiredstate/plugin/runtime/primitives/GraphqlCallPlugin.java`
- Create: `desiredstate/plugin/runtime/src/main/java/io/casehub/desiredstate/plugin/runtime/primitives/ApprovalGatePlugin.java`
- Delete: `desiredstate/plugin/runtime/src/main/java/io/casehub/desiredstate/plugin/runtime/primitives/CompareStatePrimitive.java` (use `ide_refactor_safe_delete`)
- Delete: `desiredstate/plugin/runtime/src/main/java/io/casehub/desiredstate/plugin/runtime/primitives/JsonExtractPrimitive.java` (use `ide_refactor_safe_delete`)
- Delete: `desiredstate/plugin/runtime/src/main/java/io/casehub/desiredstate/plugin/runtime/primitives/GraphqlCallPrimitive.java` (use `ide_refactor_safe_delete`)
- Delete: `desiredstate/plugin/runtime/src/main/java/io/casehub/desiredstate/plugin/runtime/primitives/ApprovalGatePrimitive.java` (use `ide_refactor_safe_delete`)
- Test: `desiredstate/plugin/runtime/src/test/java/io/casehub/desiredstate/plugin/runtime/primitives/PluginRecordTest.java`

**Interfaces:**
- Consumes: platform @Plugin annotation, @Required, @Optional, @Execute from yaml-plugin-api
- Produces: 4 @Plugin records auto-registered via AptPluginSource into PluginRegistry at `compare-state`, `json-extract`, `graphql-call`, `approval-gate`

- [ ] **Step 1: Configure APT processor in plugin/runtime pom.xml**

Add to the `maven-compiler-plugin` configuration in `desiredstate/plugin/runtime/pom.xml`:

```xml
<annotationProcessorPaths>
    <path>
        <groupId>io.casehub</groupId>
        <artifactId>casehub-platform-yaml-plugin-processor</artifactId>
        <version>${casehub-platform.version}</version>
    </path>
</annotationProcessorPaths>
```

Verify `casehub-platform-yaml-plugin-api` is already a dependency (it is, transitively via `casehub-platform-yaml-step-runtime`). If not explicit, add it.

- [ ] **Step 2: Check parameter naming convention**

Before writing @Plugin records, verify how the APT binder maps record component names to Map<String,Object> keys. Read `platform/yaml-plugin-processor/src/main/java/io/casehub/yaml/plugin/processor/BinderEmitter.java` to confirm whether it uses exact component names or converts camelCase to kebab-case.

This matters for CompareStatePrimitive whose current params are `absent-when`, `drifted-when`, `present-when` (kebab-case). If the binder uses exact names, record components must match the YAML keys.

- [ ] **Step 3: Write failing tests for all 4 @Plugin records**

```java
package io.casehub.desiredstate.plugin.runtime.primitives;

import io.casehub.yaml.step.catalog.Walker;
import io.casehub.yaml.step.catalog.CompositePluginRegistry;
import io.casehub.yaml.step.catalog.AptPluginSource;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PluginRecordTest {

    private static CompositePluginRegistry registry;

    @BeforeAll
    static void setupRegistry() {
        registry = new CompositePluginRegistry();
        new AptPluginSource(new ObjectMapper()).populate(registry);
    }

    @Test
    void compareStateRegistered() {
        assertNotNull(registry.resolve("compare-state"),
            "compare-state should be auto-registered via APT");
    }

    @Test
    void jsonExtractRegistered() {
        assertNotNull(registry.resolve("json-extract"),
            "json-extract should be auto-registered via APT");
    }

    @Test
    void graphqlCallRegistered() {
        assertNotNull(registry.resolve("graphql-call"),
            "graphql-call should be auto-registered via APT");
    }

    @Test
    void approvalGateRegistered() {
        assertNotNull(registry.resolve("approval-gate"),
            "approval-gate should be auto-registered via APT");
    }
}
```

- [ ] **Step 4: Run tests to verify they fail**

Run: `./mvn test -pl plugin/runtime -Dtest=PluginRecordTest -f desiredstate/pom.xml`
Expected: FAIL — the @Plugin records don't exist yet

- [ ] **Step 5: Create CompareStatePlugin**

```java
package io.casehub.desiredstate.plugin.runtime.primitives;

import io.casehub.yaml.plugin.api.Plugin;
import io.casehub.yaml.plugin.api.Optional;
import io.casehub.yaml.plugin.api.Execute;
import io.casehub.yaml.step.catalog.Result;
import io.casehub.desiredstate.plugin.runtime.ConditionEvaluator;
import java.util.Map;

@Plugin(value = "compare-state", capability = "desired-state",
        description = "Evaluate conditions to determine node status")
public record CompareStatePlugin(
        @Optional String absentWhen,
        @Optional String driftedWhen,
        @Optional String presentWhen) {

    @Execute
    public Result run(ConditionEvaluator conditionEvaluator) {
        if (absentWhen != null && conditionEvaluator.evaluate(absentWhen)) {
            return Result.success(Map.of("nodeStatus", "ABSENT"));
        }
        if (driftedWhen != null && conditionEvaluator.evaluate(driftedWhen)) {
            return Result.success(Map.of("nodeStatus", "DRIFTED"));
        }
        if (presentWhen != null && conditionEvaluator.evaluate(presentWhen)) {
            return Result.success(Map.of("nodeStatus", "PRESENT"));
        }
        return Result.success(Map.of("nodeStatus", "UNKNOWN"));
    }
}
```

**Note:** If Step 2 reveals the binder uses exact component names (no camelCase→kebab conversion), and existing YAML uses `absent-when`, then either: (a) add a `@Name("absent-when")` annotation if one exists, or (b) rename YAML params to camelCase. The user accepts full replacement.

- [ ] **Step 6: Create JsonExtractPlugin**

```java
package io.casehub.desiredstate.plugin.runtime.primitives;

import io.casehub.yaml.plugin.api.Plugin;
import io.casehub.yaml.plugin.api.Required;
import io.casehub.yaml.plugin.api.Optional;
import io.casehub.yaml.plugin.api.Execute;
import io.casehub.yaml.step.catalog.Result;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.HashMap;
import java.util.Map;

@Plugin(value = "json-extract", capability = "desired-state",
        description = "Extract fields from JSON using dot-path expressions")
public record JsonExtractPlugin(
        @Required Object input,
        @Required Map<String, String> fields) {

    @Execute
    public Result run(ObjectMapper mapper) {
        JsonNode root = mapper.valueToTree(input);
        Map<String, Object> extracted = new HashMap<>();
        for (var entry : fields.entrySet()) {
            JsonNode value = resolvePath(root, entry.getValue());
            if (value != null && !value.isMissingNode()) {
                extracted.put(entry.getKey(), nodeToValue(value));
            }
        }
        return Result.success(extracted);
    }

    private JsonNode resolvePath(JsonNode node, String path) {
        for (String segment : path.split("\\.")) {
            if (node == null || node.isMissingNode()) return null;
            node = node.get(segment);
        }
        return node;
    }

    private Object nodeToValue(JsonNode node) {
        if (node.isTextual()) return node.asText();
        if (node.isNumber()) return node.numberValue();
        if (node.isBoolean()) return node.asBoolean();
        return node.toString();
    }
}
```

- [ ] **Step 7: Create GraphqlCallPlugin**

```java
package io.casehub.desiredstate.plugin.runtime.primitives;

import io.casehub.yaml.plugin.api.Plugin;
import io.casehub.yaml.plugin.api.Required;
import io.casehub.yaml.plugin.api.Optional;
import io.casehub.yaml.plugin.api.Execute;
import io.casehub.yaml.step.catalog.Result;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

@Plugin(value = "graphql-call", capability = "desired-state",
        description = "Execute a GraphQL query or mutation over HTTP")
public record GraphqlCallPlugin(
        @Required String url,
        @Required String query,
        @Optional Map<String, Object> variables,
        @Optional Map<String, String> headers,
        @Optional Number timeout) {

    @Execute
    public Result run(ObjectMapper mapper) {
        try {
            var body = variables != null
                    ? Map.of("query", query, "variables", variables)
                    : Map.of("query", (Object) query);
            String json = mapper.writeValueAsString(body);

            var builder = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json));

            if (headers != null) {
                headers.forEach(builder::header);
            }
            if (timeout != null) {
                builder.timeout(Duration.ofSeconds(timeout.longValue()));
            }

            var client = HttpClient.newHttpClient();
            var response = client.send(builder.build(),
                    HttpResponse.BodyHandlers.ofString());

            return Result.success(Map.of(
                    "status", response.statusCode(),
                    "body", response.body()));
        } catch (Exception e) {
            return Result.failure("GraphQL call failed: " + e.getMessage());
        }
    }
}
```

- [ ] **Step 8: Create ApprovalGatePlugin**

```java
package io.casehub.desiredstate.plugin.runtime.primitives;

import io.casehub.yaml.plugin.api.Plugin;
import io.casehub.yaml.plugin.api.Optional;
import io.casehub.yaml.plugin.api.Execute;
import io.casehub.yaml.step.catalog.Result;
import java.util.Map;

@Plugin(value = "approval-gate", capability = "desired-state",
        description = "Block step execution pending approval")
public record ApprovalGatePlugin(
        @Optional String reason,
        @Optional String approver,
        @Optional String name) {

    @Execute
    public Result run() {
        return Result.success(Map.of(
                "gateName", name != null ? name : "approval-gate",
                "reason", reason != null ? reason : "approval required",
                "status", "pending",
                "approver", approver != null ? approver : ""));
    }
}
```

- [ ] **Step 9: Run tests to verify they pass**

Run: `./mvn test -pl plugin/runtime -Dtest=PluginRecordTest -f desiredstate/pom.xml`
Expected: 4 tests PASS

- [ ] **Step 10: Delete old primitive classes**

Use `ide_refactor_safe_delete` for each:
1. `CompareStatePrimitive.java`
2. `JsonExtractPrimitive.java`
3. `GraphqlCallPrimitive.java`
4. `ApprovalGatePrimitive.java`

Safe delete will flag any remaining references. The main consumer is `DesiredStatePrimitiveRegistrar` — that's deleted in Task 3.

If safe_delete is blocked by references, note them and handle in Task 3 (they should all be in DesiredStatePrimitiveRegistrar).

- [ ] **Step 11: Commit**

```bash
git -C desiredstate add -A
git commit -m "feat: convert 4 domain primitives to @Plugin records with APT Refs #255"
```

### Task 3: Delete DesiredStatePrimitiveRegistrar and update consumers

With all 4 primitives as @Plugin records (auto-registered via AptPluginSource), the manual registrar chain is dead code.

**Files:**
- Delete: `desiredstate/plugin/runtime/src/main/java/io/casehub/desiredstate/plugin/runtime/DesiredStatePrimitiveRegistrar.java` (use `ide_refactor_safe_delete`)
- Delete: `desiredstate/plugin/runtime/src/main/java/io/casehub/desiredstate/plugin/runtime/primitives/WriterAction.java` (use `ide_refactor_safe_delete`)
- Modify: `desiredstate/plugin/runtime/src/main/java/io/casehub/desiredstate/plugin/runtime/PluginRuntimeBeans.java` — remove registrar call from pluginRegistry()
- Modify: `desiredstate/plugin/spring/src/main/java/.../DesiredStatePluginAutoConfiguration.java` — remove registrar usage
- Modify: `desiredstate/plugin/testing/src/main/java/.../PluginTestRunner.java` — remove registrar usage
- Modify: `desiredstate/plugin/runtime/src/main/java/io/casehub/desiredstate/plugin/runtime/PluginValidator.java` — remove BUILT_IN_PRIMITIVES
- Test: existing tests must pass after removal

**Interfaces:**
- Consumes: @Plugin APT auto-registration (from Task 2)

- [ ] **Step 1: Update PluginRuntimeBeans.pluginRegistry()**

In `PluginRuntimeBeans.java`, the `pluginRegistry()` method (lines 43-57) currently:
1. Creates CompositePluginRegistry
2. Calls `AptPluginSource.populate(registry)` — keep this
3. Calls `DesiredStatePrimitiveRegistrar.registerAll(registry)` — remove this

Remove the registrar call and its associated `Instance<ConditionEvaluator>` and `Instance<ObjectMapper>` parameters from the method signature (they were only needed to construct the registrar). The `AptPluginSource.populate()` call now handles all registration, including the 4 new desiredstate @Plugin records.

- [ ] **Step 2: Update Spring DesiredStatePluginAutoConfiguration**

Find and update the Spring equivalent. Remove the `DesiredStatePrimitiveRegistrar` usage (around line 76). Same change as step 1: rely on `AptPluginSource` only.

- [ ] **Step 3: Update PluginTestRunner**

In `PluginTestRunner.java` (around line 114), remove the `DesiredStatePrimitiveRegistrar.registerAll()` call. Test registry population should come from `AptPluginSource` as well.

- [ ] **Step 4: Remove BUILT_IN_PRIMITIVES from PluginValidator**

In `PluginValidator.java` (lines 17-18), remove the `BUILT_IN_PRIMITIVES` constant and any code that uses it for WriterAction gap-filling. The validator may still need the list for validation — check whether it's used for step-name validation (acceptable to keep) or only for WriterAction fallback (remove).

- [ ] **Step 5: Delete DesiredStatePrimitiveRegistrar and WriterAction**

Use `ide_refactor_safe_delete` for:
1. `DesiredStatePrimitiveRegistrar.java` — after steps 1-3 removed all references
2. `WriterAction.java` — only referenced by DesiredStatePrimitiveRegistrar

- [ ] **Step 6: Build desiredstate**

Run: `./mvn clean install -f desiredstate/pom.xml`
Expected: BUILD SUCCESS — all existing tests pass. AptPluginSource now registers the 4 desiredstate @Plugin records automatically.

- [ ] **Step 7: Commit**

```bash
git -C desiredstate add -A
git commit -m "feat: delete DesiredStatePrimitiveRegistrar — @Plugin APT auto-registration replaces it Refs #255"
```

---

## Batch 3: Walker adoption + DomainVariableSource wiring

### Task 4: Replace PluginParser.parseSteps() with Walker.resolve()

Replace the flat step parser with Walker for full control flow support. PluginParser needs a PluginRegistry parameter.

**Files:**
- Modify: `desiredstate/plugin/runtime/src/main/java/io/casehub/desiredstate/plugin/model/PluginParser.java` — replace parseSteps() with Walker, add registry parameter
- Modify: `desiredstate/plugin/runtime/src/main/java/io/casehub/desiredstate/plugin/runtime/PluginRuntimeBeans.java` — pass registry to parser
- Modify: `desiredstate/plugin/runtime/src/main/java/io/casehub/desiredstate/plugin/runtime/PluginDescriptor.java` — if needed for parser changes
- Test: `desiredstate/plugin/runtime/src/test/java/io/casehub/desiredstate/plugin/model/PluginParserWalkerTest.java`

**Interfaces:**
- Consumes: `Walker.resolve(List<Map<String,Object>>, PluginRegistry)` from platform yaml-step-runtime
- Consumes: `PluginRegistry` from PluginRuntimeBeans (produced in Task 3)
- Produces: `List<ResolvedStep>` now containing structural types (IfElseStep, ParallelStep, etc.)

- [ ] **Step 1: Write failing test — plugin YAML with control flow**

```java
package io.casehub.desiredstate.plugin.model;

import io.casehub.yaml.step.catalog.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.*;

class PluginParserWalkerTest {

    private static CompositePluginRegistry registry;

    @BeforeAll
    static void setup() {
        registry = new CompositePluginRegistry();
        new AptPluginSource(new ObjectMapper()).populate(registry);
    }

    @Test
    void walkerResolvesControlFlowInProvisionSteps() {
        String yaml = """
                name: test-plugin
                type: test-type
                spec:
                  fields:
                    - name: host
                      type: string
                provision:
                  steps:
                    - if:
                        condition: "${spec.host} != null"
                      then:
                        - rest-call:
                            url: "http://${spec.host}/api"
                            method: POST
                      else:
                        - rest-call:
                            url: "http://localhost/api"
                            method: POST
                """;
        var input = new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8));
        var model = PluginParser.parse(input, registry);

        var provisionSteps = model.provisionerDef().provisionSteps();
        assertFalse(provisionSteps.isEmpty());
        assertInstanceOf(ResolvedStep.IfElseStep.class, provisionSteps.get(0),
                "Walker should resolve if/then/else into IfElseStep");
    }

    @Test
    void walkerResolvesFlatStepsUnchanged() {
        String yaml = """
                name: simple-plugin
                type: simple-type
                spec:
                  fields:
                    - name: target
                      type: string
                actual-state:
                  steps:
                    - rest-call:
                        url: "http://localhost/status"
                        method: GET
                """;
        var input = new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8));
        var model = PluginParser.parse(input, registry);

        assertFalse(model.actualStateSteps().isEmpty());
        assertInstanceOf(ResolvedStep.PluginStep.class, model.actualStateSteps().get(0));
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./mvn test -pl plugin/runtime -Dtest=PluginParserWalkerTest -f desiredstate/pom.xml`
Expected: FAIL — `PluginParser.parse()` doesn't accept PluginRegistry parameter

- [ ] **Step 3: Modify PluginParser to use Walker**

In `PluginParser.java`:

1. Add a `parse(InputStream, PluginRegistry)` overload (or change the existing signature). The existing `parse(InputStream)` can delegate with a null/empty registry for backward compatibility during migration, or be removed entirely (full replacement).

2. Replace the body of `parseSteps(JsonNode stepsNode)`:

```java
static List<ResolvedStep> parseSteps(JsonNode stepsNode, PluginRegistry registry) {
    if (stepsNode == null || !stepsNode.isArray() || stepsNode.isEmpty()) {
        return List.of();
    }
    List<Map<String, Object>> rawSteps = YAML_MAPPER.convertValue(
            stepsNode, new TypeReference<List<Map<String, Object>>>() {});
    return Walker.resolve(rawSteps, registry);
}
```

3. Update all internal call sites (lines 43, 192-195) to pass the registry.

4. Add imports: `Walker`, `TypeReference`.

- [ ] **Step 4: Update PluginRuntimeBeans to pass registry to parser**

In `discoverPluginModels()` (line 121), `PluginParser.parse(inputStream)` is called without a registry. Change to `PluginParser.parse(inputStream, registry)`. The registry is already available in the class — it's produced by the `pluginRegistry()` method. Wire the dependency so `discoverPluginModels()` runs after registry creation.

- [ ] **Step 5: Check plugin/deployment module**

Verify whether `YamlPluginProcessor` in `plugin/deployment/` also calls `PluginParser.parseSteps()`. If so, update it similarly. The deployment module validates at build time — it may need a minimal registry or can pass an empty one for validation-only purposes.

- [ ] **Step 6: Run tests to verify they pass**

Run: `./mvn test -pl plugin/runtime -Dtest=PluginParserWalkerTest -f desiredstate/pom.xml`
Expected: 2 tests PASS

- [ ] **Step 7: Run existing PluginParser tests**

Run: `./mvn test -pl plugin/runtime -f desiredstate/pom.xml`
Expected: all existing tests PASS — flat step YAML still works via Walker

- [ ] **Step 8: Commit**

```bash
git -C desiredstate add -A
git commit -m "feat: replace PluginParser.parseSteps() with Walker.resolve() — full control flow Refs #255"
```

### Task 5: Create DomainVariableSource beans and replace duplicated buildResolver()

Create SpecVariableSource and AuthVariableSource, then replace the duplicated manual VariableResolver wiring in YamlPluginProvisioner and YamlPluginActualStateAdapter.

**Files:**
- Create: `desiredstate/plugin/runtime/src/main/java/io/casehub/desiredstate/plugin/runtime/SpecVariableSource.java`
- Create: `desiredstate/plugin/runtime/src/main/java/io/casehub/desiredstate/plugin/runtime/AuthVariableSource.java`
- Modify: `desiredstate/plugin/runtime/src/main/java/io/casehub/desiredstate/plugin/runtime/YamlPluginProvisioner.java` — replace buildResolver()
- Modify: `desiredstate/plugin/runtime/src/main/java/io/casehub/desiredstate/plugin/runtime/YamlPluginActualStateAdapter.java` — replace buildResolver()
- Modify: `desiredstate/plugin/runtime/src/main/java/io/casehub/desiredstate/plugin/runtime/PluginRuntimeBeans.java` — inject PlatformVariableSource
- Test: `desiredstate/plugin/runtime/src/test/java/io/casehub/desiredstate/plugin/runtime/DomainVariableSourceTest.java`

**Interfaces:**
- Consumes: `VariableResolver.withDomainSources(List<DomainVariableSource>)` from Task 1
- Consumes: `PlatformVariableSource` from platform (CDI-injected singleton)
- Produces: `SpecVariableSource(Map<String,Object>)` — per-execution, prefix "spec"
- Produces: `AuthVariableSource(Map<String,String>)` — per-execution, prefix "auth"

- [ ] **Step 1: Write failing tests**

```java
package io.casehub.desiredstate.plugin.runtime;

import io.casehub.yaml.core.resolver.DomainVariableSource;
import io.casehub.yaml.core.resolver.VariableResolver;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class DomainVariableSourceTest {

    @Test
    void specVariableSourceResolvesFields() {
        var source = new SpecVariableSource(Map.of("name", "test-svc", "port", 8080));

        assertEquals("spec", source.prefix());
        assertEquals("test-svc", source.resolve("name"));
        assertEquals(8080, source.resolve("port"));
        assertNull(source.resolve("nonexistent"));
    }

    @Test
    void authVariableSourceResolvesCredentials() {
        var source = new AuthVariableSource(Map.of("token", "secret", "user", "admin"));

        assertEquals("auth", source.prefix());
        assertEquals("secret", source.resolve("token"));
        assertNull(source.resolve("nonexistent"));
    }

    @Test
    void domainSourcesIntegrateWithVariableResolver() {
        var spec = new SpecVariableSource(Map.of("host", "example.com"));
        var auth = new AuthVariableSource(Map.of("key", "abc123"));

        var resolver = new VariableResolver(Map.of(), Set.of())
                .withDomainSources(List.of(spec, auth));

        assertEquals("example.com", resolver.resolve("${spec.host}"));
        assertEquals("abc123", resolver.resolve("${auth.key}"));
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./mvn test -pl plugin/runtime -Dtest=DomainVariableSourceTest -f desiredstate/pom.xml`
Expected: FAIL — SpecVariableSource and AuthVariableSource don't exist

- [ ] **Step 3: Create SpecVariableSource**

```java
package io.casehub.desiredstate.plugin.runtime;

import io.casehub.yaml.core.resolver.DomainVariableSource;
import java.util.Map;

public class SpecVariableSource implements DomainVariableSource {

    private final Map<String, Object> specFields;

    public SpecVariableSource(Map<String, Object> specFields) {
        this.specFields = specFields;
    }

    @Override
    public String prefix() {
        return "spec";
    }

    @Override
    public Object resolve(String path) {
        return specFields.get(path);
    }
}
```

- [ ] **Step 4: Create AuthVariableSource**

```java
package io.casehub.desiredstate.plugin.runtime;

import io.casehub.yaml.core.resolver.DomainVariableSource;
import java.util.Map;

public class AuthVariableSource implements DomainVariableSource {

    private final Map<String, String> authMap;

    public AuthVariableSource(Map<String, String> authMap) {
        this.authMap = authMap;
    }

    @Override
    public String prefix() {
        return "auth";
    }

    @Override
    public Object resolve(String path) {
        return authMap.get(path);
    }
}
```

- [ ] **Step 5: Run tests to verify they pass**

Run: `./mvn test -pl plugin/runtime -Dtest=DomainVariableSourceTest -f desiredstate/pom.xml`
Expected: 3 tests PASS

- [ ] **Step 6: Replace buildResolver() in YamlPluginProvisioner**

Replace the `buildResolver()` method (lines 146-159) with:

```java
private VariableResolver buildResolver(DesiredNode node, PluginDescriptor plugin) {
    Map<String, Object> specFields = extractSpecFields(node);
    Map<String, String> authMap = extractAuthMap(node, plugin);

    var sources = new java.util.ArrayList<DomainVariableSource>();
    sources.add(new SpecVariableSource(specFields));
    sources.add(new AuthVariableSource(authMap));
    if (platformVariableSource != null) {
        sources.add(platformVariableSource);
    }

    return new VariableResolver(Map.of(), Set.of())
            .withDomainSources(sources);
}
```

Add a `PlatformVariableSource` field injected via constructor or CDI. If `PluginRuntimeBeans` constructs `YamlPluginProvisioner` manually, add the parameter there.

- [ ] **Step 7: Replace buildResolver() in YamlPluginActualStateAdapter**

Same change as step 6 — replace the duplicated `buildResolver()` method (lines 60-73) with the DomainVariableSource pattern.

- [ ] **Step 8: Run full plugin module tests**

Run: `./mvn test -pl plugin/runtime -f desiredstate/pom.xml`
Expected: all tests PASS

- [ ] **Step 9: Commit**

```bash
git -C desiredstate add -A
git commit -m "feat: create SpecVariableSource + AuthVariableSource, replace duplicated buildResolver() Refs #255"
```

---

## Batch 4: Goal achieve blocks + final verification

### Task 6: Change GoalDefinition to Walker-resolved steps, delete AchieveAction

Replace `List<AchieveAction>` with `List<ResolvedStep>` in GoalDefinition. Update GoalYamlParser to use Walker. Update GoalPreFlightAdapter and all consumers. Delete AchieveAction.

**Files:**
- Modify: `desiredstate/goal/core/src/main/java/io/casehub/desiredstate/goal/GoalDefinition.java` — achieve field type change
- Modify: `desiredstate/goal/yaml/src/main/java/io/casehub/desiredstate/goal/yaml/GoalYamlParser.java` — parseAchieve() uses Walker
- Modify: `desiredstate/goal/yaml/pom.xml` — add yaml-step-runtime dependency for Walker
- Modify: `desiredstate/goal/adapter-playbook/src/main/java/io/casehub/desiredstate/goal/playbook/GoalPreFlightAdapter.java` — work with ResolvedStep
- Modify: `desiredstate/goal/adapter-playbook/src/main/java/io/casehub/desiredstate/goal/playbook/PreFlightStep.java` — adapt or replace
- Delete: `desiredstate/goal/core/src/main/java/io/casehub/desiredstate/goal/AchieveAction.java` (use `ide_refactor_safe_delete`)
- Modify: all test files referencing AchieveAction (GoalPreFlightAdapterTest, GoalYamlParserTest, etc.)
- Test: `desiredstate/goal/yaml/src/test/java/io/casehub/desiredstate/goal/yaml/GoalYamlParserAchieveTest.java`

**Interfaces:**
- Consumes: `Walker.resolve(List<Map<String,Object>>, PluginRegistry)` from platform
- Consumes: `PluginRegistry` — needs to be wired into GoalYamlParser
- Produces: `GoalDefinition.achieve()` → `List<ResolvedStep>`

- [ ] **Step 1: Write failing test — achieve block with control flow**

```java
package io.casehub.desiredstate.goal.yaml;

import io.casehub.yaml.step.catalog.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.*;

class GoalYamlParserAchieveTest {

    private static CompositePluginRegistry registry;
    private static GoalYamlParser parser;

    @BeforeAll
    static void setup() {
        registry = new CompositePluginRegistry();
        new AptPluginSource(new ObjectMapper()).populate(registry);
        parser = new GoalYamlParser(registry);
    }

    @Test
    void achieveBlockSupportsControlFlow() {
        String yaml = """
                name: install-service
                provides:
                  - service-installed
                achieve:
                  - if:
                      condition: "${platform.os} == macos"
                    then:
                      - rest-call:
                          url: http://localhost/install-mac
                          method: POST
                    else:
                      - rest-call:
                          url: http://localhost/install-linux
                          method: POST
                """;
        var input = new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8));
        var definitions = parser.parse(input);

        assertFalse(definitions.isEmpty());
        var achieve = definitions.get(0).achieve();
        assertFalse(achieve.isEmpty());
        assertInstanceOf(ResolvedStep.IfElseStep.class, achieve.get(0),
                "Achieve blocks should support if/else via Walker");
    }

    @Test
    void achieveBlockSupportsFlatSteps() {
        String yaml = """
                name: install-cli
                provides:
                  - cli-installed
                achieve:
                  - rest-call:
                      url: http://localhost/install
                      method: POST
                """;
        var input = new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8));
        var definitions = parser.parse(input);

        var achieve = definitions.get(0).achieve();
        assertFalse(achieve.isEmpty());
        assertInstanceOf(ResolvedStep.PluginStep.class, achieve.get(0));
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./mvn test -pl goal/yaml -Dtest=GoalYamlParserAchieveTest -f desiredstate/pom.xml`
Expected: FAIL — GoalYamlParser doesn't accept PluginRegistry, achieve type mismatch

- [ ] **Step 3: Add yaml-step-runtime dependency to goal/yaml pom.xml**

Add to `desiredstate/goal/yaml/pom.xml`:

```xml
<dependency>
    <groupId>io.casehub</groupId>
    <artifactId>casehub-platform-yaml-step-runtime</artifactId>
</dependency>
```

(Version managed by parent BOM)

- [ ] **Step 4: Change GoalDefinition.achieve() type**

In `GoalDefinition.java` (line 8-17):

Change the record component from `List<AchieveAction> achieve` to `List<ResolvedStep> achieve`.

Update both constructors (lines 19 and 25) and the Builder (line 67).

Add import: `import io.casehub.yaml.step.catalog.ResolvedStep;`
Remove import: `AchieveAction` (after updating all callers)

- [ ] **Step 5: Update GoalYamlParser.parseAchieve() to use Walker**

In `GoalYamlParser.java`:

1. Add `PluginRegistry` as a constructor parameter (or factory-injected dependency).

2. Replace `parseAchieve()` (lines 114-133):

```java
private List<ResolvedStep> parseAchieve(JsonNode root) {
    JsonNode achieveNode = root.get("achieve");
    if (achieveNode == null || !achieveNode.isArray()) {
        return List.of();
    }
    List<Map<String, Object>> rawSteps = YAML_MAPPER.convertValue(
            achieveNode, new TypeReference<List<Map<String, Object>>>() {});
    return Walker.resolve(rawSteps, registry);
}
```

3. Add imports: `Walker`, `TypeReference`, `ResolvedStep`.

- [ ] **Step 6: Update GoalPreFlightAdapter**

In `GoalPreFlightAdapter.java` (line 12), the adapt method iterates `definition.achieve()` and creates `PreFlightStep` from `AchieveAction` fields:

```java
// Before: AchieveAction fields (stepType, params, condition)
new PreFlightStep(goalName, action.stepType(), action.params(), action.condition())

// After: ResolvedStep — handle PluginStep directly, structural steps need flattening
```

Options for handling structural steps in pre-flight:
1. Only extract PluginStep instances (structural steps are for execution, not pre-flight listing)
2. Recursively flatten structural steps to get all leaf PluginSteps

Implement option 1 — pre-flight needs step names for ordering, structural steps don't have a single step name:

```java
public PreFlightSequence adapt(ResolvedGoalGraph graph) {
    var steps = new ArrayList<PreFlightStep>();
    for (var resolved : graph.resolvedGoals()) {
        var goalName = resolved.definition().name();
        for (var step : resolved.definition().achieve()) {
            collectPluginSteps(goalName, step, steps);
        }
    }
    return new PreFlightSequence(steps);
}

private void collectPluginSteps(String goalName, ResolvedStep step, List<PreFlightStep> steps) {
    if (step instanceof ResolvedStep.PluginStep ps) {
        steps.add(new PreFlightStep(goalName, ps.name(), ps.parameters(), null));
    } else if (step instanceof ResolvedStep.BlockStep bs) {
        bs.steps().forEach(s -> collectPluginSteps(goalName, s, steps));
    } else if (step instanceof ResolvedStep.IfElseStep ie) {
        ie.thenSteps().forEach(s -> collectPluginSteps(goalName, s, steps));
        ie.elseSteps().forEach(s -> collectPluginSteps(goalName, s, steps));
    }
    // Other structural types: parallel, try/catch — flatten similarly
}
```

Also update `PreFlightStep` if its record shape needs to change (remove `condition` field if it was only from AchieveAction).

- [ ] **Step 7: Update all test files referencing AchieveAction**

Use `ide_find_references` on `AchieveAction` to find all test references. Update each test to use `ResolvedStep.PluginStep` or Walker-resolved steps. Key files:
- `GoalPreFlightAdapterTest` (6 references)
- `GoalYamlParserTest` (4 references)
- Any goal builder test sites

- [ ] **Step 8: Delete AchieveAction**

Use `ide_refactor_safe_delete` on `AchieveAction.java`. All references should be updated by now.

- [ ] **Step 9: Run all goal module tests**

Run: `./mvn test -pl goal/core,goal/yaml,goal/adapter-playbook,goal/adapter-ds,goal/probe,goal/resolver -f desiredstate/pom.xml`
Expected: all tests PASS

- [ ] **Step 10: Run full desiredstate build**

Run: `./mvn clean install -f desiredstate/pom.xml`
Expected: BUILD SUCCESS — all tests pass, including the existing plugin-yaml example

- [ ] **Step 11: Verify plugin-yaml example passes unchanged**

Run: `./mvn test -pl examples/plugin-yaml -f desiredstate/pom.xml`
Expected: PASS — existing plugin YAML surface works through Walker

- [ ] **Step 12: Commit**

```bash
git -C desiredstate add -A
git commit -m "feat: goal achieve blocks use Walker — full control flow, delete AchieveAction Refs #255"
```

---

## References

- [2026-11-30-plugin-yaml-consolidation-design.md] — design spec this plan implements
- [desiredstate/plugin/runtime/src/main/java/.../PluginParser.java:124-165] — flat step parser being replaced
- [platform/yaml-step-runtime/src/main/java/.../Walker.java] — full step resolution engine
- [platform/yaml-plugin-api/src/main/java/.../Plugin.java] — @Plugin annotation
- [platform/yaml-plugin-processor/src/main/java/.../StepPluginProcessor.java] — APT processor
- [platform/yaml-core/src/main/java/.../VariableResolver.java] — variable resolution engine
- [platform/yaml-plugin-api/src/main/java/.../DomainVariableSource.java] — interface being moved to yaml-core
- [platform/yaml-step-runtime/src/main/java/.../PlatformVariableSource.java] — reference DomainVariableSource impl
- [platform/yaml-step-runtime/src/main/java/.../CommandCheckPlugin.java] — reference @Plugin record
- [desiredstate/plugin/runtime/src/main/java/.../DesiredStatePrimitiveRegistrar.java] — manual registration being deleted
- [desiredstate/goal/core/src/main/java/.../AchieveAction.java] — flat step type being deleted
- [desiredstate/goal/yaml/src/main/java/.../GoalYamlParser.java] — achieve parser being migrated to Walker
- [GitHub #255] — focal issue
- [GitHub #247] — dependency: platform condition probes, PlatformVariableSource pattern

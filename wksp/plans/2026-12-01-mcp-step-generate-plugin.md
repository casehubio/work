# McpStepCatalogWiring @GeneratePlugin Support Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use
> subagent-driven-development (recommended) or executing-plans to
> implement this plan task-by-task. Each task follows TDD
> (test-driven-development) and uses ide-tooling for structural
> editing. Steps use checkbox (`- [ ]`) syntax for tracking.

**Focal issue:** #1033 — enhance McpStepCatalogWiring to support @GeneratePlugin step shapes
**Issue group:** #1033

**Goal:** Extend `McpStepCatalogWiring` to produce enriched `Definition` objects when `@GeneratePlugin` is present on `@McpDomain` operations, enabling first-class named playbook steps with typed outputs.

**Architecture:** A new `PluginMeta` record carries extracted `@GeneratePlugin` attributes from `McpStepCatalogWiring` into `McpToolSource`, which uses them to build enriched `Definition` objects with derived plugin names, capability grouping, absorb control, and output maps from return type reflection.

**Tech Stack:** Java 21, Quarkus CDI, reflection, JUnit 5, AssertJ, Mockito

## Global Constraints

- `yaml-step-runtime` module only — no changes to other modules
- `@GeneratePlugin` is in `io.casehub.platform.api.mcp` (from `casehub-mcp-api`, transitive via `casehub-platform-api`)
- Naming must match APT convention: `derivePluginName` with consecutive-uppercase-aware `toKebabCase`
- No new module dependencies required

---

## Batch 1: PluginMeta record and McpToolSource enrichment

### Task 1: Create PluginMeta record and enrich McpToolSource

**Files:**
- Create: `yaml-step-runtime/src/main/java/io/casehub/yaml/step/catalog/PluginMeta.java`
- Modify: `yaml-step-runtime/src/main/java/io/casehub/yaml/step/catalog/McpToolSource.java`
- Test: `yaml-step-runtime/src/test/java/io/casehub/yaml/step/catalog/McpToolSourceTest.java`

**Interfaces:**
- Consumes: `Declaration`, `Definition`, `Parameter`, `ParameterType` (existing types)
- Produces: `PluginMeta` record (used by Task 2), `McpToolSource` enriched constructor and `populate()` (used by Task 2)

- [ ] **Step 1: Write failing test for McpToolSource with PluginMeta**

Create `McpToolSourceTest.java`:

```java
package io.casehub.yaml.step.catalog;

import io.casehub.yaml.core.step.Declaration;
import io.casehub.yaml.core.step.InvokeBinding;
import io.casehub.yaml.plugin.api.Definition;
import io.casehub.yaml.plugin.api.Parameter;
import io.casehub.yaml.plugin.api.ParameterType;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class McpToolSourceTest {

    @Test
    void populateWithPluginMeta_usesOverriddenName() {
        Map<String, Parameter> inputs = Map.of(
                "actorId", new Parameter(ParameterType.STRING, true, null, null, null, "Actor ID"));
        Declaration decl = new Declaration("acl_canAccess", "Check access",
                inputs, Map.of(), new InvokeBinding.Mcp("acl_canAccess"));

        Map<String, Parameter> outputs = Map.of(
                "result", new Parameter(ParameterType.BOOLEAN, false, null, null, null, null));
        PluginMeta meta = new PluginMeta("acl-can-access", "", false, "",
                "", false, new String[0], outputs);

        Map<String, Declaration> declarations = Map.of("acl_canAccess", decl);
        Map<String, String> actionDomains = Map.of("acl_canAccess", "acl");
        Map<String, PluginMeta> pluginMetas = Map.of("acl_canAccess", meta);

        CompositePluginRegistry registry = new CompositePluginRegistry();
        McpToolSource source = new McpToolSource(declarations, actionDomains,
                pluginMetas, (tool, params) -> Map.of());
        source.populate(registry);

        assertThat(registry.resolve("acl-can-access")).isPresent();
        assertThat(registry.resolve("acl_canAccess")).isEmpty();

        Definition def = registry.resolve("acl-can-access").get();
        assertThat(def.outputs()).containsKey("result");
        assertThat(def.outputs().get("result").type()).isEqualTo(ParameterType.BOOLEAN);
    }

    @Test
    void populateWithPluginMeta_setsCapabilityAndAbsorb() {
        Declaration decl = new Declaration("test_op", "Test op",
                Map.of(), Map.of(), new InvokeBinding.Mcp("test_op"));

        PluginMeta meta = new PluginMeta("test-op", "", true, "",
                "my-capability", false, new String[0], Map.of());

        CompositePluginRegistry registry = new CompositePluginRegistry();
        McpToolSource source = new McpToolSource(
                Map.of("test_op", decl), Map.of("test_op", "test"),
                Map.of("test_op", meta), (tool, params) -> Map.of());
        source.populate(registry);

        Definition def = registry.resolve("test-op").get();
        assertThat(def.capability()).isEqualTo("my-capability");
        assertThat(def.absorbSiblings()).isTrue();
    }

    @Test
    void populateWithoutPluginMeta_usesExistingBehavior() {
        Declaration decl = new Declaration("acl_canAccess", "Check access",
                Map.of(), Map.of(), new InvokeBinding.Mcp("acl_canAccess"));

        CompositePluginRegistry registry = new CompositePluginRegistry();
        McpToolSource source = new McpToolSource(
                Map.of("acl_canAccess", decl), Map.of("acl_canAccess", "acl"),
                Map.of(), (tool, params) -> Map.of());
        source.populate(registry);

        assertThat(registry.resolve("acl_canAccess")).isPresent();
        Definition def = registry.resolve("acl_canAccess").get();
        assertThat(def.capability()).isEqualTo("mcp-invoke");
        assertThat(def.absorbSiblings()).isFalse();
    }

    @Test
    void populateWithPluginMeta_appliesSubjectReordering() {
        Map<String, Parameter> inputs = new LinkedHashMap<>();
        inputs.put("actorId", new Parameter(ParameterType.STRING, true, null, null, null, null));
        inputs.put("channelId", new Parameter(ParameterType.STRING, false, null, null, null, null));
        inputs.put("message", new Parameter(ParameterType.STRING, true, null, null, null, null));

        Declaration decl = new Declaration("test_send", "Send",
                inputs, Map.of(), new InvokeBinding.Mcp("test_send"));

        PluginMeta meta = new PluginMeta("test-send", "", false, "channelId",
                "", false, new String[0], Map.of());

        CompositePluginRegistry registry = new CompositePluginRegistry();
        McpToolSource source = new McpToolSource(
                Map.of("test_send", decl), Map.of("test_send", "test"),
                Map.of("test_send", meta), (tool, params) -> Map.of());
        source.populate(registry);

        Definition def = registry.resolve("test-send").get();
        var keys = def.inputs().keySet().stream().toList();
        assertThat(keys.get(0)).isEqualTo("channelId");
        assertThat(def.inputs().get("channelId").required()).isTrue();
    }

    @Test
    void populateWithPluginMeta_appliesOptionalParams() {
        Map<String, Parameter> inputs = new LinkedHashMap<>();
        inputs.put("actorId", new Parameter(ParameterType.STRING, true, null, null, null, null));
        inputs.put("limit", new Parameter(ParameterType.INTEGER, true, null, null, null, null));

        Declaration decl = new Declaration("test_list", "List",
                inputs, Map.of(), new InvokeBinding.Mcp("test_list"));

        PluginMeta meta = new PluginMeta("test-list", "", false, "",
                "", false, new String[]{"limit"}, Map.of());

        CompositePluginRegistry registry = new CompositePluginRegistry();
        McpToolSource source = new McpToolSource(
                Map.of("test_list", decl), Map.of("test_list", "test"),
                Map.of("test_list", meta), (tool, params) -> Map.of());
        source.populate(registry);

        Definition def = registry.resolve("test-list").get();
        assertThat(def.inputs().get("actorId").required()).isTrue();
        assertThat(def.inputs().get("limit").required()).isFalse();
    }

    @Test
    void populateWithPluginMeta_usesDescriptionOverride() {
        Declaration decl = new Declaration("test_op", "Original description",
                Map.of(), Map.of(), new InvokeBinding.Mcp("test_op"));

        PluginMeta meta = new PluginMeta("test-op", "Better description", false, "",
                "", false, new String[0], Map.of());

        CompositePluginRegistry registry = new CompositePluginRegistry();
        McpToolSource source = new McpToolSource(
                Map.of("test_op", decl), Map.of("test_op", "test"),
                Map.of("test_op", meta), (tool, params) -> Map.of());
        source.populate(registry);

        Definition def = registry.resolve("test-op").get();
        assertThat(def.description()).isEqualTo("Better description");
    }
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `mvn --batch-mode test -pl yaml-step-runtime -Dtest=McpToolSourceTest -DfailIfNoTests=false`
Expected: Compilation failure — `PluginMeta` class doesn't exist, `McpToolSource` constructor doesn't accept `pluginMetas` parameter

- [ ] **Step 3: Create PluginMeta record**

Create `yaml-step-runtime/src/main/java/io/casehub/yaml/step/catalog/PluginMeta.java`:

```java
package io.casehub.yaml.step.catalog;

import io.casehub.yaml.plugin.api.Parameter;

import java.util.Map;

record PluginMeta(
        String name,
        String description,
        boolean absorb,
        String subject,
        String capabilityName,
        boolean exclude,
        String[] optionalParams,
        Map<String, Parameter> outputs) {

    PluginMeta {
        if (name == null) name = "";
        if (description == null) description = "";
        if (subject == null) subject = "";
        if (capabilityName == null) capabilityName = "";
        if (optionalParams == null) optionalParams = new String[0];
        if (outputs == null) outputs = Map.of();
    }
}
```

- [ ] **Step 4: Enrich McpToolSource with PluginMeta support**

Modify `McpToolSource.java`:
- Add `Map<String, PluginMeta> pluginMetas` field
- Add new 4-arg constructor accepting `pluginMetas`
- Update `populate()` to apply PluginMeta when present:
  - Override registration name
  - Override description
  - Set capability and absorbSiblings
  - Use meta outputs
  - Apply subject reordering (move to first, force required)
  - Apply optionalParams (override required to false)

```java
package io.casehub.yaml.step.catalog;

import io.casehub.yaml.core.step.Declaration;
import io.casehub.yaml.plugin.api.Definition;
import io.casehub.yaml.plugin.api.Parameter;
import io.casehub.yaml.plugin.api.PluginRegistry;
import io.casehub.yaml.plugin.api.Portability;
import io.casehub.yaml.plugin.api.Result;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;

public class McpToolSource {

    private final Map<String, Declaration>                                     declarations;
    private final Map<String, String>                                          actionDomains;
    private final Map<String, PluginMeta>                                      pluginMetas;
    private final BiFunction<String, Map<String, Object>, Map<String, Object>> toolInvoker;

    public McpToolSource(
            Map<String, Declaration> declarations,
            BiFunction<String, Map<String, Object>, Map<String, Object>> toolInvoker) {
        this(declarations, Map.of(), Map.of(), toolInvoker);
    }

    public McpToolSource(
            Map<String, Declaration> declarations,
            Map<String, String> actionDomains,
            BiFunction<String, Map<String, Object>, Map<String, Object>> toolInvoker) {
        this(declarations, actionDomains, Map.of(), toolInvoker);
    }

    public McpToolSource(
            Map<String, Declaration> declarations,
            Map<String, String> actionDomains,
            Map<String, PluginMeta> pluginMetas,
            BiFunction<String, Map<String, Object>, Map<String, Object>> toolInvoker) {
        this.declarations  = Map.copyOf(declarations);
        this.actionDomains = Map.copyOf(actionDomains);
        this.pluginMetas   = Map.copyOf(pluginMetas);
        this.toolInvoker   = toolInvoker;
    }

    public void populate(PluginRegistry registry) {
        for (var e : declarations.entrySet()) {
            String      toolName = e.getKey();
            Declaration decl     = e.getValue();
            String      domain   = actionDomains.get(toolName);
            PluginMeta  meta     = pluginMetas.get(toolName);

            String regName    = toolName;
            String desc       = decl.description();
            String capability = "mcp-invoke";
            boolean absorb    = false;
            Map<String, Parameter> inputs  = decl.inputs();
            Map<String, Parameter> outputs = decl.outputs();

            if (meta != null) {
                regName    = meta.name().isEmpty() ? toolName : meta.name();
                desc       = meta.description().isEmpty() ? desc : meta.description();
                capability = meta.capabilityName().isEmpty() ? capability : meta.capabilityName();
                absorb     = meta.absorb();
                outputs    = meta.outputs();
                inputs     = applyInputModifications(decl.inputs(), meta);
            }

            String finalToolName = toolName;
            registry.register(new Definition(regName, desc,
                                             inputs, outputs, Portability.UNIVERSAL,
                                             (params, services) -> {
                                                 try {
                                                     Map<String, Object> result = toolInvoker.apply(finalToolName, params);
                                                     return Result.of(
                                                             result != null ? result : Map.of(),
                                                             Map.of("tool", finalToolName));
                                                 } catch (Exception ex) {
                                                     return Result.failed(
                                                             "MCP tool '" + finalToolName + "' failed: " + ex.getMessage());
                                                 }
                                             }, capability, Optional.empty(), absorb, Map.of(), domain));
        }
    }

    private static Map<String, Parameter> applyInputModifications(
            Map<String, Parameter> original, PluginMeta meta) {
        Map<String, Parameter> modified = new LinkedHashMap<>(original);

        Set<String> optionals = Set.of(meta.optionalParams());
        if (!optionals.isEmpty()) {
            for (String paramName : optionals) {
                Parameter p = modified.get(paramName);
                if (p != null) {
                    modified.put(paramName, new Parameter(
                            p.type(), false, p.defaultValue(),
                            p.allowedValues(), p.format(), p.description()));
                }
            }
        }

        if (!meta.subject().isEmpty() && modified.containsKey(meta.subject())) {
            Parameter subjectParam = modified.remove(meta.subject());
            Parameter required = new Parameter(
                    subjectParam.type(), true, subjectParam.defaultValue(),
                    subjectParam.allowedValues(), subjectParam.format(), subjectParam.description());
            Map<String, Parameter> reordered = new LinkedHashMap<>();
            reordered.put(meta.subject(), required);
            reordered.putAll(modified);
            return Map.copyOf(reordered);
        }

        return Map.copyOf(modified);
    }
}
```

- [ ] **Step 5: Run tests to verify they pass**

Run: `mvn --batch-mode test -pl yaml-step-runtime -Dtest=McpToolSourceTest -DfailIfNoTests=false`
Expected: All 6 tests PASS

- [ ] **Step 6: Run existing McpStepCatalogWiringTest to verify backward compat**

Run: `mvn --batch-mode test -pl yaml-step-runtime -Dtest=McpStepCatalogWiringTest -DfailIfNoTests=false`
Expected: All 7 tests PASS (the existing 3-arg constructor is preserved)

- [ ] **Step 7: Commit**

```bash
git add yaml-step-runtime/src/main/java/io/casehub/yaml/step/catalog/PluginMeta.java \
        yaml-step-runtime/src/main/java/io/casehub/yaml/step/catalog/McpToolSource.java \
        yaml-step-runtime/src/test/java/io/casehub/yaml/step/catalog/McpToolSourceTest.java
git commit -m "feat(#1033): add PluginMeta record and enrich McpToolSource

Create PluginMeta record carrying @GeneratePlugin attributes.
Enrich McpToolSource.populate() to use PluginMeta for name override,
capability, absorb, outputs, subject reordering, and optionalParams.

Refs #1033"
```

---

## Batch 2: Annotation reading and output reflection in McpStepCatalogWiring

### Task 2: Read @GeneratePlugin and derive plugin names in McpStepCatalogWiring

**Files:**
- Modify: `yaml-step-runtime/src/main/java/io/casehub/yaml/step/catalog/McpStepCatalogWiring.java`
- Test: `yaml-step-runtime/src/test/java/io/casehub/yaml/step/catalog/McpStepCatalogWiringTest.java`

**Interfaces:**
- Consumes: `PluginMeta` (from Task 1), `McpToolSource` enriched constructor (from Task 1)
- Produces: enriched `Definition` objects registered in `PluginRegistry` with derived plugin names

- [ ] **Step 1: Create test-local annotated interface and add test for plugin name derivation**

Add to `McpStepCatalogWiringTest.java`:

```java
import io.casehub.platform.api.mcp.GeneratePlugin;

// Test-local interface for annotation reflection
interface SampleDomain {
    @GeneratePlugin(subject = "channelId")
    String sendMessage(String channelId, String message);

    String listMessages();

    @GeneratePlugin(exclude = true)
    void internalOp();

    @GeneratePlugin(name = "custom-name", description = "Custom desc", absorb = true)
    void namedOp();

    @GeneratePlugin(optionalParams = {"limit"})
    void search(String query, int limit);
}

interface RecordReturnDomain {
    record ChannelInfo(String id, String name, int memberCount) {}

    @GeneratePlugin
    ChannelInfo getChannel(String channelId);

    @GeneratePlugin
    java.util.List<String> listNames();

    @GeneratePlugin
    void deleteChannel(String channelId);
}
```

Then add tests:

```java
@Test
void derivePluginName_simpleDomain() {
    assertThat(McpStepCatalogWiring.derivePluginName("acl", "canAccess"))
            .isEqualTo("acl-can-access");
}

@Test
void derivePluginName_slashDomain() {
    assertThat(McpStepCatalogWiring.derivePluginName("connectors/voice", "speak"))
            .isEqualTo("voice-speak");
}

@Test
void derivePluginName_consecutiveUppercase() {
    assertThat(McpStepCatalogWiring.derivePluginName("agent-http", "listHTTPMethods"))
            .isEqualTo("agent-http-list-http-methods");
}

@Test
void annotatedOperation_registersUnderDerivedName() throws Exception {
    Method method = SampleDomain.class.getMethod("sendMessage", String.class, String.class);
    domainRegistry.register(new DomainModel("test", null, "Test", List.of(
            new OperationDescriptor("sendMessage", OperationDescriptor.OperationType.MUTATION,
                    "Send a message",
                    List.of(new ParameterDescriptor("channelId", "String", true, null, Map.of()),
                            new ParameterDescriptor("message", "String", true, null, Map.of())),
                    "String", method, null)
    ), List.of(), Map.of()));

    wiring.onScanComplete(new ModelScanComplete());

    assertThat(pluginRegistry.resolve("test-send-message")).isPresent();
    var def = pluginRegistry.resolve("test-send-message").get();
    // subject reordering: channelId should be first
    var keys = def.inputs().keySet().stream().toList();
    assertThat(keys.get(0)).isEqualTo("channelId");
    assertThat(def.inputs().get("channelId").required()).isTrue();
}

@Test
void excludedOperation_notRegistered() throws Exception {
    Method method = SampleDomain.class.getMethod("internalOp");
    domainRegistry.register(new DomainModel("test", null, "Test", List.of(
            new OperationDescriptor("internalOp", OperationDescriptor.OperationType.MUTATION,
                    "Internal", List.of(), "void", method, null)
    ), List.of(), Map.of()));

    wiring.onScanComplete(new ModelScanComplete());

    assertThat(pluginRegistry.resolve("test-internal-op")).isEmpty();
    assertThat(pluginRegistry.resolve("test_internalOp")).isEmpty();
}

@Test
void namedOperation_registersUnderExplicitName() throws Exception {
    Method method = SampleDomain.class.getMethod("namedOp");
    domainRegistry.register(new DomainModel("test", null, "Test", List.of(
            new OperationDescriptor("namedOp", OperationDescriptor.OperationType.MUTATION,
                    "Named op", List.of(), "void", method, null)
    ), List.of(), Map.of()));

    wiring.onScanComplete(new ModelScanComplete());

    assertThat(pluginRegistry.resolve("custom-name")).isPresent();
    var def = pluginRegistry.resolve("custom-name").get();
    assertThat(def.description()).isEqualTo("Custom desc");
    assertThat(def.absorbSiblings()).isTrue();
}

@Test
void optionalParamsOverride() throws Exception {
    Method method = SampleDomain.class.getMethod("search", String.class, int.class);
    domainRegistry.register(new DomainModel("test", null, "Test", List.of(
            new OperationDescriptor("search", OperationDescriptor.OperationType.QUERY,
                    "Search",
                    List.of(new ParameterDescriptor("query", "String", true, null, Map.of()),
                            new ParameterDescriptor("limit", "int", true, null, Map.of())),
                    "void", method, null)
    ), List.of(), Map.of()));

    wiring.onScanComplete(new ModelScanComplete());

    assertThat(pluginRegistry.resolve("test-search")).isPresent();
    var def = pluginRegistry.resolve("test-search").get();
    assertThat(def.inputs().get("query").required()).isTrue();
    assertThat(def.inputs().get("limit").required()).isFalse();
}

@Test
void nonAnnotatedOperation_registersWithFlatName() {
    domainRegistry.register(new DomainModel("acl", null, "ACL", List.of(
            new OperationDescriptor("canAccess", OperationDescriptor.OperationType.QUERY,
                    "Check", List.of(), "Boolean", null, null)
    ), List.of(), Map.of()));

    wiring.onScanComplete(new ModelScanComplete());

    assertThat(pluginRegistry.resolve("acl_canAccess")).isPresent();
    assertThat(pluginRegistry.resolve("acl-can-access")).isEmpty();
}

@Test
void recordReturnType_producesComponentOutputs() throws Exception {
    Method method = RecordReturnDomain.class.getMethod("getChannel", String.class);
    domainRegistry.register(new DomainModel("channels", null, "Channels", List.of(
            new OperationDescriptor("getChannel", OperationDescriptor.OperationType.QUERY,
                    "Get channel",
                    List.of(new ParameterDescriptor("channelId", "String", true, null, Map.of())),
                    "ChannelInfo", method, null)
    ), List.of(), Map.of()));

    wiring.onScanComplete(new ModelScanComplete());

    assertThat(pluginRegistry.resolve("channels-get-channel")).isPresent();
    var def = pluginRegistry.resolve("channels-get-channel").get();
    assertThat(def.outputs()).containsKey("id");
    assertThat(def.outputs()).containsKey("name");
    assertThat(def.outputs()).containsKey("memberCount");
    assertThat(def.outputs().get("id").type()).isEqualTo(ParameterType.STRING);
    assertThat(def.outputs().get("memberCount").type()).isEqualTo(ParameterType.INTEGER);
}

@Test
void listReturnType_producesItemsOutput() throws Exception {
    Method method = RecordReturnDomain.class.getMethod("listNames");
    domainRegistry.register(new DomainModel("channels", null, "Channels", List.of(
            new OperationDescriptor("listNames", OperationDescriptor.OperationType.QUERY,
                    "List names", List.of(), "List", method, null)
    ), List.of(), Map.of()));

    wiring.onScanComplete(new ModelScanComplete());

    assertThat(pluginRegistry.resolve("channels-list-names")).isPresent();
    var def = pluginRegistry.resolve("channels-list-names").get();
    assertThat(def.outputs()).containsKey("items");
    assertThat(def.outputs().get("items").type()).isEqualTo(ParameterType.ARRAY);
}

@Test
void voidReturnType_producesEmptyOutputs() throws Exception {
    Method method = RecordReturnDomain.class.getMethod("deleteChannel", String.class);
    domainRegistry.register(new DomainModel("channels", null, "Channels", List.of(
            new OperationDescriptor("deleteChannel", OperationDescriptor.OperationType.MUTATION,
                    "Delete", List.of(new ParameterDescriptor("channelId", "String", true, null, Map.of())),
                    "void", method, null)
    ), List.of(), Map.of()));

    wiring.onScanComplete(new ModelScanComplete());

    assertThat(pluginRegistry.resolve("channels-delete-channel")).isPresent();
    var def = pluginRegistry.resolve("channels-delete-channel").get();
    assertThat(def.outputs()).isEmpty();
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `mvn --batch-mode test -pl yaml-step-runtime -Dtest=McpStepCatalogWiringTest -DfailIfNoTests=false`
Expected: Compilation failure — `derivePluginName` doesn't exist, annotation reading not wired

- [ ] **Step 3: Implement annotation reading and plugin name derivation in McpStepCatalogWiring**

Modify `McpStepCatalogWiring.java`:

1. Add `import io.casehub.platform.api.mcp.GeneratePlugin;`
2. Add `static String derivePluginName(String domain, String methodName)` — matching APT logic with consecutive-uppercase-aware `toKebabCase`
3. Add `static String toKebabCase(String camelCase)` — matching APT logic (handle consecutive uppercase: `listHTTPMethods` → `list-http-methods`)
4. Add `private static PluginMeta buildPluginMeta(String domain, OperationDescriptor op)` — reads `@GeneratePlugin` from `op.method()`, extracts outputs via reflection
5. Add `private static Map<String, Parameter> extractOutputs(java.lang.reflect.Method method)` — record components, List, void, String, primitive detection
6. Update `onScanComplete()`:
   - After `buildDeclaration()`, call `buildPluginMeta()`
   - If meta is non-null and `exclude=true`, skip adding to declarations
   - Collect `pluginMetas` map alongside declarations
   - Pass `pluginMetas` to `McpToolSource` constructor

Updated `McpStepCatalogWiring.java`:

```java
package io.casehub.yaml.step.catalog;

import io.casehub.platform.api.mcp.GeneratePlugin;
import io.casehub.platform.mcp.DomainModel;
import io.casehub.platform.mcp.DomainModelRegistry;
import io.casehub.platform.mcp.ModelScanComplete;
import io.casehub.platform.mcp.OperationDescriptor;
import io.casehub.platform.mcp.ParameterDescriptor;
import io.casehub.yaml.core.step.Declaration;
import io.casehub.yaml.core.step.InvokeBinding;
import io.casehub.yaml.plugin.api.Parameter;
import io.casehub.yaml.plugin.api.ParameterType;
import io.casehub.yaml.plugin.api.PluginRegistry;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;

import java.lang.reflect.Method;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@ApplicationScoped
public class McpStepCatalogWiring {

    @Inject
    Instance<DomainModelRegistry> registryInstance;

    @Inject
    Instance<io.casehub.platform.api.mcp.ToolDispatcher> dispatcherInstance;

    @Inject
    Instance<PluginRegistry> pluginRegistryInstance;

    private McpToolSource delegate;

    void onScanComplete(@Observes ModelScanComplete event) {
        if (!registryInstance.isResolvable()) {
            return;
        }

        DomainModelRegistry registry = registryInstance.get();

        Map<String, Declaration> declarations = new LinkedHashMap<>();
        Map<String, String> actionDomains = new LinkedHashMap<>();
        Map<String, PluginMeta> pluginMetas = new LinkedHashMap<>();

        for (DomainModel domain : registry.getDomains()) {
            for (OperationDescriptor op : domain.operations()) {
                if (op.type() == OperationDescriptor.OperationType.STREAM) continue;

                PluginMeta meta = buildPluginMeta(domain.name(), op);
                if (meta != null && meta.exclude()) continue;

                String toolName = domain.name() + "_" + op.name();
                declarations.put(toolName, buildDeclaration(toolName, op));
                actionDomains.put(toolName, domain.name());
                if (meta != null) {
                    pluginMetas.put(toolName, meta);
                }
            }
        }

        if (declarations.isEmpty()) {
            return;
        }

        io.casehub.platform.api.mcp.ToolDispatcher dispatcher = resolveDispatcher();
        delegate = new McpToolSource(declarations, actionDomains, pluginMetas, (toolName, params) -> {
            if (dispatcher == null) {
                return Map.of("error", "ToolDispatcher not available");
            }
            try {
                String[] parts = toolName.split("_", 2);
                Object result = dispatcher.dispatch(parts[0], parts[1], params);
                if (result instanceof Map) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> map = (Map<String, Object>) result;
                    return map;
                }
                return Map.of("result", result != null ? result : "null");
            } catch (Exception e) {
                Throwable cause = e.getCause() != null ? e.getCause() : e;
                throw new RuntimeException("MCP dispatch failed for " + toolName + ": " + cause.getMessage(), cause);
            }
        });

        if (pluginRegistryInstance.isResolvable()) {
            delegate.populate(pluginRegistryInstance.get());
        }
    }

    private io.casehub.platform.api.mcp.ToolDispatcher resolveDispatcher() {
        return dispatcherInstance.isResolvable() ? dispatcherInstance.get() : null;
    }

    private static PluginMeta buildPluginMeta(String domain, OperationDescriptor op) {
        Method method = op.method();
        if (method == null) return null;

        GeneratePlugin ann = method.getAnnotation(GeneratePlugin.class);
        if (ann == null) return null;

        String name = ann.name().isEmpty()
                ? derivePluginName(domain, op.name())
                : ann.name();

        return new PluginMeta(
                name,
                ann.description(),
                ann.absorb(),
                ann.subject(),
                ann.capability() != void.class ? ann.capability().getSimpleName() : "",
                ann.exclude(),
                ann.optionalParams(),
                extractOutputs(method));
    }

    static Map<String, Parameter> extractOutputs(Method method) {
        if (method == null) return Map.of();
        try {
            Class<?> returnType = method.getReturnType();
            if (returnType == void.class || returnType == Void.class) {
                return Map.of();
            }
            if (returnType.isRecord()) {
                Map<String, Parameter> outputs = new LinkedHashMap<>();
                for (var component : returnType.getRecordComponents()) {
                    outputs.put(component.getName(),
                            new Parameter(mapType(component.getType().getSimpleName()),
                                    false, null, null, null, null));
                }
                return Map.copyOf(outputs);
            }
            if (List.class.isAssignableFrom(returnType)
                    || Collection.class.isAssignableFrom(returnType)) {
                return Map.of("items", new Parameter(ParameterType.ARRAY, false, null, null, null, null));
            }
            if (Optional.class.isAssignableFrom(returnType)) {
                return Map.of("result", new Parameter(ParameterType.OBJECT, false, null, null, null, null));
            }
            if (returnType == String.class) {
                return Map.of("result", new Parameter(ParameterType.STRING, false, null, null, null, null));
            }
            return Map.of("result", new Parameter(mapType(returnType.getSimpleName()), false, null, null, null, null));
        } catch (Exception e) {
            return Map.of();
        }
    }

    static String derivePluginName(String domain, String methodName) {
        String domainSuffix = domain.contains("/")
                ? domain.substring(domain.lastIndexOf('/') + 1)
                : domain;
        return domainSuffix + "-" + toKebabCase(methodName);
    }

    static String toKebabCase(String camelCase) {
        if (camelCase == null || camelCase.isEmpty()) return camelCase;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < camelCase.length(); i++) {
            char c = camelCase.charAt(i);
            if (Character.isUpperCase(c)) {
                if (i > 0) {
                    char prev = camelCase.charAt(i - 1);
                    if (Character.isLowerCase(prev) || Character.isDigit(prev)) {
                        sb.append('-');
                    } else if (Character.isUpperCase(prev) && i + 1 < camelCase.length()
                               && Character.isLowerCase(camelCase.charAt(i + 1))) {
                        sb.append('-');
                    }
                }
                sb.append(Character.toLowerCase(c));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private Declaration buildDeclaration(String toolName, OperationDescriptor op) {
        Map<String, Parameter> inputs = new LinkedHashMap<>();
        for (ParameterDescriptor pd : op.params()) {
            inputs.put(pd.name(), new Parameter(
                    mapType(pd.typeName()),
                    pd.required(),
                    null,
                    List.of(),
                    null,
                    pd.description()));
        }
        return new Declaration(toolName, op.summary(),
                inputs, Map.of(), new InvokeBinding.Mcp(toolName));
    }

    static ParameterType mapType(String typeName) {
        if (typeName == null) return ParameterType.STRING;
        return switch (typeName) {
            case "String" -> ParameterType.STRING;
            case "Integer", "Long", "int", "long" -> ParameterType.INTEGER;
            case "Double", "Float", "BigDecimal", "double", "float" -> ParameterType.NUMBER;
            case "Boolean", "boolean" -> ParameterType.BOOLEAN;
            default -> {
                if (typeName.startsWith("List") || typeName.startsWith("Collection"))
                    yield ParameterType.ARRAY;
                yield ParameterType.OBJECT;
            }
        };
    }
}
```

- [ ] **Step 4: Run all tests to verify they pass**

Run: `mvn --batch-mode test -pl yaml-step-runtime -Dtest="McpStepCatalogWiringTest,McpToolSourceTest" -DfailIfNoTests=false`
Expected: All tests PASS (old tests + new tests)

- [ ] **Step 5: Run full module tests to check for regressions**

Run: `mvn --batch-mode test -pl yaml-step-runtime`
Expected: All tests PASS

- [ ] **Step 6: Commit**

```bash
git add yaml-step-runtime/src/main/java/io/casehub/yaml/step/catalog/McpStepCatalogWiring.java \
        yaml-step-runtime/src/test/java/io/casehub/yaml/step/catalog/McpStepCatalogWiringTest.java
git commit -m "feat(#1033): read @GeneratePlugin and derive plugin names at runtime

McpStepCatalogWiring now reads @GeneratePlugin from OperationDescriptor
methods, extracts return type outputs via reflection, derives plugin
names matching APT convention, and passes PluginMeta to McpToolSource.

Refs #1033"
```

- [ ] **Step 7: Run full build to verify no cross-module breakage**

Run: `mvn --batch-mode install -DskipTests`
Expected: BUILD SUCCESS

---

## References

- [2026-12-01-mcp-step-generate-plugin-design.md] — design spec this plan implements
- `yaml-step-runtime/.../McpStepCatalogWiring.java` — primary file
- `yaml-step-runtime/.../McpToolSource.java` — enrichment target
- `mcp-api/.../GeneratePlugin.java` — annotation definition
- `graphql-generator/.../GraphQLResolverProcessor.java:2070-2083` — derivePluginName reference
- `graphql-generator/.../GraphQLResolverProcessor.java:2765-2786` — toKebabCase reference
- GitHub #1033 — focal issue

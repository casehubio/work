## D1: Walker adoption — parse-time resolution

**Choice:** Parse-time resolution — replace PluginParser.parseSteps(JsonNode) with Walker.resolve() at discovery time
**Alternatives:**
- Execution-time resolution — store raw maps, resolve lazily. Defers errors, adds complexity, every execution site needs PluginRegistry.
**Rationale:** Matches the existing pattern (PluginModel stores List<ResolvedStep>), catches YAML errors early, execution path via StructuralStepEvaluator is untouched. PluginRegistry is already available at parse time in PluginRuntimeBeans.
**Trade-offs:** None significant — parse-time is strictly better for this use case.
**Sources:** desiredstate/plugin/runtime PluginParser.java:124-165, platform Walker.java, PluginRuntimeBeans.java
**Exploration:** quick
**Status:** captured

## D2: Goal achieve blocks — replace AchieveAction with Walker-resolved steps

**Choice:** Delete AchieveAction, change GoalDefinition.achieve() to List<ResolvedStep>, GoalYamlParser.parseAchieve() calls Walker.resolve()
**Alternatives:**
- Keep AchieveAction alongside Walker-resolved path — two representations for the same thing, maintenance burden.
**Rationale:** Pre-release, no technical debt. AchieveAction is a flat subset of what Walker provides. Full replacement means one code path, one mental model.
**Trade-offs:** Breaking change to GoalDefinition record — all consumers update. Acceptable pre-release.
**Sources:** goal/core AchieveAction.java, goal/yaml GoalYamlParser.java parseAchieve(), goal/adapter-playbook GoalPreFlightAdapter.java
**Exploration:** quick
**Depends on:** D1 (Walker resolution pattern)
**Status:** captured

## D3: DomainVariableSource — platform bridge

**Choice:** Add VariableResolver.withDomainSources(List<DomainVariableSource>) to platform, create SpecVariableSource and AuthVariableSource as CDI beans in desiredstate
**Alternatives:**
- Desiredstate-only dedup — shared buildResolver() method with manual withObjectScope calls. No platform change but keeps manual wiring, doesn't benefit other domains.
**Rationale:** Makes DomainVariableSource → VariableResolver integration a platform feature. Every domain auto-contributes variables by implementing the interface. Eliminates duplicated buildResolver() in both YamlPluginActualStateAdapter and YamlPluginProvisioner.
**Trade-offs:** Platform change required — but it's a small additive method, no breaking changes.
**Sources:** platform DomainVariableSource.java, PlatformVariableSource.java, VariableResolver.java, desiredstate YamlPluginActualStateAdapter.java:60, YamlPluginProvisioner.java:146
**Exploration:** quick
**Status:** captured

## D4: @Plugin records — CDI @Execute params for service injection

**Choice:** Standard @Plugin pattern — record components are plugin parameters, @Execute method params are CDI-injected services
**Alternatives:**
- Factory wrappers — CDI bean wraps record creation. More code, fights the framework, non-standard.
**Rationale:** This is the standard @Plugin pattern used by all platform plugins (RestCallPlugin, AssertPlugin, CommandCheckPlugin). The APT-generated binder handles CDI injection of @Execute params automatically.
**Trade-offs:** None — this is the designed pattern.
**Sources:** platform yaml-plugin-api @Plugin.java, StepPluginProcessor.java, CommandCheckPlugin.java (reference implementation)
**Exploration:** quick
**Status:** captured

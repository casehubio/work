## D1: Test scope — which idempotency dimensions to cover

**Choice:** Already-absent and already-rolled-back only
**Alternatives:**
- All 4 dimensions (already-absent, already-rolled-back, concurrent, partial state) — covers everything but concurrent and partial-state require sophisticated stub infrastructure and overlap with #266
**Rationale:** Concurrent re-execution and partial state are explicitly in scope for #266 (rollback failure resilience, M/High, blocked by desiredstate#285). #261 is Phase 2 unit testing; #266 is Phase 4 hardening.
**Trade-offs:** Concurrent and partial-state gaps remain until #266 is completed
**Sources:** casehubio/casehub-ops#261 body, casehubio/casehub-ops#266 body, casehubio/casehub-ops#256 epic phasing
**Exploration:** quick
**Status:** captured

## D2: Test style — parameterized vs explicit methods

**Choice:** Explicit per-goal test methods
**Alternatives:**
- Parameterized per-goal — `@ParameterizedTest` over goal names, compact but failures show less context
**Rationale:** Matches the existing `*GoalDefinitionTest` style in this repo (e.g., `appContainerRollbackStopsBeforeRemoving()`). Each goal's idempotency is individually visible and serves as specification. 21 goals across 4 domains is manageable.
**Trade-offs:** More verbose than parameterized — ~2 methods per goal × 21 goals = ~42 test methods across 4 classes
**Sources:** ContainerGoalDefinitionTest.java, DeploymentGoalDefinitionTest.java
**Exploration:** quick
**Status:** captured

## D3: Test placement — per-domain vs cross-domain

**Choice:** One `*RollbackIdempotencyTest` per domain module (container, deployment, infra, compliance)
**Alternatives:**
- Single cross-domain test in topology-tests — one class covers all 21 goals but breaks domain ownership and misuses topology-tests (integration, not unit)
- Shared verifier in testing/ module — over-engineered, each domain's provisioner stubs are different
**Rationale:** Follows established pattern where each domain owns its own tests. Reuses each domain's existing recording/stub infrastructure (RecordingPodmanClient, TrackingBackend, StubAgentRegistry, etc.). Failures are domain-scoped and easy to diagnose.
**Trade-offs:** 4 test classes instead of 1, some setup similarity (but not duplication — each domain's provisioner and stubs are genuinely different)
**Sources:** PodmanNodeProvisionerTest.java (RecordingPodmanClient), InfraNodeProvisionerTest.java (TrackingBackend), DeploymentNodeProvisionerTest.java (Stub*), ComplianceNodeProvisionerTest.java
**Exploration:** quick
**Status:** captured

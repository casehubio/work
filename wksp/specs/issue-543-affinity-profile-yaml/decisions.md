## D1: Derivation scope — RewardProfile only

**Choice:** Derive RewardProfile (feedbackSpeed, noveltyDemand, masterySatisfaction) from disposition axes + PID-5 facets. Seeded domain affinities remain purely authored in YAML.
**Alternatives:**
- RewardProfile + derived domain weights — disposition would predict which Talevich Y-level domains the agent tends toward. Rejected because disposition predicts the *shape* of reward processing (fast/slow, novel/familiar), not the *content* (which domains). A bold autonomous agent could love art, mathematics, or competitive strategy equally.
**Rationale:** "Derive the shape, observe the content" — the research spec principle (§4-5). Personality dimensions causally predict reward processing parameters but not interest domains. This matches the derivation engine's existing pattern where every pathway maps personality → behavioral parameters, never personality → content preferences.
**Trade-offs:** Synthetic agents without authored affinities get a RewardProfile but no domain preferences. They need explicit YAML authoring for domain interests.
**Sources:** specs/2026-10-11-goal-motivation-taxonomy-rnd.md §4-5, CognitiveDerivationEngine.java (15 existing derivation pathways)
**Exploration:** quick
**Status:** captured

## D2: Full end-to-end scope

**Choice:** Deliver the complete pipeline: derivation pathway + authored affinities on all four production profiles + generator wiring + tests.
**Alternatives:**
- Derivation pathway only (no profile authoring) — would leave the feature as plumbing with no visible output. Rejected because it doesn't deliver anything useful.
- Derivation + wiring only, profiles in a separate issue — cleaner separation but defers usefulness further.
**Rationale:** The affinity system needs all three pieces to function: derived RewardProfile gives reward shape, authored affinities give domain content, generator wiring produces goal nodes. Without all three, nothing is observable.
**Trade-offs:** Slightly larger scope (M rather than S), but all pieces are small and well-defined.
**Sources:** CognitiveGraphGenerator.java (orphaned writeAffinityGoals), production profile YAMLs (no affinities currently)
**Exploration:** quick
**Status:** captured

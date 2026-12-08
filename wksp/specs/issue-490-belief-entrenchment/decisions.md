## D1: Resistance formula shape

**Choice:** Hyperbolic resistance — `effectiveDecay = baseDecay * contradictionStrength / (1 + revisionCount * resistanceFactor)`
**Alternatives:**
- Exponential `(1 - r)^n` — faster initial entrenchment but makes beliefs practically immutable too quickly
- Logarithmic `1 / (1 + r * ln(1 + n))` — matches storage-strength pattern but plateaus, reducing differentiation between deeply and moderately entrenched beliefs
**Rationale:** Each additional revision adds constant marginal resistance. Never reaches full immutability — strong enough evidence can always revise. Simplest to reason about. The revision count is tracked per-subject, inherited across supersession chains.
**Trade-offs:** Slower entrenchment than exponential — a character needs more revision cycles before resistance is strong. Acceptable because real entrenchment builds over many interactions.
**Sources:** Issue #490 formula, BeliefRevisionPhase.java (current symmetric decay), UseDependentConfidenceDecay.java (existing decay patterns)
**Exploration:** quick
**Status:** captured

## D2: Personality-mediated resistance factor

**Choice:** Three-facet PID-5 derivation — `resistanceFactor = 0.3 + (rigidPerfectionism - 0.5) * 0.4 + (perseveration - 0.5) * 0.3 + (suspiciousness - 0.5) * 0.2`, clamped to [0.1, 0.6]
**Alternatives:**
- Single-facet (Rigid Perfectionism only) — simpler but misses suspiciousness-driven resistance to external evidence
- Five-facet (add Cognitive Perceptual Dysregulation, Emotional Lability as negative drivers) — more nuanced but marginal benefit for added complexity
**Rationale:** Three facets with clear psychological grounding: Rigid Perfectionism for general cognitive inflexibility (strongest driver), Perseveration for inability to shift from established patterns, Suspiciousness for resistance to externally-sourced contradiction. Follows existing CognitiveDerivationEngine pattern (base + facet modulation + clamp). Baseline 0.3, coefficients, and [0.1, 0.6] clamp are design choices.
**Trade-offs:** A character high on Cognitive Perceptual Dysregulation (fragile beliefs) gets the same resistance as a neurotypical character — could be addressed later if longitudinal testing reveals the gap.
**Sources:** CognitiveDerivationEngine.java (AppraisalWeights derivation pattern), PersonalityFacet.java (available facets)
**Exploration:** quick
**Status:** captured

## D3: Pattern reinforcement scaling

**Choice:** Scaled reinforcement step — `effectiveReinforcement = reinforcementStep * (1 + revisionCount * reinforcementScale)`, with `reinforcementScale` as a config parameter (default 0.1)
**Alternatives:**
- No change — leave reinforcement flat at +0.05; simpler but misses the asymmetry where confirming a known pattern should be more impactful
- Separate confirmation counter — track same-direction confirmations independently; more precise but requires additional state and a computational definition of "direction" that dissolves at first principles
**Rationale:** Reuses the revision count already tracked for resistance. Adds one config parameter. Captures the core asymmetry: entrenched beliefs are both harder to revise and faster to reinforce. At revisionCount=5 with scale=0.1, reinforcement is 0.075 instead of 0.05 — modest, testable.
**Trade-offs:** Reinforcement scaling is coupled to revision count — a belief revised once and then heavily reinforced gets the same scaling as one that hasn't been. Acceptable because the revision count itself is what matters, not how much reinforcement happened after.
**Depends on:** D1 (revision count tracking mechanism)
**Sources:** BeliefRevisionPhase.java (current flat reinforcement), issue #490 directional entrenchment requirement
**Exploration:** quick
**Status:** captured

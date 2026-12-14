## D1: Parameter discovery scope — Tier 1 only (re-derive from extractedFields)

**Choice:** Only create parameterised variation templates when `extractedFields` is populated — derive the template by replacing each field value in the original text with `{fieldName}`.
**Alternatives:**
- Tier 2 (align against known schema) — infer parameter positions from TemplateSchema variable types when extractedFields is empty. Medium robustness; TEXT-typed slots have zero discrimination power. Low value because LLM-ParameterResolver (#613) already populates extractedFields in the LLM fallback path.
- Tier 3 (discover unknown parameters) — open-ended NER from confirmed examples. Research problem, not an engineering task.
**Rationale:** Tier 1 is deterministic (string replacement), lossless, and covers the realistic cases — both the template engine path and LLM path populate extractedFields. Tier 2 adds NLP complexity for an edge case the architecture has already narrowed to near-zero.
**Trade-offs:** Confirmations without extractedFields fall back to literal variation registration (existing behaviour). If this proves insufficient, the right fix is improving LLM-ParameterResolver rather than adding a separate inference engine.
**Sources:** `TemplateBackedIntentNormaliser.java`, `TemplateBackedIntentFeedback.java`, `IntentResolution.Resolved.extractedFields()`, #613 LLM-ParameterResolver
**Exploration:** deep-analysis
**Status:** captured

## D2: Template variation storage — extend VariationCorpus

**Choice:** Add a template matching method (e.g. `matchTemplate`) to `VariationCorpus` alongside existing `lookup()`. Literal lookup stays as-is; template matching is a second pass. One corpus per namespace covers both literal and parameterised variations.
**Alternatives:**
- Separate TemplateVariationStore SPI — clean separation but doubles corpus instances per namespace and splits the "variation" concept across two SPIs. Callers need to query both.
- Register into UnifiedTemplateRegistry as new TemplateSchema patterns — reuses the engine's matching, but learned patterns mutating TemplateSchema conflates authored templates with runtime-discovered ones. No clean separation of provenance.
**Rationale:** VariationCorpus already owns the "surface form → canonical" mapping. Parameterised templates are a generalisation of that same relationship — a pattern that matches many surface forms to one canonical. Keeping both in one SPI means callers have one lookup point and the corpus manages the fallback order internally.
**Trade-offs:** VariationCorpus SPI grows (new methods). InMemoryManagedVariationCorpus needs a second data structure for templates.
**Sources:** `VariationCorpus.java`, `InMemoryManagedVariationCorpus.java`, `ManagedVariationCorpus.java`
**Exploration:** quick
**Status:** captured

## D3: Template representation — PatternElement internally, string-based API surface

**Choice:** Use `PatternElement` from rule-language-api as the internal representation for learned variation templates. The VariationCorpus interface (platform-api, zero-dep) uses string-based template registration (e.g. "Transfer {amount} from {sourceAccount} to {targetAccount}"); the implementation (variation-corpus module) parses this into `List<PatternElement>` with `Slot(name, SlotType)` for type-aware matching.
**Alternatives:**
- Custom FixedWord/NamedSlot types — reinvents a subset of PatternElement, loses SlotType information, creates a parallel type hierarchy for the same concept. Positional-only matching produces false positives (e.g. "Transfer the form to HR" matches transfer-funds because nothing constrains {amount} to MONEY).
- Regex with named capture groups — fast via compiled Pattern, but fragile with special characters in natural language, greedy/lazy ambiguity with adjacent slots, and hard to reason about for collision detection.
**Rationale:** PatternElement.Slot carries SlotType (MONEY, NUMBER, DATE, etc.) which acts as a structural anchor during matching — eliminates an entire class of false-positive matches. The `Variation` record in rule-language-api already uses PatternElement, so the coupling exists. The existing vocabulary also supports future evolution (VerbForm for lemmatised matching, Alternative for tolerance).
**Trade-offs:** Matching implementation is more complex than pure positional — must consult SlotType for validation. Worth it for precision.
**Depends on:** D2 (template variation storage in VariationCorpus)
**Sources:** `PatternElement.java`, `SlotType.java`, `Variation.java`, `VariationCorpus.java` (zero-dep constraint)
**Exploration:** deep-analysis
**Status:** captured

## D4: Lookup order — literal first, template fallback

**Choice:** Exact literal match (O(1) hash lookup) runs first. Only if no literal matches does template matching (token-by-token with SlotType validation) run. The VariationCorpus method exposes a single `lookupWithTemplates(String input)` that internally does both passes and returns whichever matched.
**Alternatives:**
- Template first, literal fallback — templates are more general, but makes literal registration pointless since the template already matches. Wastes computation on the more expensive path when a cheap exact match exists.
- Unified scoring — run both and pick highest-scoring. Doubles work for every lookup and complicates the confidence model with no practical benefit (a literal match is definitionally correct).
**Rationale:** Consistent with the existing cascade in TemplateBackedIntentNormaliser. Literal match is a certainty (the exact string was confirmed before); template match is an inference (structurally equivalent but not identical). Certainty should take precedence.
**Trade-offs:** A template that covers a broader pattern won't suppress an exact literal match. This is correct — the literal was confirmed and is the stronger signal.
**Depends on:** D2 (VariationCorpus storage), D3 (PatternElement representation)
**Sources:** `TemplateBackedIntentNormaliser.resolve()` cascade pattern
**Exploration:** quick
**Status:** captured

## D5: Collision detection — structural comparison of pattern shapes

**Choice:** Detect template-on-template collisions by comparing structural shapes: same fixed-word skeleton with compatible slot positions = collision. No synthetic test input generation needed. For template-vs-literal collisions, run the literal through the template matcher — if it matches a different intent's template, that's a collision.
**Alternatives:**
- Extend existing CollisionDetector with synthetic values — reuses the mechanism but requires generating realistic test values per SlotType. Synthetic values may not cover edge cases; e.g. a MONEY value "£100" might not trigger the same matching path as "one hundred pounds".
- Both structural + CollisionDetector — structural catches obvious overlaps, CollisionDetector catches subtle ones. But if structural comparison is correct, the second pass is redundant computation.
**Rationale:** Two templates collide when their fixed-word skeletons are identical (or one subsumes the other) and their slot positions are compatible. This is a property of the pattern structure, not of any particular input. Structural comparison is deterministic, complete, and doesn't depend on the quality of synthetic test values.
**Trade-offs:** Structural comparison may be slightly over-conservative — two templates with identical skeletons but incompatible slot types (MONEY vs DATE) can't actually collide in practice. But false-positive collisions (rejecting a registration that wouldn't actually conflict) are safer than false negatives.
**Depends on:** D3 (PatternElement representation gives us SlotType for structure comparison)
**Sources:** `CollisionDetector.java`, `IntentStructure.java`
**Exploration:** quick
**Status:** captured

## D6: Over-generalisation guard — minimum 2 fixed words

**Choice:** A parameterised variation template must contain at least 2 fixed (non-slot) words to be registered. Templates with fewer fixed words (e.g. "{amount}" or "Transfer {amount}") are rejected and the confirmation falls back to literal variation registration.
**Alternatives:**
- Min ratio of fixed to total tokens (e.g. 40%) — more nuanced but harder to reason about and tune. A template with 10 tokens where 4 are fixed (40%) might be fine, but a template with 3 tokens where 1 is fixed (33%) might not.
- No minimum, rely on collision detection — works for multi-intent namespaces but fails for unique intents where a too-broad template has nothing to collide with. Would silently over-match.
**Rationale:** 2 fixed words ensures the template captures meaningful structural context — enough to distinguish it from unrelated utterances. "Transfer {amount} from {source} to {target}" has 3 fixed words (transfer, from, to) and is clearly specific. "Transfer {amount}" has 1 and could match "Transfer denied" or "Transfer pending".
**Trade-offs:** Some legitimate short templates may be rejected (e.g. "pay {amount}" — 1 fixed word). These fall back to literal registration, which is correct but less general. Acceptable tradeoff for safety.
**Sources:** Issue #1141 acceptance criteria: "Templates don't over-generalise"
**Exploration:** quick
**Status:** captured

## D7: Registration strategy — both literal and template

**Choice:** When confirming a resolved intent with non-empty extractedFields and a valid template (passes D6 guard), register BOTH the literal surface form (existing behaviour) AND the parameterised template. When extractedFields is empty or the template fails the D6 guard, fall back to literal-only (existing behaviour).
**Alternatives:**
- Template only — the template subsumes the literal (it would match the original text). Cleaner corpus but loses the O(1) hash lookup for a known-good input, replacing it with token-by-token matching on every re-encounter.
- Template only with literal dedup — register the template, skip future literal confirmations that match an existing template. Reduces corpus size but adds lookup complexity on the write path and no measurable benefit.
**Rationale:** The literal is free insurance — O(1) certainty for an exact re-encounter. The template generalises to new parameter values. D4 (literal-first lookup order) ensures they compose correctly: exact re-encounters hit the literal; novel parameter values fall through to the template. No conflict, no redundancy.
**Trade-offs:** Slight corpus size increase (one literal + one template per confirmation vs just one entry). Negligible memory cost.
**Depends on:** D4 (lookup order ensures literal takes precedence), D6 (guard determines whether template is registered)
**Sources:** `TemplateBackedIntentFeedback.confirm()`
**Exploration:** quick
**Status:** captured

## D8: SlotType resolution — from TemplateSchema at registration time

**Choice:** When creating a parameterised template from extractedFields, resolve each field's SlotType by looking up the intent's `TemplateSchema.variables()` (which carries `VariableConstraint` per variable name). The registration API in platform-api carries `Map<String, String> fieldTypes` alongside the template pattern string, where values are SlotType names. The implementation maps these to `PatternElement.Slot(name, SlotType.valueOf(type))`.
**Alternatives:**
- Carry SlotType in the API signature — violates platform-api zero-dep (SlotType is in rule-language-api).
- Infer types at match time from token shape — fragile (is "current" a NAME or TEXT?) and loses the design-time type information.
**Rationale:** The TemplateSchema already declares variable types. At confirmation time, the confirmer (TemplateBackedIntentFeedback) has access to `UnifiedTemplateRegistry.schema()`. Resolving types at registration time and passing them as strings preserves the zero-dep boundary while giving the implementation full type information for matching.
**Trade-offs:** Registration depends on TemplateSchema being available. If the schema is missing (edge case — the intent was resolved by a path that doesn't have a schema), the template cannot carry types and falls back to literal-only.
**Depends on:** D3 (PatternElement internally), D1 (extractedFields as the source)
**Sources:** `TemplateSchema.variables()`, `VariableConstraint`, `SlotType`, platform-api zero-dep constraint
**Exploration:** quick (surfaced by decision review)
**Status:** captured

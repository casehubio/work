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

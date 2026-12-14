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

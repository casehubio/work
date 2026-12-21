## D1: Audit approach — empirical over analytical

**Choice:** Fix only the one mechanical bug (F2: synthesis prompt contradiction). Run Darwin. Use audit findings as an observation checklist for the results, not a pre-run fix list.
**Alternatives:**
- Fix all HIGH findings before Darwin re-run — delays the run, fixes may be unnecessary, feeds the audit-fix-audit cycle
- Skip the audit entirely — misses the synthesis prompt bug and loses the observation checklist
**Rationale:** An adversarial review of any complex system always finds concerns. The question is which ones degrade the output. Only the Darwin run answers that.
**Trade-offs:** Some fixable issues may cause avoidable problems in the Darwin run. Accepted: the observation checklist catches them.
**Sources:** STATUS.md lessons, darwin-trial-findings.md, brainstorm conversation
**Exploration:** quick
**Status:** captured

## D2: Architectural direction — orchestrator + fresh LLMs

**Choice:** The pipeline's next evolution separates an orchestrator LLM (analytical, graph-aware, writes briefs) from prose generator LLMs (fresh context, narrative mode, writes rich psychological content).
**Alternatives:**
- Keep single-LLM generation (current) — mode contamination produces structurally correct but psychologically thin content
- Pure prose retrieval with no graph — loses completeness checking, gap detection, and downstream CAPS/BDI integration
**Rationale:** An LLM in structural/analytical mode produces thin prose. A fresh LLM briefed with the right context produces rich content. The golden brief finding (STATUS.md) demonstrates that three sentences of context are enough — the orchestrator's job is to produce those sentences systematically.
**Trade-offs:** More LLM calls (cost), orchestrator brief quality becomes the bottleneck
**Sources:** STATUS.md golden brief findings, brainstorm conversation
**Exploration:** quick
**Status:** captured

## D3: Participant rendering — targeted context with disambiguation

**Choice:** Store entity relationships in the graph. For the prose LLM, provide only the participants relevant to the current section with enough context to disambiguate (full names, relationship to subject). Format (JSON vs. prose) doesn't matter — what matters is that the context is targeted and the LLM is fresh.
**Alternatives:**
- Pass the full entity inventory — dilutes attention, most entities irrelevant to any given section
- Pass no relationship context — LLM must reconstruct relationships from training data, which may fail for lesser-known entities
**Rationale:** The rendering format (JSON vs. prose) probably doesn't affect LLM prose quality — modern LLMs read both equally well. What matters is: (a) fresh LLM with no carryover from structural work, (b) only the relevant entities for this section, (c) full names for disambiguation so informal references ("Tim") resolve correctly.
**Trade-offs:** Orchestrator must select which entities are relevant per section — a filtering step
**Sources:** Brainstorm conversation
**Exploration:** quick
**Status:** captured

# Work Notes — #1389 Flow Wiring and Validation

## 2026-12-13 — Session 1

### Status: Complete

All five INTG findings (F1, F2, F17, F18, F19) addressed. Full test suite green (BUILD SUCCESS, 0 failures).

### What was done

| Commit | Finding | Change |
|--------|---------|--------|
| cf21c3dd2 | F1 | Per-worker document in FlowWorkerFunctionProvider |
| a481f7841 | F1 | Triage modification hash in document version |
| e1a7ee678 | F19 | Removed duplicate producers, CDI discovery, PlaybookWorkerFunctionProvider |
| 46a476222 | F2 | FlowDispatcherStartup, CasehubFlowContext.init moved to startup |
| e7a93a83b | F17 | Null guards on caseInstanceCache.get() |
| b1733ee46 | F17/F18 | FlowDefinitionValidator, AgentTaskBindingResolver hardening |
| 27ab3347a | — | Integration tests |
| 03ab9ed4e | — | Review fixes: fork recursion, null document guard |

### Design decisions

- Kept CasehubFlowContext static holder (engine-support-core can't depend on quarkus-arc for Arc.container())
- Kept 3-arg FlowWorkerFunctionHandler constructor (used by Spring EngineSupportAutoConfiguration and tests)
- agentId validation stays in AgentTaskBindingResolver at startup, not at YAML conversion time (agents may register dynamically)

### Next in queue

- #1390 Planning robustness (L/High) — different module, fresh session recommended

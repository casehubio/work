<!-- GENERATED FILE — do not edit directly.
     Edit claude-md.yaml in this repo + platform.yaml in parent,
     then run: python3 ../parent/docs/claude-md/generate.py
     Source: docs/claude-md/template.md + platform.yaml + claude-md.yaml -->

# CLAUDE.md

**Name:** casehub-work

## CaseHub Platform Context

**This repo:** Human task lifecycle, WorkItem inbox, SLA, delegation

**CaseHub** is a 31-repo Quarkus/Java platform for accountable multi-agent AI systems.
Four tiers:
- **Foundation:** platform, ledger, work, qhorus, eidos, neocortex, connectors, worker, ras, desiredstate, iot, pages, mosaic
- **Orchestration:** engine
- **Integration:** agency, claudony, workers, openclaw, ops, chat-app, casehub-langchain4j
- **Applications:** aml, clinical, devtown, life, drafthouse, quarkmind, soc, fsitrading, scaffold

This repo sits in the **foundation** tier.

**Pre-release discipline:**
- Best design is paramount — APIs can change across repos. No backward compatibility constraints.
- Right work in the right repo. Check platform docs first: does this already exist? Is this the right owner?
- Check decisions against the platform for coherence. Don't reinvent what another repo provides.

**Documentation — read via parent, write locally:**

Read all docs — including this repo's — through parent:
- `../parent/docs/INDEX.md` — start here, links to every repo and topic
- `../parent/docs/brief/PLATFORM-BRIEF.md` — full capability catalog
- `../parent/docs/repos/<name>/` — any repo's guides via submodule
- GitHub fallback: `https://raw.githubusercontent.com/casehubio/parent/main/docs/`

Parent aggregates all 31 repos as submodules under `docs/repos/<name>/`.
That includes this repo — don't follow links back into your own repo
through parent; you're already here.

Parent is READ-ONLY. Never commit or write to parent.

Write guide updates to this repo's local copies:
- `docs/guides/consumer-guide.md`
- `docs/guides/contributor-guide.md`

CI syncs local guides into parent's copies automatically.

---

## Project Type

**Type:** java
**Stack:** Java 21 (on Java 26 JVM), Quarkus 3.39.3

---

## Work Tracking

**Issue tracking:** enabled
**Repository:** casehubio/work

All commits reference an issue — `Refs #N` or `Closes #N`. Before implementation,
check for an active issue. If none, run issue-workflow Phase 1 first.

---

## Routing

| Artifact | Destination | Notes |
|----------|-------------|-------|
| adr | project | `docs/adr/` — promoted at epic close |
| specs | project | `docs/specs/` — promoted at epic close |
| blog | project | `docs/blog/` — promoted at work end |
| plans | workspace | stay permanently |
| design | workspace | epic journal stays permanently |
| snapshots | workspace | stay permanently |
| handover | workspace |  |

---

## Documentation Index

| Topic | Document | Section |
|-------|----------|---------|
| Module architecture (32 modules) | `docs/guides/contributor-guide.md` | §Module Architecture |
| Core/runtime split | `docs/guides/contributor-guide.md` | §Core/Runtime Split |
| Engine adapter internals | `docs/guides/contributor-guide.md` | §Engine Adapter Internals |
| Repository architecture | `docs/guides/contributor-guide.md` | §Runtime Repository Architecture |
| Event broadcasting | `docs/guides/contributor-guide.md` | §Event Broadcasting Architecture |
| Multi-instance coordination | `docs/guides/contributor-guide.md` | §Multi-Instance Coordination |
| Dependencies | `docs/guides/contributor-guide.md` | §Dependencies |
| WorkItem lifecycle & fields | `docs/guides/consumer-guide.md` | §WorkItem Lifecycle |
| SPIs to implement | `docs/guides/consumer-guide.md` | §SPIs to Implement |
| REST API | `docs/guides/consumer-guide.md` | §REST API |
| Flyway conventions | `docs/guides/consumer-guide.md` | §Flyway Conventions |
| Spring Boot integration | `docs/guides/consumer-guide.md` | §Spring Boot — MongoDB Persistence |
| Architecture record | `ARC42STORIES.MD` | §5 Building Block View, §9 Journeys |
| Module constraints | `docs/MODULES.md` | — |
| Gotchas reference | `docs/GOTCHAS.md` | — |
| Flyway version ranges | `docs/FLYWAY.md` | — |
| Configuration | `docs/guides/consumer-guide.md` | §Configuration |
| Delegation | `docs/guides/consumer-guide.md` | §Delegation |
| Progress model | `docs/guides/consumer-guide.md` | §Progress Model |
| Lifecycle events | `docs/guides/consumer-guide.md` | §Lifecycle Events |

---

## Build & Test

```bash
mvn clean install                        # build all modules
mvn test -Dtest=ClassName -pl runtime    # test specific module
mvn verify -pl integration-tests         # integration tests
```

**Use `mvn` not `./mvnw`** — wrapper not configured.

**Always scope with `-pl <module>`.** Full build has 20+ modules and will time out in AI context. Use `scripts/` helper scripts for hard timeouts.

**Versions:** Quarkus `3.39.3`, casehub `0.4-SNAPSHOT`. Bump together across all repos.

---

## Critical Gotchas

These cause silent failures — read before making changes in the relevant area.

- **Read `docs/GOTCHAS.md` before writing Java code.** Categorised gotchas for extension build, Hibernate/JPA, CDI/transactions, testing, domain behaviour, and cross-repo issues.
- **WorkItem, not Task.** Deliberately named to avoid collision with CNCF Serverless Workflow `Task` and CaseHub engine `Task`.
- **`callerRef` format matters.** Engine adapter: `case:{caseId}/pi:{planItemId}` or `case:{caseId}/gate:{gateId}`. Qhorus bridge: `qhorus:{channelId}/{messageId}/{correlationId}`.
- **`candidateScores` and `experiences` are opaque JSON.** Work repo treats them as TEXT columns — no engine type dependencies in work-api or work-runtime.

---

## IntelliJ MCP Tools

Two servers available: `mcp__intellij__*` and `mcp__intellij-index__*`. Prefer IntelliJ over Bash for all code navigation. Check availability at session start.


---

## Writing Style Guide

Blog and diary entries: load `~/claude-workspace/writing-styles/blog-technical.md` before drafting.

# CLAUDE.md

**Name:** casehub-work

## CaseHub Platform Context

This repo is one of 31 in the CaseHub platform — a multi-repo Quarkus/Java
infrastructure stack for accountable multi-agent AI systems. You are working
in ONE repo. Other repos own adjacent capabilities. Before designing anything,
check what already exists and where boundaries are.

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

All commits reference an issue — `Refs #N` or `Closes #N`. Link to parent epic.

---

## Routing

| Artifact       | Destination | Notes |
|----------------|-------------|-------|
| adr            | project     | `docs/adr/` — promoted at epic close |
| specs          | project     | `docs/specs/` — promoted at epic close |
| blog           | project     | `docs/blog/` — promoted at work end |
| plans          | workspace   | stay permanently |
| design         | workspace   | epic journal stays permanently |
| snapshots      | workspace   | stay permanently |
| handover       | workspace   | |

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

---

## Build & Test

```bash
mvn clean install                        # build all modules
mvn test -Dtest=ClassName -pl runtime    # test specific module
mvn verify -pl integration-tests         # integration tests
```

**Versions:** Quarkus `3.39.3`, casehub `0.4-SNAPSHOT`.

**Use `mvn` not `./mvnw`** — wrapper not configured.

**Always scope with `-pl <module>`.** Full build has 20+ modules and will time out in AI context. Use `scripts/` helper scripts for hard timeouts.

---

## Critical Gotchas

- **Read `docs/GOTCHAS.md` before writing Java code.** Categorised gotchas for extension build, Hibernate/JPA, CDI/transactions, testing, domain behaviour, and cross-repo issues.
- **WorkItem, not Task.** Deliberately named to avoid collision with CNCF Serverless Workflow `Task` and CaseHub engine `Task`.
- **`callerRef` format matters.** Engine adapter: `case:{caseId}/pi:{planItemId}` or `case:{caseId}/gate:{gateId}`. Qhorus bridge: `qhorus:{channelId}/{messageId}/{correlationId}`.
- **`candidateScores` and `experiences` are opaque JSON.** Work repo treats them as TEXT columns — no engine type dependencies in work-api or work-runtime.

---

## IntelliJ MCP Tools

Two servers available: `mcp__intellij__*` and `mcp__intellij-index__*`. Prefer
IntelliJ over Bash for all code navigation. Check availability at session start.

---

## Writing Style Guide

Blog and diary entries: load `~/claude-workspace/writing-styles/blog-technical.md` before drafting.

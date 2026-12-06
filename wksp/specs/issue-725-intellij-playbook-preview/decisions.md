# Decisions — #725 IntelliJ Playbook Preview

## D1: JCEF availability

**Choice:** Hard requirement — fail fast if JCEF is unavailable
**Alternatives:**
- Graceful fallback with "JCEF not available" message — more defensive but adds code for a rare case in a dev tool
**Rationale:** This is a developer tool, not end-user software. JCEF is bundled in IntelliJ 2024.2+ and virtually always available. Keeping the code simple is more valuable than handling a near-impossible edge case.
**Trade-offs:** Users who have deliberately disabled JCEF will get no preview at all
**Sources:** plugins/intellij/gradle.properties (platformVersion=2024.2)
**Exploration:** quick
**Status:** captured

## D2: JS bundle strategy

**Choice:** Vite library-mode entry point in existing pages-step-viewer package
**Alternatives:**
- Separate pages-step-viewer-jcef package — cleaner separation but adds a package for a single build output
- Gradle-driven bundle — keeps it in plugins/intellij but requires Node tooling in Gradle
**Rationale:** A single `jcef.ts` entry point with a Vite build config produces `dist/jcef-bundle.js` without introducing a new package. The bundle stays close to the source components it wraps.
**Trade-offs:** pages-step-viewer package gains a build concern (JCEF bundle) beyond its current library role
**Sources:** packages/pages-step-viewer/vite.config.ts, packages/pages-step-viewer/package.json
**Exploration:** quick
**Status:** captured

## D3: JCEF communication protocol

**Choice:** Direct JS execution — `executeJavaScript` for editor→preview, `JBCefJSQuery` for preview→editor
**Alternatives:**
- PostMessage protocol — slightly more decoupled but adds serialization overhead and message routing that JCEF doesn't need
**Rationale:** This is the standard IntelliJ JCEF pattern (same as the Markdown plugin). `JBCefJSQuery` is purpose-built for JCEF→Kotlin callbacks. PostMessage adds indirection for no benefit in a same-process panel.
**Trade-offs:** Tighter coupling to JCEF API, but that's the only consumer
**Sources:** IntelliJ TextEditorWithPreview API, existing spec Layer 5
**Exploration:** quick
**Status:** captured

## D4: Content sync strategy

**Choice:** DocumentListener with ~300ms debounce for live preview
**Alternatives:**
- File-save-only sync — simpler but preview only updates on save, less useful for iterating on YAML
**Rationale:** Matches the web split-view behavior. Live preview as you type is the whole point of the split editor.
**Trade-offs:** More frequent JCEF JS calls, but debouncing limits this to ~3/sec maximum
**Sources:** packages/pages-step-viewer/src/playbook-split-view.ts (debounce pattern)
**Exploration:** quick
**Status:** captured

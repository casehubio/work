# IntelliJ Playbook Preview Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use
> subagent-driven-development (recommended) or executing-plans to
> implement this plan task-by-task. Each task follows TDD
> (test-driven-development) and uses ide-tooling for structural
> editing. Steps use checkbox (`- [ ]`) syntax for tracking.

**Focal issue:** #725 — feat: IntelliJ FileEditorProvider with JCEF playbook preview
**Issue group:** #725

**Goal:** Add a split-view editor for `.playbook.yaml` files in IntelliJ
with a JCEF-based step viewer preview panel alongside the native text
editor, with bidirectional cursor/click sync.

**Architecture:** A Vite IIFE bundle (`jcef-bundle.js`) packages the
step-viewer web component for JCEF consumption. A Kotlin
`FileEditorProvider` creates a `TextEditorWithPreview` that pairs
IntelliJ's text editor with a `JBCefBrowser` loading the bundle.
Communication uses `executeJavaScript` (editor→preview) and
`JBCefJSQuery` (preview→editor).

**Tech Stack:** Kotlin (IntelliJ Platform SDK, JCEF), TypeScript/Lit
(step-viewer), Vite (IIFE bundling), Vitest (JS tests)

## Global Constraints

- IntelliJ platform version: 2024.2+ (`sinceBuild: 242`)
- JDK 21 for Kotlin compilation
- JCEF is a hard requirement — no fallback if unavailable
- Step-viewer bundle must be self-contained (all dependencies inlined)
- Existing LSP functionality must not be affected

---

## Batch 1: JCEF Bundle

The JS bundle that JCEF will load. After this batch, the bundle can be
tested standalone in a browser.

### Task 1: JCEF entry point and Vite config

**Files:**
- Create: `packages/pages-step-viewer/src/jcef.ts`
- Create: `packages/pages-step-viewer/src/jcef.test.ts`
- Create: `packages/pages-step-viewer/vite.jcef.config.ts`
- Modify: `packages/pages-step-viewer/package.json` (add `build:jcef` script)

**Interfaces:**
- Consumes: `PagesStepViewer` from `./pages-step-viewer.js` (`syncLine(line)`, `setActiveStep(address)`, `.steps`, `.positionInfos`, `.error` properties); `Walker.resolve` from `@casehubio/yaml-core/step`; `StepPositionScanner.scan`, `StepPositionScanner.findByAddress` from `@casehubio/yaml-core`; `demoCatalog` from `./demo-catalog.js`
- Produces: `window.updateYaml(yaml: string): void` — parses YAML, resolves steps, scans positions, pushes to viewer; `window.syncCursorLine(line: number): void` — highlights matching step in viewer; `window.registerClickCallback(fn: (line: string) => void): void` — wires step-click events to call `fn` with the line number string

- [ ] **Step 1: Write failing tests for the JCEF adapter**

Create `packages/pages-step-viewer/src/jcef.test.ts`. These tests
exercise the adapter functions in a JSDOM-like environment (Vitest
default). The adapter creates a `<pages-step-viewer>` element and wires
the window APIs.

```typescript
import { describe, it, expect, beforeEach, vi } from 'vitest';

describe('jcef adapter', () => {
  beforeEach(async () => {
    document.body.innerHTML = '<pages-step-viewer></pages-step-viewer>';
    // Dynamic import to allow module-level side effects to wire up
    await import('./jcef.js');
  });

  it('updateYaml parses steps and sets them on the viewer', () => {
    const yaml = '- action: greet\n  input:\n    message: hello\n';
    (window as any).updateYaml(yaml);
    const viewer = document.querySelector('pages-step-viewer') as any;
    expect(viewer.steps.length).toBe(1);
    expect(viewer.positionInfos.length).toBeGreaterThan(0);
    expect(viewer.error).toBeNull();
  });

  it('updateYaml sets error on invalid YAML', () => {
    (window as any).updateYaml('- action: foo\n  bad:\n bad');
    const viewer = document.querySelector('pages-step-viewer') as any;
    // Invalid YAML should not throw — error captured
    expect(viewer.error).not.toBeNull();
  });

  it('updateYaml handles empty string', () => {
    (window as any).updateYaml('');
    const viewer = document.querySelector('pages-step-viewer') as any;
    expect(viewer.steps).toEqual([]);
    expect(viewer.error).toBeNull();
  });

  it('syncCursorLine delegates to viewer.syncLine', () => {
    const yaml = '- action: greet\n  input:\n    message: hello\n- action: bye\n';
    (window as any).updateYaml(yaml);
    const viewer = document.querySelector('pages-step-viewer') as any;
    const spy = vi.spyOn(viewer, 'syncLine');
    (window as any).syncCursorLine(3);
    expect(spy).toHaveBeenCalledWith(3);
  });

  it('registerClickCallback wires step-click to callback with line', () => {
    const yaml = '- action: greet\n  input:\n    message: hello\n';
    (window as any).updateYaml(yaml);
    const callback = vi.fn();
    (window as any).registerClickCallback(callback);

    const viewer = document.querySelector('pages-step-viewer')!;
    viewer.dispatchEvent(new CustomEvent('viewer-select', {
      bubbles: true,
      composed: true,
      detail: { line: 0, endLine: 3 },
    }));

    expect(callback).toHaveBeenCalledWith('0');
  });
});
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `yarn --cwd packages/pages-step-viewer test -- --run src/jcef.test.ts`
Expected: FAIL — `./jcef.js` does not exist, `window.updateYaml` is not
a function

- [ ] **Step 3: Implement the JCEF adapter**

Create `packages/pages-step-viewer/src/jcef.ts`:

```typescript
import { parse } from 'yaml';
import type { ResolvedStep } from '@casehubio/yaml-core/step';
import { Walker } from '@casehubio/yaml-core/step';
import { StepPositionScanner, type StepLineInfo } from '@casehubio/yaml-core';
import { demoCatalog } from './demo-catalog.js';
import './pages-step-viewer.js';
import type { PagesStepViewer } from './pages-step-viewer.js';

let cachedInfos: StepLineInfo[] = [];

function getViewer(): PagesStepViewer {
  return document.querySelector('pages-step-viewer') as PagesStepViewer;
}

(window as any).updateYaml = (yaml: string): void => {
  const viewer = getViewer();
  if (!viewer) return;

  if (!yaml.trim()) {
    viewer.steps = [];
    viewer.positionInfos = [];
    viewer.error = null;
    cachedInfos = [];
    return;
  }

  try {
    const doc = parse(yaml) as unknown;
    if (!doc || !Array.isArray(doc)) {
      viewer.steps = [];
      viewer.positionInfos = [];
      viewer.error = doc ? 'YAML must be a list of steps' : null;
      cachedInfos = [];
      return;
    }
    const steps: ResolvedStep[] = Walker.resolve(
      doc as Record<string, unknown>[],
      demoCatalog,
    );
    const infos = StepPositionScanner.scan(yaml);
    viewer.steps = steps;
    viewer.positionInfos = infos;
    viewer.error = null;
    cachedInfos = infos;
  } catch (e) {
    viewer.steps = [];
    viewer.positionInfos = [];
    viewer.error = e instanceof Error ? e.message : String(e);
    cachedInfos = [];
  }
};

(window as any).syncCursorLine = (line: number): void => {
  const viewer = getViewer();
  if (viewer) viewer.syncLine(line);
};

(window as any).registerClickCallback = (fn: (line: string) => void): void => {
  const viewer = getViewer();
  if (!viewer) return;

  viewer.addEventListener('viewer-select', ((e: CustomEvent<{ line: number; endLine: number }>) => {
    fn(String(e.detail.line));
  }) as EventListener);
};
```

- [ ] **Step 4: Run tests to verify they pass**

Run: `yarn --cwd packages/pages-step-viewer test -- --run src/jcef.test.ts`
Expected: PASS (all 5 tests)

- [ ] **Step 5: Create the Vite JCEF build config**

Create `packages/pages-step-viewer/vite.jcef.config.ts`:

```typescript
import { defineConfig } from 'vite';

export default defineConfig({
  build: {
    lib: {
      entry: 'src/jcef.ts',
      formats: ['iife'],
      name: 'CaseHubStepViewer',
      fileName: () => 'jcef-bundle.js',
    },
    outDir: 'dist',
    emptyOutDir: false,
    rollupOptions: {
      output: {
        inlineDynamicImports: true,
      },
    },
  },
  esbuild: {
    target: 'es2022',
    tsconfigRaw: {
      compilerOptions: {
        experimentalDecorators: true,
        useDefineForClassFields: false,
      },
    },
  },
});
```

- [ ] **Step 6: Add build:jcef script to package.json**

In `packages/pages-step-viewer/package.json`, add to `"scripts"`:

```json
"build:jcef": "vite build --config vite.jcef.config.ts"
```

- [ ] **Step 7: Build the bundle and verify**

Run: `yarn --cwd packages/pages-step-viewer build:jcef`
Expected: `dist/jcef-bundle.js` created, single self-contained file

Verify the bundle contains the key functions:
Run: `grep -c 'updateYaml\|syncCursorLine\|registerClickCallback' packages/pages-step-viewer/dist/jcef-bundle.js`
Expected: 3 or more matches

- [ ] **Step 8: Commit**

```bash
git add packages/pages-step-viewer/src/jcef.ts \
       packages/pages-step-viewer/src/jcef.test.ts \
       packages/pages-step-viewer/vite.jcef.config.ts \
       packages/pages-step-viewer/package.json
git commit -m "feat(step-viewer): add JCEF bundle entry point with sync adapter

IIFE bundle for IntelliJ JCEF consumption. Exports window.updateYaml,
window.syncCursorLine, and window.registerClickCallback.

Refs #725"
```

---

## Batch 2: IntelliJ Plugin — FileEditorProvider and Preview Panel

The Kotlin side. After this batch, opening a `.playbook.yaml` file in
IntelliJ shows a split editor with live preview.

### Task 2: Preview HTML host page

**Files:**
- Create: `plugins/intellij/src/main/resources/preview/playbook-preview.html`

**Interfaces:**
- Consumes: `jcef-bundle.js` (from Task 1, copied alongside this file by Gradle)
- Produces: HTML page that JCEF loads; expects `<pages-step-viewer>` element to exist before bundle executes

- [ ] **Step 1: Create the HTML host page**

Create `plugins/intellij/src/main/resources/preview/playbook-preview.html`:

```html
<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="UTF-8">
  <style>
    * { box-sizing: border-box; margin: 0; padding: 0; }
    html, body { height: 100%; overflow: hidden; }
    body {
      background: #1e1e1e;
      color: #d4d4d4;
      font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', sans-serif;
    }
    pages-step-viewer {
      display: block;
      padding: 16px;
      overflow-y: auto;
      height: 100vh;
    }
  </style>
</head>
<body>
  <pages-step-viewer></pages-step-viewer>
  <script src="jcef-bundle.js"></script>
</body>
</html>
```

- [ ] **Step 2: Commit**

```bash
git add plugins/intellij/src/main/resources/preview/playbook-preview.html
git commit -m "feat(intellij): add playbook preview HTML host for JCEF

Minimal page that loads the step-viewer bundle for JCEF rendering.

Refs #725"
```

### Task 3: PlaybookPreviewPanel and PlaybookEditorProvider

**Files:**
- Create: `plugins/intellij/src/main/kotlin/io/casehub/intellij/playbook/PlaybookPreviewPanel.kt`
- Create: `plugins/intellij/src/main/kotlin/io/casehub/intellij/playbook/PlaybookEditorProvider.kt`
- Modify: `plugins/intellij/src/main/resources/META-INF/plugin.xml` (add fileEditorProvider registration)
- Modify: `plugins/intellij/build.gradle.kts` (add copyPreviewBundle task)

**Interfaces:**
- Consumes: `playbook-preview.html` (from Task 2); `jcef-bundle.js` (from Task 1); IntelliJ Platform SDK (`FileEditorProvider`, `TextEditorWithPreview`, `JBCefBrowser`, `JBCefJSQuery`, `Alarm`)
- Produces: `PlaybookEditorProvider` registered for `*.playbook.yaml` files; `PlaybookPreviewPanel` providing JCEF-based preview with bidirectional sync

- [ ] **Step 1: Create PlaybookPreviewPanel.kt**

Create `plugins/intellij/src/main/kotlin/io/casehub/intellij/playbook/PlaybookPreviewPanel.kt`:

```kotlin
package io.casehub.intellij.playbook

import com.intellij.openapi.Disposable
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.LogicalPosition
import com.intellij.openapi.editor.event.CaretEvent
import com.intellij.openapi.editor.event.CaretListener
import com.intellij.openapi.editor.event.DocumentEvent
import com.intellij.openapi.editor.event.DocumentListener
import com.intellij.openapi.fileEditor.FileEditor
import com.intellij.openapi.fileEditor.FileEditorState
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.UserDataHolderBase
import com.intellij.ui.jcef.JBCefBrowser
import com.intellij.ui.jcef.JBCefJSQuery
import com.intellij.util.Alarm
import org.cef.browser.CefBrowser
import org.cef.handler.CefLoadHandlerAdapter
import java.beans.PropertyChangeListener
import javax.swing.JComponent

class PlaybookPreviewPanel(
    private val editor: Editor,
    parentDisposable: Disposable,
) : UserDataHolderBase(), FileEditor {

    private val browser: JBCefBrowser
    private val jsQuery: JBCefJSQuery
    private val alarm = Alarm(Alarm.ThreadToUse.SWING_THREAD, this)
    private val debounceMs = 300

    init {
        val previewUrl = javaClass.getResource("/preview/playbook-preview.html")
            ?: throw IllegalStateException(
                "Playbook preview HTML not found in plugin resources. " +
                "Rebuild the plugin with the preview bundle."
            )

        browser = JBCefBrowser(previewUrl.toExternalForm())
        Disposer.register(this, browser)

        jsQuery = JBCefJSQuery.create(browser as com.intellij.ui.jcef.JBCefBrowserBase)
        jsQuery.addHandler { lineStr ->
            val line = lineStr.toIntOrNull() ?: return@addHandler null
            ApplicationManager.getApplication().invokeLater {
                if (!editor.isDisposed) {
                    editor.caretModel.moveToLogicalPosition(LogicalPosition(line, 0))
                    editor.scrollingModel.scrollToCaret(
                        com.intellij.openapi.editor.ScrollType.MAKE_VISIBLE
                    )
                }
            }
            null
        }

        browser.jbCefClient.addLoadHandler(object : CefLoadHandlerAdapter() {
            override fun onLoadEnd(cefBrowser: CefBrowser?, frame: org.cef.browser.CefFrame?, httpStatusCode: Int) {
                if (frame?.isMain == true) {
                    pushYaml()
                    registerClickCallback()
                }
            }
        }, browser.cefBrowser)

        editor.document.addDocumentListener(object : DocumentListener {
            override fun documentChanged(event: DocumentEvent) {
                scheduleYamlUpdate()
            }
        }, this)

        editor.caretModel.addCaretListener(object : CaretListener {
            override fun caretPositionChanged(event: CaretEvent) {
                val line = event.newPosition.line
                browser.cefBrowser.executeJavaScript(
                    "if(window.syncCursorLine) window.syncCursorLine($line);",
                    browser.cefBrowser.url, 0
                )
            }
        }, this)

        Disposer.register(parentDisposable, this)
    }

    private fun scheduleYamlUpdate() {
        alarm.cancelAllRequests()
        alarm.addRequest({ pushYaml() }, debounceMs)
    }

    private fun pushYaml() {
        val yaml = editor.document.text
        val escaped = yaml
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
            .replace("\t", "\\t")
        browser.cefBrowser.executeJavaScript(
            "if(window.updateYaml) window.updateYaml(\"$escaped\");",
            browser.cefBrowser.url, 0
        )
    }

    private fun registerClickCallback() {
        val js = "if(window.registerClickCallback) window.registerClickCallback(function(line) { ${jsQuery.inject("line")} });"
        browser.cefBrowser.executeJavaScript(js, browser.cefBrowser.url, 0)
    }

    override fun getComponent(): JComponent = browser.component
    override fun getPreferredFocusedComponent(): JComponent = browser.component
    override fun getName(): String = "Playbook Preview"
    override fun setState(state: FileEditorState) {}
    override fun isModified(): Boolean = false
    override fun isValid(): Boolean = true
    override fun addPropertyChangeListener(listener: PropertyChangeListener) {}
    override fun removePropertyChangeListener(listener: PropertyChangeListener) {}
    override fun dispose() {}
}
```

- [ ] **Step 2: Create PlaybookEditorProvider.kt**

Create `plugins/intellij/src/main/kotlin/io/casehub/intellij/playbook/PlaybookEditorProvider.kt`:

```kotlin
package io.casehub.intellij.playbook

import com.intellij.openapi.fileEditor.FileEditor
import com.intellij.openapi.fileEditor.FileEditorPolicy
import com.intellij.openapi.fileEditor.FileEditorProvider
import com.intellij.openapi.fileEditor.TextEditor
import com.intellij.openapi.fileEditor.TextEditorWithPreview
import com.intellij.openapi.fileEditor.impl.text.TextEditorProvider
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile

class PlaybookEditorProvider : FileEditorProvider, DumbAware {

    override fun accept(project: Project, file: VirtualFile): Boolean {
        return file.name.endsWith(".playbook.yaml")
    }

    override fun createEditor(project: Project, file: VirtualFile): FileEditor {
        val textEditor = TextEditorProvider.getInstance()
            .createEditor(project, file) as TextEditor
        val previewPanel = PlaybookPreviewPanel(
            textEditor.editor,
            textEditor,
        )
        return TextEditorWithPreview(
            textEditor,
            previewPanel,
            "Playbook Editor",
            TextEditorWithPreview.Layout.SHOW_EDITOR_AND_PREVIEW,
        )
    }

    override fun getEditorTypeId(): String = "casehub-playbook-preview"

    override fun getPolicy(): FileEditorPolicy = FileEditorPolicy.HIDE_DEFAULT_EDITOR
}
```

- [ ] **Step 3: Register the editor provider in plugin.xml**

In `plugins/intellij/src/main/resources/META-INF/plugin.xml`, add inside
the `<extensions defaultExtensionNs="com.intellij">` block, after the
existing `<weigher>` entry:

```xml
        <fileEditorProvider
                implementation="io.casehub.intellij.playbook.PlaybookEditorProvider"/>
```

- [ ] **Step 4: Add copyPreviewBundle task to build.gradle.kts**

In `plugins/intellij/build.gradle.kts`, add the `copyPreviewBundle` task
after the existing `copyServerBundle` task, and update the existing
`processResources` block to depend on both tasks. The final result should
be a single `processResources` block:

```kotlin
val copyPreviewBundle = tasks.register<Copy>("copyPreviewBundle") {
    from("../../packages/pages-step-viewer/dist/jcef-bundle.js")
    into(layout.buildDirectory.dir("resources/main/preview"))
}

tasks.named("processResources") {
    dependsOn(copyServerBundle)
    dependsOn(copyPreviewBundle)
}
```

- [ ] **Step 5: Verify the plugin builds**

Run: `JAVA_HOME=/path/to/jdk21 plugins/intellij/gradlew -p plugins/intellij buildPlugin`
Expected: BUILD SUCCESSFUL, plugin zip created in `build/distributions/`

- [ ] **Step 6: Commit**

```bash
git add plugins/intellij/src/main/kotlin/io/casehub/intellij/playbook/PlaybookPreviewPanel.kt \
       plugins/intellij/src/main/kotlin/io/casehub/intellij/playbook/PlaybookEditorProvider.kt \
       plugins/intellij/src/main/resources/META-INF/plugin.xml \
       plugins/intellij/build.gradle.kts
git commit -m "feat(intellij): add FileEditorProvider with JCEF playbook preview

TextEditorWithPreview split editor for *.playbook.yaml files. JCEF
panel renders step-viewer with bidirectional sync:
- DocumentListener (debounced 300ms) pushes YAML to preview
- CaretListener highlights active step in preview
- JBCefJSQuery receives step clicks and moves editor caret

Refs #725"
```

---

## Batch 3: Integration Verification

Wire everything together and verify the full flow.

### Task 4: End-to-end build and manual verification

**Files:**
- Modify: `plugins/intellij/src/main/resources/META-INF/plugin.xml` (update change-notes)

**Interfaces:**
- Consumes: All artifacts from Batches 1-2
- Produces: Verified working plugin

- [ ] **Step 1: Build the JCEF bundle**

Run: `yarn --cwd packages/pages-step-viewer build:jcef`
Expected: `packages/pages-step-viewer/dist/jcef-bundle.js` exists

- [ ] **Step 2: Build the full plugin**

Run: `JAVA_HOME=/path/to/jdk21 plugins/intellij/gradlew -p plugins/intellij clean buildPlugin`
Expected: BUILD SUCCESSFUL

- [ ] **Step 3: Verify the plugin archive contents**

Run: `unzip -l plugins/intellij/build/distributions/casehub-intellij-*.zip | grep -E 'preview|playbook'`
Expected output includes:
- `preview/playbook-preview.html`
- `preview/jcef-bundle.js`
- `playbook/PlaybookEditorProvider.class`
- `playbook/PlaybookPreviewPanel.class`

- [ ] **Step 4: Run verifyPlugin**

Run: `JAVA_HOME=/path/to/jdk21 plugins/intellij/gradlew -p plugins/intellij verifyPlugin`
Expected: No compatibility issues

- [ ] **Step 5: Update plugin.xml change-notes**

Add to the `<change-notes>` section in `plugin.xml`:

```xml
    <h3>0.2.0</h3>
    <ul>
        <li>Playbook split-view editor — YAML text editor with live step viewer preview</li>
        <li>Bidirectional sync — cursor position ↔ step highlighting</li>
    </ul>
```

Update `pluginVersion` in `gradle.properties` from `0.1.0` to `0.2.0`.

- [ ] **Step 6: Run all step-viewer tests to verify no regressions**

Run: `yarn --cwd packages/pages-step-viewer test -- --run`
Expected: All tests pass including new jcef.test.ts

- [ ] **Step 7: Commit**

```bash
git add plugins/intellij/src/main/resources/META-INF/plugin.xml \
       plugins/intellij/gradle.properties
git commit -m "feat(intellij): update plugin version and change-notes for playbook preview

Bump version to 0.2.0, add change-notes for the split-view editor
with bidirectional sync.

Refs #725"
```

## References

- [docs/specs/issue-725-intellij-playbook-preview/2026-12-06-intellij-playbook-preview-design.md] — design spec this plan implements
- [docs/specs/wip-helpdesk-form-pages/2026-11-19-playbook-split-view-design.md] — parent spec (Layer 5)
- [packages/pages-step-viewer/src/pages-step-viewer.ts] — viewer component with syncLine and setActiveStep
- [packages/pages-step-viewer/src/playbook-split-view.ts] — web split-view reference (parseAndResolve pattern)
- [packages/pages-step-viewer/src/step-click.ts] — step address assignment
- [packages/yaml-core/src/annotation/step-position-scanner.ts] — hierarchical address scanner
- [plugins/intellij/build.gradle.kts] — existing build with copyServerBundle pattern
- [plugins/intellij/src/main/resources/META-INF/plugin.xml] — current plugin registration
- [GitHub #725] — focal issue
- [GitHub #720] — parent issue (Layers 1-4, closed)

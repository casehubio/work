# Auth UI Migration: Mosaic → Pages — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use
> subagent-driven-development (recommended) or executing-plans to
> implement this plan task-by-task. Each task follows TDD
> (test-driven-development) and uses ide-tooling for structural
> editing. Steps use checkbox (`- [ ]`) syntax for tracking.

**Spec:** casehubio/casehub-pages#790 — migrate auth UI from mosaic to pages
**Focal issue:** casehubio/casehub-pages#790
**Issue group:** casehubio/casehub-pages#790, casehubio/casehub-mosaic#328, casehubio/casehub-mosaic#353

**Goal:** Move all auth/credential/login UI from mosaic (where it's misplaced as a domain component) to pages (where it belongs as infrastructure), enabling connectors and any pages app to consume auth UI without a mosaic dependency.

**Architecture:** Create a new `packages/pages-auth/` package in casehub-pages containing all connection-manager and login-page source files. Auth-related types (`ServiceConnection`, `ProviderBrand`, `WebAuthnCredential`, `ConsentRequest`, `AuthenticatorTransport`) move from `mosaic-core` to `pages-auth` (mosaic-core re-exports for backward compat). Mosaic's `connection-manager` and `login-page` components are replaced with thin re-export packages pointing to `@casehubio/pages-auth`. Add Apple to `ProviderBrandRegistry`.

**Tech Stack:** Lit 3, TypeScript, Vitest, Yarn workspaces, `--pages-*` CSS custom properties

## Global Constraints

- Both repos must build and pass tests independently at every batch boundary
- No breaking changes for existing consumers (mosaic re-exports from pages-auth)
- ARIA attributes preserved on all migrated components
- Custom element tag names preserved (`mosaic-connect-button`, `mosaic-login-page`, etc.) — rename is a separate concern
- All cross-references in docs, examples, guides updated
- `yarn build && yarn test && yarn typecheck` green in both repos at each batch boundary

---

## Batch 1: Create pages-auth package with types and registry

### Task 1: Scaffold pages-auth package and migrate auth types

**Files (pages repo):**
- Create: `packages/pages-auth/package.json`
- Create: `packages/pages-auth/tsconfig.json`
- Create: `packages/pages-auth/tsconfig.build.json`
- Create: `packages/pages-auth/vitest.config.ts`
- Create: `packages/pages-auth/src/types/connection.ts` (from mosaic-core `types/connection.ts`)
- Create: `packages/pages-auth/src/types/credential.ts` (from mosaic-core `types/credential.ts`)
- Create: `packages/pages-auth/src/types/index.ts`
- Create: `packages/pages-auth/src/index.ts`
- Modify: root `tsconfig.json` (add project reference)

**Interfaces:**
- Produces: `@casehubio/pages-auth` package exporting `ServiceConnection`, `ServiceConnectionStatus`, `ConsentRequest`, `ProviderBrand`, `WebAuthnCredential`, `AuthenticatorTransport`

- [ ] **Step 1: Create package.json**

```json
{
  "name": "@casehubio/pages-auth",
  "version": "0.1.0",
  "type": "module",
  "main": "dist/index.js",
  "types": "dist/index.d.ts",
  "scripts": {
    "build": "tsc -p tsconfig.build.json",
    "typecheck": "tsc --noEmit",
    "test": "vitest run",
    "clean": "rimraf dist"
  },
  "dependencies": {
    "@casehubio/pages-data": "workspace:*",
    "@casehubio/pages-primitives": "workspace:*",
    "lit": "^3.0.0"
  },
  "devDependencies": {
    "@open-wc/testing": "^4.0.0",
    "jsdom": "^25.0.0",
    "rimraf": "^6.1.0",
    "typescript": "~5.8.0",
    "vitest": "^3.0.0"
  }
}
```

- [ ] **Step 2: Copy tsconfig files from an existing pages package as template**

Use `packages/pages-ui-components/tsconfig.json` and `tsconfig.build.json` as reference. Adjust paths.

- [ ] **Step 3: Copy type files**

Copy `connection.ts` and `credential.ts` from mosaic-core `types/` to `packages/pages-auth/src/types/`. These are pure interfaces with no imports — straight copy.

Create `packages/pages-auth/src/types/index.ts`:
```typescript
export type { ServiceConnection, ServiceConnectionStatus, ConsentRequest, ProviderBrand } from './connection.js';
export type { WebAuthnCredential, AuthenticatorTransport } from './credential.js';
```

- [ ] **Step 4: Create src/index.ts with type re-exports**

```typescript
export type {
  ServiceConnection,
  ServiceConnectionStatus,
  ConsentRequest,
  ProviderBrand,
  WebAuthnCredential,
  AuthenticatorTransport,
} from './types/index.js';
```

- [ ] **Step 5: Add vitest.config.ts**

Copy from an existing pages package, adjust paths.

- [ ] **Step 6: Add project reference to root tsconfig.json**

- [ ] **Step 7: Run `yarn install && yarn workspace @casehubio/pages-auth typecheck`**

Expected: PASS

- [ ] **Step 8: Commit in pages repo**

### Task 2: Migrate controllers (OAuthFlowController, ProviderBrandRegistry)

**Files (pages repo):**
- Create: `packages/pages-auth/src/controllers/oauth-flow-controller.ts` (from mosaic)
- Create: `packages/pages-auth/src/controllers/oauth-flow-controller.test.ts` (from mosaic)
- Create: `packages/pages-auth/src/controllers/provider-brand-registry.ts` (from mosaic)
- Create: `packages/pages-auth/src/controllers/provider-brand-registry.test.ts` (from mosaic)
- Create: `packages/pages-auth/src/topics.ts` (from mosaic)
- Modify: `packages/pages-auth/src/index.ts` (add controller exports)

**Interfaces:**
- Consumes: types from Task 1
- Produces: `OAuthFlowController`, `ProviderBrandRegistry`, `defaultBrandRegistry`, `ConnectionManagerTopics` (now `AuthTopics`)

- [ ] **Step 1: Copy controller source files**

Copy from `components/connection-manager/src/controllers/` and `src/topics.ts`. Update imports from `@casehubio/mosaic-core` to `../types/index.js`.

- [ ] **Step 2: Copy controller test files**

Copy tests, update imports.

- [ ] **Step 3: Add Apple to ProviderBrandRegistry**

Add `'apple'` to the built-in providers with Apple's brand SVG and color.

- [ ] **Step 4: Update index.ts exports**

Add `OAuthFlowController`, `ProviderBrandRegistry`, `defaultBrandRegistry`, topics.

- [ ] **Step 5: Run tests**

`yarn workspace @casehubio/pages-auth test`
Expected: PASS

- [ ] **Step 6: Commit in pages repo**

### Task 3: Migrate UI primitives

**Files (pages repo):**
- Create: `packages/pages-auth/src/primitives/connect-button.ts` (from mosaic)
- Create: `packages/pages-auth/src/primitives/connect-button.test.ts`
- Create: `packages/pages-auth/src/primitives/passkey-register-button.ts`
- Create: `packages/pages-auth/src/primitives/passkey-register-button.test.ts`
- Create: `packages/pages-auth/src/primitives/passkey-authenticate-button.ts`
- Create: `packages/pages-auth/src/primitives/passkey-authenticate-button.test.ts`
- Create: `packages/pages-auth/src/primitives/passkey-row.ts`
- Create: `packages/pages-auth/src/primitives/passkey-row.test.ts`
- Create: `packages/pages-auth/src/primitives/provider-status-row.ts`
- Create: `packages/pages-auth/src/primitives/provider-status-row.test.ts`
- Create: `packages/pages-auth/src/primitives/scope-list.ts`
- Create: `packages/pages-auth/src/primitives/scope-list.test.ts`
- Modify: `packages/pages-auth/src/index.ts`

**Interfaces:**
- Consumes: types from Task 1, controllers from Task 2
- Produces: all 6 primitive components with original custom element tag names

- [ ] **Step 1: Copy all primitive source and test files**

Copy from `components/connection-manager/src/primitives/`. Update imports from `@casehubio/mosaic-core` to `../types/index.js` and from `../controllers/` to local paths.

- [ ] **Step 2: Update index.ts exports**

Add all primitive class and type exports.

- [ ] **Step 3: Run tests**

`yarn workspace @casehubio/pages-auth test`
Expected: PASS

- [ ] **Step 4: Commit in pages repo**

## Batch 2: Migrate composed pages and dev-auth integration

### Task 4: Migrate ConnectionManagementPage and LoginPage

**Files (pages repo):**
- Create: `packages/pages-auth/src/connection-management-page.ts` (from mosaic)
- Create: `packages/pages-auth/src/connection-management-page.test.ts`
- Create: `packages/pages-auth/src/login-page.ts` (from mosaic login-page)
- Create: `packages/pages-auth/src/login-page.test.ts`
- Modify: `packages/pages-auth/src/index.ts`

**Interfaces:**
- Consumes: all primitives from Task 3
- Produces: `ConnectionManagementPage`, `LoginPage` components

- [ ] **Step 1: Copy page source and test files**

Copy `connection-management-page.ts` from connection-manager and `login-page.ts` from login-page. Update imports — `@casehubio/mosaic-connection-manager` becomes local imports, `@casehubio/mosaic-core` becomes `./types/index.js`.

- [ ] **Step 2: Update index.ts exports**

Add `ConnectionManagementPage` and `LoginPage`.

- [ ] **Step 3: Run full pages-auth test suite**

`yarn workspace @casehubio/pages-auth test`
Expected: PASS

- [ ] **Step 4: Run full pages build and typecheck**

`yarn build && yarn typecheck`
Expected: PASS

- [ ] **Step 5: Commit in pages repo**

### Task 5: Update pages consumer/contributor guides and dev-auth docs

**Files (pages repo):**
- Modify: `docs/guides/consumer-guide.md` (add pages-auth section)
- Modify: `docs/guides/contributor-guide.md` (add pages-auth package description)

- [ ] **Step 1: Add pages-auth to consumer guide**

Document: package purpose, components list, usage examples (OAuth, passkey, login page), `ProviderBrandRegistry` with built-in providers including Apple, `AuthTopics`.

- [ ] **Step 2: Add pages-auth to contributor guide**

Add package entry with architecture notes — relationship to dev-auth-gate, how it replaces the dev-only auth for production.

- [ ] **Step 3: Commit in pages repo**

## Batch 3: Mosaic cleanup — re-exports and removals

### Task 6: Replace mosaic connection-manager and login-page with re-exports

**Files (mosaic repo):**
- Modify: `components/connection-manager/src/index.ts` → thin re-export from `@casehubio/pages-auth`
- Modify: `components/connection-manager/package.json` → depend on `@casehubio/pages-auth` instead of mosaic-core
- Remove: all source files in `components/connection-manager/src/` except `index.ts`
- Remove: all test files in `components/connection-manager/src/`
- Modify: `components/login-page/src/index.ts` → thin re-export
- Modify: `components/login-page/package.json` → depend on `@casehubio/pages-auth`
- Remove: `components/login-page/src/login-page.ts`, `login-page.test.ts`

**Interfaces:**
- Consumes: `@casehubio/pages-auth` from pages repo
- Produces: backward-compatible `@casehubio/mosaic-connection-manager` and `@casehubio/mosaic-login-page` packages that re-export everything

- [ ] **Step 1: Update connection-manager package.json**

Replace `@casehubio/mosaic-core` dependency with `@casehubio/pages-auth: "*"`. Remove `@casehubio/pages-data` and `@casehubio/pages-primitives` (pages-auth pulls these).

- [ ] **Step 2: Replace connection-manager index.ts with re-exports**

```typescript
export {
  ConnectionManagementPage,
  ProviderBrandRegistry, defaultBrandRegistry,
  OAuthFlowController,
  ScopeList, ConnectButton, ProviderStatusRow,
  PasskeyRow, PasskeyRegisterButton, PasskeyAuthenticateButton,
} from '@casehubio/pages-auth';
export type { OAuthFlowOptions, OAuthFlowResult } from '@casehubio/pages-auth';
// Re-export topics under old name for backward compat
export { AuthTopics as ConnectionManagerTopics } from '@casehubio/pages-auth';
```

- [ ] **Step 3: Remove original source and test files**

Delete all `.ts` files from `components/connection-manager/src/` except `index.ts`. Delete the `controllers/` and `primitives/` directories.

- [ ] **Step 4: Update login-page similarly**

Replace `login-page/src/index.ts` with:
```typescript
export { LoginPage } from '@casehubio/pages-auth';
```

Update `login-page/package.json` to depend on `@casehubio/pages-auth` instead of `@casehubio/mosaic-connection-manager` and `@casehubio/mosaic-core`.

Remove `login-page.ts` and `login-page.test.ts`.

- [ ] **Step 5: Update mosaic-core to re-export auth types from pages-auth**

In `packages/mosaic-core/src/types/connection.ts` and `credential.ts`: replace type definitions with re-exports from `@casehubio/pages-auth`. Add `@casehubio/pages-auth` as a dependency to `mosaic-core/package.json`.

- [ ] **Step 6: Run mosaic build and test**

`yarn build && yarn test && yarn typecheck`
Expected: PASS — all existing consumers of `@casehubio/mosaic-connection-manager`, `@casehubio/mosaic-login-page`, and `@casehubio/mosaic-core` see the same exports.

- [ ] **Step 7: Commit in mosaic repo**

### Task 7: Update mosaic docs, examples, and guides

**Files (mosaic repo):**
- Modify: `docs/guides/consumer-guide.md` — update connection-manager and login-page entries to note migration to pages-auth, link to pages docs
- Modify: `docs/guides/contributor-guide.md` — update connection-manager and login-page entries
- Modify: `examples/src/pages/connection-manager-page.ts` — update import to `@casehubio/pages-auth`
- Modify: `examples/src/main.ts` — update if needed
- Modify: `examples/src/shell.ts` — update if needed

- [ ] **Step 1: Update consumer guide**

Mark connection-manager and login-page as "Re-exported from `@casehubio/pages-auth`". Note that new code should import from pages-auth directly.

- [ ] **Step 2: Update contributor guide**

Update the connection-manager and login-page sections to note the source of truth is now pages-auth.

- [ ] **Step 3: Update examples to import from pages-auth**

Update `connection-manager-page.ts` imports.

- [ ] **Step 4: Run mosaic build and tests**

`yarn build && yarn test && yarn typecheck`
Expected: PASS

- [ ] **Step 5: Commit in mosaic repo**

## Batch 4: Issue migration and gap analysis

### Task 8: Transfer and update GitHub issues

- [ ] **Step 1: Transfer mosaic #328 to pages**

`gh issue transfer 328 casehubio/casehub-pages --repo casehubio/casehub-mosaic`

MCP server auth management — now unblocked since pages-auth is consumable by connectors.

- [ ] **Step 2: Close mosaic #353 as resolved**

The dependency inversion (#353 — "MCP server: move downstream to consume mosaic connection UI") is resolved by the migration. Close with a comment explaining the resolution.

- [ ] **Step 3: Update pages #790 with completion status**

Comment on #790 with what was done and links to the commits in both repos.

- [ ] **Step 4: Update connectors #420 comment**

Add a comment noting that `@casehubio/pages-auth` is now available for connectors to consume directly.

- [ ] **Step 5: Commit any remaining changes**

### Task 9: Gap analysis (HARD GATE — do not skip)

**This task is a mandatory gate. The migration is NOT complete until every check passes.**

- [ ] **Step 1: Source file audit**

Verify every source file from mosaic `connection-manager/src/` and `login-page/src/` has a corresponding file in `pages-auth/src/`. Comparison must be exhaustive:

```
# List all .ts files in mosaic connection-manager (excluding index.ts)
find components/connection-manager/src -name "*.ts" -not -name "index.ts" -not -name "*.test.ts" | sort

# List all .ts files in pages pages-auth (excluding index.ts and types/)
find packages/pages-auth/src -name "*.ts" -not -name "index.ts" -not -path "*/types/*" -not -name "*.test.ts" | sort

# Diff the two lists — every mosaic file must have a pages counterpart
```

Report any files present in mosaic but missing from pages.

- [ ] **Step 2: Test coverage audit**

Verify every test file from mosaic has a corresponding test in pages-auth:

```
find components/connection-manager/src -name "*.test.ts" | sort
find components/login-page/src -name "*.test.ts" | sort
# vs
find packages/pages-auth/src -name "*.test.ts" | sort
```

Report any test files missing from pages.

- [ ] **Step 3: Export audit**

Compare the exports of `@casehubio/mosaic-connection-manager` (old index.ts, from git history) and `@casehubio/mosaic-login-page` with the exports of `@casehubio/pages-auth`. Every symbol that was previously exported must still be accessible from pages-auth. Check:

- Class exports (components, controllers)
- Type exports (interfaces)
- Const exports (topics, default registry)

Report any missing exports.

- [ ] **Step 4: Type backward compatibility audit**

Verify mosaic-core still exports all auth types (`ServiceConnection`, `ServiceConnectionStatus`, `ConsentRequest`, `ProviderBrand`, `WebAuthnCredential`, `AuthenticatorTransport`) and that they resolve through the re-export chain.

- [ ] **Step 5: Custom element tag name audit**

Verify all original custom element tag names are preserved in pages-auth:

```
grep -rn "@customElement" packages/pages-auth/src/ --include="*.ts"
```

Expected: `mosaic-connect-button`, `mosaic-provider-status-row`, `mosaic-scope-list`, `mosaic-passkey-row`, `mosaic-passkey-register-button`, `mosaic-passkey-authenticate-button`, `mosaic-connection-management`, `mosaic-login-page`

- [ ] **Step 6: Cross-reference audit**

Verify all references to connection-manager and login-page in mosaic docs, examples, and config have been updated:

```
grep -rn "connection-manager\|login-page" docs/ examples/ --include="*.ts" --include="*.md" --include="*.html"
```

Remaining references should be re-export documentation or historical blog entries (which are not updated — they describe what was true at the time).

- [ ] **Step 7: ARIA audit**

Run `yarn aria-check` in both repos. Verify no ARIA regressions from the migration.

- [ ] **Step 8: Build verification — both repos**

```
# Pages repo
yarn build && yarn test && yarn typecheck

# Mosaic repo
yarn build && yarn test && yarn typecheck && yarn aria-check
```

Both must pass. Any failure is a migration gap.

- [ ] **Step 9: Apple provider verification**

Verify Apple is registered in `ProviderBrandRegistry`:

```
grep -n "apple" packages/pages-auth/src/controllers/provider-brand-registry.ts
```

Expected: Apple brand entry with SVG icon, display name, and brand color.

- [ ] **Step 10: Issue audit**

Verify:
- mosaic #328 transferred to pages (or new issue in pages)
- mosaic #353 closed with resolution comment
- pages #790 updated with completion status
- connectors #420 commented with availability note

- [ ] **Step 11: Gap report**

Produce a final report:

```
## Migration Gap Analysis Report

### Source files: [PASS/FAIL — N files migrated, M missing]
### Test files: [PASS/FAIL — N tests migrated, M missing]  
### Exports: [PASS/FAIL — N symbols verified, M missing]
### Type backward compat: [PASS/FAIL]
### Custom element tags: [PASS/FAIL — N tags preserved]
### Cross-references: [PASS/FAIL — N updated, M stale]
### ARIA: [PASS/FAIL]
### Build (pages): [PASS/FAIL]
### Build (mosaic): [PASS/FAIL]
### Apple provider: [PASS/FAIL]
### Issues: [PASS/FAIL — N transferred/closed/updated]

Overall: [PASS/FAIL]
```

**If any check is FAIL: do not proceed. Fix the gap, re-run the failing check, and update the report.**

## References

- casehubio/casehub-pages#790 — migration issue
- casehubio/casehub-mosaic#224 — original connection & identity UI epic (closed)
- casehubio/casehub-mosaic#328 — MCP server auth management (open, to transfer)
- casehubio/casehub-mosaic#353 — dependency inversion (open, to close)
- casehubio/connectors#420 — cross-SPI credential lifecycle (open)
- `components/connection-manager/src/` — 20 source files (10 source + 10 tests)
- `components/login-page/src/` — 3 source files (1 source + 1 test + index)
- `packages/mosaic-core/src/types/connection.ts` — ServiceConnection, ConsentRequest, ProviderBrand
- `packages/mosaic-core/src/types/credential.ts` — WebAuthnCredential, AuthenticatorTransport
- `packages/pages-ui/src/auth/` — existing dev-auth-gate (stays in pages-ui)

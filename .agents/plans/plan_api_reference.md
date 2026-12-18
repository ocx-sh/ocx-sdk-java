# Plan: The API reference inside the docs site

- **Date:** 2026-12-18
- **Status:** Built (step 0, lanes A to C and step I, on branch `fb-int`); the one open item is the owner review below
- **Design:** [design_api_reference.md](../adrs/design_api_reference.md) (decisions A-01 to A-08, the data contract)

Goal: the API of `sh.ocx:ocx-sdk` and of the plugin `sh.ocx` as pages of the Starlight site, from committed doclet
data, with no JDK in the site build.

Contents: [Precondition](#precondition) · [Step 0 Contract](#step-0-contract) · [Lane A Doclet and data](#lane-a-doclet-and-data) ·
[Lane B Pages](#lane-b-pages) · [Lane C Content, twins and gates](#lane-c-content-twins-and-gates) ·
[Step I Integration](#step-i-integration) · [Build record](#build-record) · [Owner review](#owner-review) · [Done when](#done-when)

## Precondition

The site lane is merged on the local branch `fb-int` and not yet on `main`. It edits `taskfiles/docs.taskfile.yml`,
`site/lighthouse.budgets.mjs`, `site/scripts/gen-content.mjs` and `ocx-gradle-plugin/build.gradle.kts`, which the
lanes below also touch. Step 0 branches from `fb-int` as `api-int`, and every lane worktree branches from `api-int`.
Until the site lane reaches `main`, the feature branch carries both.

## Step 0 Contract

One commit on the feature branch before any lane starts. Both lanes test against it and never change it. A needed
change goes back through this step and both lanes rebase.

| Owns | Content |
|---|---|
| `.agents/adrs/design_api_reference.md` | The decision record. |
| `.agents/plans/plan_api_reference.md` | This plan. |
| `site/api/schema.mjs` | The zod schema of section 3 (index file, type file, member, tokens, doc), built on `astro/zod`. Exports `SCHEMA = 1`, `indexSchema`, `typeSchema` and `ALLOWED` (the element and attribute allow-list of section 8). |
| `site/api/data.mjs` | Loads a data directory (default `site/api-data`, override `API_DATA_DIR`), parses every file with the schema, checks every fragment against `ALLOWED`, builds the id index, and exports `typeUrl(id)`, `refUrl(ref)`, `twinUrl(ref)`, `frag(html)` and `plain(html)`. Throws on an unknown id. Reads by `process.cwd()`, never by `import.meta.url`, which breaks in Astro's prerender bundle. |
| `tools/apidoc/fixture/src/` | A small Java tree, package `fx`: the prototype's `Hostile` class, plus one record, one enum, one interface with a default method, one nested type, an overload pair, a generic method with wildcards and varargs, a `@Nullable` type-use, an override without a comment, an exception subclass, and a `package-info.java`. The `@Nullable` annotation type sits beside it in `fxsupport/`, outside the documented package, because a documented annotation type fails the doclet run. |
| `tools/apidoc/fixture/golden/fixture/` | The expected data of that tree in the per-type layout: `index.json` and one file per type, in the byte form of design section 3.8. Made from the prototype doclet's output on the tree, reshaped to section 3 and checked field by field. |
| `site/scripts/api-contract.test.mjs` | Every golden file parses against the schema and is byte-equal to a reference writer of design section 3.8; a mutated copy with `<script>`, an `onclick` attribute, a `javascript:` href, `schema: 2`, an unknown `r`, an unknown key or a duplicate member id fails to load. |

Red first: the test runs before `schema.mjs` exists and fails on the import, then on each mutation before the
allow-list check is written.

Prove: `ocx exec -g docs -- pnpm --dir site test`, `ocx exec -- task docs:sources` and `ocx exec -- task scripts:test`.

The design record, sections 3.8 to 3.10, holds the decisions that section 3 left open (byte form, sort orders, the
loader exports, what the fixture covers). Lane A writes to those bytes; lane B reads through the loader.

## Lane A Doclet and data

Worktree `.agents/worktrees/api-doclet`. Depends on step 0.

| Owns | Builds |
|---|---|
| `tools/apidoc/*.java` | The doclet from the prototype `ApiDoclet.java`, split into options, model walk, doc fragments and JSON writer. Adds the per-type layout, `schema`, `module`, `package`, `enclosing`, `--ref-prefix`, the export scope rule, the duplicate-id failure and the loud failures of section 3.6. |
| `build-logic/src/main/kotlin/ocx.api-data.gradle.kts` | `compileApiDoclet` and `apiData`, about 30 lines; the Gradle docs link from `gradle.gradleVersion`. |
| `ocx-sdk/build.gradle.kts`, `ocx-gradle-plugin/build.gradle.kts` | One `id("ocx.api-data")` line each; `--exclude-package sh.ocx.gradle.internal` in the plugin. |
| `scripts/api_data.py` | `generate` (run Gradle, replace `site/api-data/`), `check` (run into a temporary directory, diff, name the first files and the fix command) and `fixture` (compile the doclet and run `javadoc` on the fixture tree with the Temurin 25 of `gradle_run.java_home`, compare with the golden files). |
| `scripts/tests/test_api_data.py` | Unit tests of the diff, the message and the directory replace, with no JDK. |
| `taskfiles/api.taskfile.yml`, `taskfile.yml` | `api:generate`, `api:check`, `api:test`; the include; `api:test` and `api:check` in `ci:lint` after `sdkgen:check`. |
| `site/api-data/**` | The generated data, committed. |

Tests, each seen red once:

1. `api:test` against the golden files fails before the doclet writes the per-type layout.
2. The hostile fixture: no `script`, no event attribute, no `javascript:` href survives.
3. A fixture comment with `{@inheritDoc}` fails the run with one line naming the file; so does a duplicate member id.
4. A second `apiData` run gives identical bytes.
5. `api:check` fails after a one-character edit of a file in `site/api-data/` and after deleting one, and passes
   after `api:generate`.
6. The plugin data links `EnvName` with `r`, and holds no type of `sh.ocx.gradle.internal`.

Prove:

```sh
ocx exec -- task api:test
ocx exec -- task api:generate
ocx exec -- task api:check
ocx exec -- task scripts:test
ocx exec -- task scripts:structure
ocx exec -- task lock:check
```

`lock:check` and `scripts:structure` must stay green unchanged: no dependency, no second `-Werror` home.

## Lane B Pages

Worktree `.agents/worktrees/api-pages`. Depends on step 0. Develops against the golden data with
`API_DATA_DIR=../tools/apidoc/fixture/golden`; renders the real data at step I.

| Owns | Builds |
|---|---|
| `site/src/pages/api/index.astro` | The landing page. |
| `site/src/pages/api/[module]/index.astro` | The module index. |
| `site/src/pages/api/[module]/[pkg]/index.astro` | The package page with its type table. |
| `site/src/pages/api/[module]/[pkg]/[name].astro` | The type page, section 4 of the design, inside `StarlightPage` with the `h2` headings only. |
| `site/src/components/api/*.astro` | `Tokens`, `Signature`, `Member`, `DocBlock`, `SummaryTable`. |
| `site/api/sidebar.mjs` | `apiSidebar()`: the nine links from the data. |
| `site/astro.config.mjs` | One group `{ label: 'API', items: apiSidebar() }` under Reference. |
| `site/src/styles/site.css` | Signature box, member spacing, tag lists, summary tables, narrow-screen stacking. Only `--ocx-*` and `--sl-*` tokens, so light and dark follow the theme. |
| `site/scripts/check-api.mjs`, `site/package.json` | The structural check of design section 6 over `dist`; appended to the `check` script. |
| `site/scripts/api-pages.test.mjs` | Node tests of the check and the sidebar. |

Tests, each seen red once:

1. `check-api` fails on a built fixture page with a duplicate id, a leftover `data-ref`, a second `h1`, and on a data
   type with no page.
2. A link token whose `r` names no page fails the build.
3. A member named `methods` does not collide with the group heading (`section-methods`).
4. `apiSidebar()` returns one module link and one package link for the fixture, in that order.

Prove: `ocx exec -g docs -- pnpm --dir site test`, `ocx exec -- task docs:build`, `ocx exec -- task docs:links`.
Then light and dark screenshots of the landing, a package page, `RetryPolicy`, `Ocx` and `ErrorDetail` go into the
review.

## Lane C Content, twins and gates

Worktree `.agents/worktrees/api-content`. Depends on step 0. File-disjoint from lane B.

| Owns | Builds |
|---|---|
| `site/scripts/gen-content.mjs` | The `api:` link rewrite (page and twin), the call to the twin writer, the "API" section of `llms.txt`. |
| `site/scripts/api-twin.mjs` | Markdown twins of every API page under `site/public/api/...`: `java` fences built from tokens, an HTML-to-Markdown pass for the allow-listed elements only. |
| `site/scripts/gen-content.test.mjs`, `site/scripts/api-twin.test.mjs` | Tests of the rewrite, the twins and `llms.txt`. |
| `site/lighthouse.budgets.mjs`, `site/scripts/lighthouse.mjs`, `site/scripts/lighthouse.test.mjs` | The `api/` matrix entry with categories only and the reason comment; the catch-all excludes `api/`; the sample rule of design section 6; `LH_API=all`. |
| `scripts/tests/test_docs_inventory.py` | A case that `items: apiSidebar()` adds no slug, and that a literal `{ label: 'Library', link: '/api/library/' }` inside `items: [...]` does. |

Tests, each seen red once:

1. An unknown `api:` id and an unknown member id fail `gen-content.mjs` with the page and the link named.
2. The twin of the golden `Hostile` holds no HTML tag.
3. `llms.txt` gains exactly the landing, the module and the package twins.
4. `assertMatrix()` gives an `api/` page only the four category assertions, and a guide page all budgets.
5. The sample holds every kind, every package page and the largest pages; it changes when a fixture adds a kind.

Prove: `ocx exec -g docs -- pnpm --dir site test`, `ocx exec -- task scripts:test`, `ocx exec -- task docs:inventory`.

## Step I Integration

On the feature branch, after the three lanes merge into it. One owner, in this order.

1. Build the site on the real data: `ocx exec -- task docs:build`, `docs:links`, `docs:lighthouse`. Fix in the lane
   that owns the file.
2. Remove the site lane's `docs:javadoc` task and its call in `docs:build`, the `--no-build` coupling and the
   "every page but api/" wording of `docs:lighthouse`, and the Javadoc paths in `docs:clean`. `docs:clean` also
   removes `site/public/api`. Owns `taskfiles/docs.taskfile.yml`.
3. Shrink `docs/reference/library.md` to what a generator cannot say: coordinates and module name, the
   environment variables, the stability policy and the bound facts. The package list becomes links to the package
   pages. "API of single items" becomes "API" with a link to `/api/library/`. The generated-commands table stays
   only if no API page states it.
4. Shrink `docs/reference/plugin.md` to the plugin id, the lifecycle tasks, the Gradle properties and the behaviour
   across types. The extension, `OcxExec`, `OcxService`, `OcxExecResult` and the exceptions become one line each with
   an `api:` link. Every `<!-- fact: ... -->` marker stays, so `doc_facts.py facts --require` stays green.
5. Guides: replace a backticked class or method name with an `api:` link where it helps the reader. Editorial, not a
   gate.
6. `AGENTS.md`: the tasks `api:generate`, `api:check`, `api:test`; `tools/apidoc/` and `site/api-data/` in Layout;
   the generated-data rule (never edit `site/api-data/` by hand; regenerate); the docs site section. Update
   `scripts/tests/test_agents_md.py` and `scripts/tests/test_task_surface.py`.
7. `gates:prove`: two cases, a hand edit in `site/api-data/` caught by `api:check`, and a `<script>` in a fragment
   caught by `docs:build`. Owns `scripts/gate_proof.py`.
8. The docs plan keeps its 27 rows; record the API pages as generated, outside the inventory.
9. Run `ocx exec -- task verify`.

## Build record

What was built, and where it differs from the plan above. The lane reports are the source of the first four groups.

**Step 0.** The fixture holds `fxsupport/Nullable.java` beside package `fx`, because a documented annotation type fails the doclet. The golden
files were made by the prototype doclet and checked field by field. The loader gained `moduleUrl`, `packageUrl`, `twinOf`, `API_ROOT`, `BASE` and
`checkFragment`; `twinUrl` drops the member part; `frag` unwraps an `a` with no target. Section 3.8 to 3.10 of the design hold the details the
contract left open.

**Lane A.** A sealed type is written with the modifier `sealed` and its permitted subtypes in `subtypes`, not refused: the generated `JsonValue` is
sealed. The member level is the Javadoc default (protected), which gives the same output as public on these sources. The convention plugin
clears `compilerArgs`, switches Error Prone off and sets `--release 25` for `compileApiDoclet`, with no `-Werror` literal; it is 45 lines, not 30.
A link to a member of a type that is not documented degrades to plain `<code>`. The `tags` items use the keys `name` and `text`.

**Lane B.** `site/api/pages.mjs` holds the page model, so tests reach it without Astro. The API sidebar group sits beside Reference, not inside
it, because `docs_inventory.py` reads every quoted word of a literal `items` array as a slug. The landing page was not a sidebar link. No theme
component is used, so the pages ship no script of their own. `check-api` tests run on a synthetic `dist`. The data directory is committed and
required: a missing one fails `gen`, the build and Lighthouse.

**Lane C.** The catch-all Lighthouse entry excludes `api/` by a negative lookahead built from `BASE`, not the literal path, so the guide page
`reference/api/` stays a guide. The API entry is the last matrix entry. The sample and `LH_API=all` live in `lighthouse.budgets.mjs`
(`apiPages`). A module or package twin with no comment gets a count as its summary.

**Step I, deviations of this step.**

- The sidebar group has two links, the module pages, not nine. With the seven package pages in it, six guides (`provide-ocx`, `tools`,
  `plugin-cache`, `stream-and-cancel`, `reference/library`, `reference/plugin`) went over the HTML or DOM budget by 3 to 63 bytes or 9 nodes,
  because Starlight prints the sidebar into every page. The packages are reached from the module page and the trail; the landing page from the
  trail. No budget was raised.
- A route middleware, `site/src/api-route.mjs`, sets the breadcrumb of an API page from its path and marks the module entry of the sidebar as
  current on a package or type page. The theme builds the trail from the sidebar group that holds the page, and a type page is in none.
- A type page of more than ten members carries a member overview (labels as links to the anchors). Member headings read `name(ParamType, ...)`,
  so overloads differ in the page, the outline and a search result. A constant has no repeated signature box.
- The doclet writes a link with no label as the standard doclet does: `member(Params)` inside its own type, `Type.member(Params)` for another. The
  fixture gained a cross-type `@see` in `Mode`, and the golden data and `site/api-data` were regenerated.
- A guide links `api:<package>` and `api:<module>` as well as a type: `pageUrl` in `data.mjs`, used by `gen-content.mjs` for the page and the twin.
- The lychee exclusion of `api/` is gone, `docs:javadoc` is removed, `docs:lighthouse` builds through the audit script again, and `docs:clean`
  removes the twins.
- `gates:prove` gained two cases. The one for `docs:build` runs its first step, `pnpm gen`, because the scratch tree has no install and borrows the
  `node_modules` of the real one; the load fails on the planted `<script>` before Astro starts.
- `AGENTS.md` and the repository rule `agentic/rules/java-library.md` state the doclet, the generated data and the budget-free API pages.

## Owner review

`.github/CODEOWNERS` routes these to the owner:

- `build-logic/src/main/kotlin/ocx.api-data.gradle.kts` (new convention plugin).
- `ocx-sdk/build.gradle.kts` and `ocx-gradle-plugin/build.gradle.kts` (one plugin line each, one option line).
- `taskfile.yml`, `taskfiles/api.taskfile.yml` and `taskfiles/docs.taskfile.yml`.

Also for the owner's eye, though not in CODEOWNERS:

- `site/lighthouse.budgets.mjs`: budgets off for `api/`, against the theme guidance, on the owner's rule.
- `tools/apidoc/`: a new top-level directory with about 450 lines of Java the repository owns.

## Done when

- `task verify` is green, with `api:check` and `api:test` in `ci:lint`.
- The site serves 502 API pages with the theme chrome, search and both colour schemes, and the guides still pass
  every budget.
- The docs and deploy workflows are unchanged and `ci:docs` installs no JDK.

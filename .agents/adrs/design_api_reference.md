# Design: The API reference inside the docs site

- **Date:** 2026-12-18
- **Status:** Accepted and built (plan [plan_api_reference.md](../plans/plan_api_reference.md))
- **Related:** [plan_api_reference.md](../plans/plan_api_reference.md) (the build plan),
  [design_gradle_plugin.md](design_gradle_plugin.md) (the plugin whose API this renders),
  [adr_0001_generated_java_layer.md](adr_0001_generated_java_layer.md) (the generated tree, rule SDK-GEN-01)

This is the working specification for the API reference of `sh.ocx:ocx-sdk` and of the plugin `sh.ocx`, rendered as
pages of the Starlight site under `/integrations/java/api/`. Anchors `A-xx` name the decisions. Snippets are shape
sketches, not implementation.

Contents: [1 Context](#1-context) · [2 Decision](#2-decision) · [3 Data contract](#3-data-contract) (byte form: [3.8](#38-byte-form-and-the-details-left-open), loader: [3.9](#39-the-loader), fixture: [3.10](#310-the-fixture-and-its-golden-data)) ·
[4 Page model and URLs](#4-page-model-and-urls) · [5 Links from guides](#5-links-from-guides) ·
[6 Gates](#6-gates) · [7 Where the data is produced](#7-where-the-data-is-produced) ·
[8 Security rule for doc comments](#8-security-rule-for-doc-comments) · [9 Options rejected](#9-options-rejected) ·
[10 Risks and exits](#10-risks-and-exits) · [11 Evidence](#11-evidence)

## 1 Context

The site has 27 hand-written pages. `docs/reference/library.md` and `docs/reference/plugin.md` describe the API in
prose and point to the Javadoc jar for single items. The owner read the published site and asked for an integrated
API reference, in the way the Python SDK uses `starlight-pydocs`. The pages must carry the theme chrome, the
sidebar, site search, light and dark, and the code and type styling of the guides. Stock Javadoc HTML beside the
site is not wanted. Page budgets do not apply to generated API pages.

No Starlight plugin exists for Java. These facts bind the design:

- The docs job of CI and the deploy job run `task ci:docs` with the tool groups `default` and `docs` only. Both
  workflow files are template-owned. Neither group holds a JDK.
- The plugin module compiles against the Gradle API. Only Gradle can supply that classpath.
- The deploy job holds the storage key of the site. Whatever runs in `ci:docs` runs next to that secret.
- `ocx-sdk/src/generated/java` is never edited by hand (SDK-GEN-01).
- The published modules take no runtime dependency (SDK-IDIOM-01). Every Gradle dependency needs lockfile and
  verification-metadata entries. `build-logic/`, the build files, `taskfile.yml` and `taskfiles/` are owner-reviewed
  (`.github/CODEOWNERS`).
- `ci:lint` already runs Gradle on Temurin 25, and `sdkgen:check` already guards a committed generated tree by
  regenerate-and-diff.

The API today: library, 6 exported packages, 475 types (67 nested), 4,385 members. Plugin, 1 public package
`sh.ocx.gradle`, 17 types, 108 members. The package `sh.ocx.gradle.internal` is not API.

## 2 Decision

| # | Decision |
|---|---|
| A-01 | A doclet of our own, built only on `jdk.javadoc.doclet` and the `javax.lang.model` and `com.sun.source` APIs, runs under the javadoc tool of each module and writes the public API as JSON. It has no third-party dependency. |
| A-02 | The JSON is committed under `site/api-data/`, one file per type plus one `index.json` per module. A gate in `ci:lint`, `api:check`, regenerates it and fails on any difference, as `sdkgen:check` does for the generated tree. |
| A-03 | The site renders the data with its own Astro routes wrapped in Starlight's `StarlightPage`. The site build reads only `site/api-data/`. It needs no JDK and no Gradle, so `ci:docs` and both template-owned workflows stay as they are. |
| A-04 | One page per type, nested types included, plus one page per package, one per module and one landing page. |
| A-05 | Lighthouse budgets (HTML, script, total weight, DOM) are off for every page under `api/`. The four categories stay at 1 on a sample chosen by rule. A structural check covers every API page. |
| A-06 | Doc comments reach the page only as allow-listed HTML fragments. The doclet sanitizes; the site checks again before it renders. |
| A-07 | Guides link to the API with `api:<qualified name>[#<member id>]`. `gen-content.mjs` rewrites the link and fails on an unknown target. |
| A-08 | The stock Javadoc stays what it is today: the doclint gate under `-Werror` and the javadoc jar on Maven Central. Its HTML is never copied into the site. The `docs:javadoc` copy task of the site lane is removed. |

The doclet takes from javac what is public, how a signature reads, which method a method overrides and where a
`{@link}` points. Our own code only serializes, sanitizes and names anchors. The site gets full control of markup,
so the pages use the theme's tokens and stay small.

The idea of a token-only stylesheet for signature boxes and tag lists is taken from the converter prototype (option
R-2). Its screenshots show that this shape fits the theme in light and dark.

## 3 Data contract

### 3.1 Files

```text
site/api-data/
  library/
    index.json                                   the module: packages and their type ids
    sh.ocx.sdk.Ocx.json                          one file per type, named by its canonical name
    sh.ocx.sdk.provision.OcxProvisionException.Kind.json
    ...
  plugin/
    index.json
    sh.ocx.gradle.OcxExec.json
    ...
```

The module directory names are the URL segments `library` and `plugin`. The doclet writes every file in the byte
form of [section 3.8](#38-byte-form-and-the-details-left-open): the same bytes on every run over the same sources.

An absent optional field and an empty list are both left out. The site reads an absent list as empty.

The schema lives in `site/api/schema.mjs`, written with `astro/zod` (Astro's own export, no new dependency). The site
refuses a file whose `schema` is not `1` and a file that does not parse against the schema.

### 3.2 Module index

| Field | Type | Meaning |
|---|---|---|
| `schema` | integer | Always `1`. A change of meaning raises it. |
| `module` | string | `library` or `plugin`; the fixture uses `fixture`. Lower case letters, digits and `-`, starting with a letter. Equals the directory name. |
| `packages` | list | One entry per documented package, sorted by name. |
| `packages[].name` | string | The package name, for example `sh.ocx.sdk.retry`. |
| `packages[].doc` | Doc, optional | The comment of `package-info.java`. |
| `packages[].types` | list of string | The canonical names of every type of the package, nested types included, sorted. |

### 3.3 Type file

| Field | Type | Meaning |
|---|---|---|
| `schema` | integer | Always `1`. |
| `module` | string | The module directory. |
| `package` | string | The package name. |
| `id` | string | The canonical name, `sh.ocx.sdk.retry.RetryPolicy`. It is the file name and the key of every link. |
| `name` | string | The simple name with its enclosing types, `OcxProvisionException.Kind`. It is the URL segment. |
| `kind` | enum | `CLASS`, `INTERFACE`, `ENUM` or `RECORD`. Any other kind fails the doclet run. |
| `modifiers` | list of string | Java modifiers in the order of `javax.lang.model.element.Modifier` (javac gives no source order), for example `public`, `final`, `abstract`, `static`. Only Java modifiers: a deprecated element is marked by `doc.deprecated`. |
| `typeParams` | list of TypeParam, optional | Type parameters. |
| `extends` | list of Tokens, optional | The superclass of a class, or the superinterfaces of an interface. `java.lang.Object`, `Enum` and `Record` are left out. |
| `implements` | list of Tokens, optional | The interfaces of a class, enum or record. |
| `enclosing` | string, optional | The id of the enclosing type of a nested type. |
| `recordComponents` | list of Param, optional | The components of a record. |
| `doc` | Doc, optional | The type comment. |
| `subtypes` | list of string, optional | Ids of documented direct subtypes, sorted. |
| `inherited` | list of Inherited, optional | Methods inherited and not overridden, grouped by declaring type. |
| `nested` | list of string, optional | Ids of documented nested types, in declaration order. |
| `constants` | list of Member, optional | Enum constants. |
| `fields` | list of Member, optional | Public and protected fields. |
| `constructors` | list of Member, optional | Public and protected constructors, the implicit one included. |
| `methods` | list of Member, optional | Public and protected methods, record accessors and `values`/`valueOf` included. |

### 3.4 Member, parameter, type parameter, inherited

| Field | Type | Meaning |
|---|---|---|
| `Member.name` | string | The simple name. A constructor has the name `<init>`. |
| `Member.id` | string | The anchor. A field or constant: its name. A method: `name`, then `-T` for each parameter, where `T` is the erased simple type name and an array ends in `Array`. A constructor uses `new` as the name. Examples: `ACTIVATION_FAILED`, `defaults`, `withMaxDelay-Duration`, `new-String`. |
| `Member.modifiers` | list of string | Modifiers in the same order, `default` included for a default method. |
| `Member.typeParams` | list of TypeParam, optional | The method's own type parameters. |
| `Member.returns` | Tokens, optional | Return type of a method. |
| `Member.type` | Tokens, optional | Type of a field or a constant. |
| `Member.params` | list of Param, optional | Parameters in order. |
| `Member.throws` | list of Tokens, optional | The `throws` clause. |
| `Member.doc` | Doc, optional | The comment, or the comment of the overridden method when the member has none. |
| `Param.name` | string | Parameter or record component name. |
| `Param.type` | Tokens | Its type. |
| `Param.varargs` | boolean, optional | `true` on a last `...` parameter. |
| `TypeParam.name` | string | `T`. |
| `TypeParam.bounds` | list of Tokens, optional | The `extends` bounds. |
| `Inherited.from` | Tokens | The declaring type. |
| `Inherited.names` | list of string | Method names, sorted and unique. |

An `id` is unique inside its type file, across all member groups. The doclet fails the run on a duplicate. The site
gives its section headings ids with the prefix `section-`, so a member never collides with one.

### 3.5 Tokens

A type as it reads in a signature: a flat list. Each item is a plain string, a page reference `{t, r}` or an
external link `{t, u}`.

| Item | Meaning |
|---|---|
| `"<"`, `", "`, `"?"`, `" extends "`, `"int"`, `"@Nullable "` | Text, rendered as is (escaped). |
| `{"t": "RetryPolicy", "r": "sh.ocx.sdk.retry.RetryPolicy"}` | A link to a type page. `r` is a type id, or `id#memberId`. |
| `{"t": "Duration", "u": "https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/time/Duration.html"}` | A link outside the site. |

Rules for links in tokens:

- A type under one of the `--ref-prefix` packages (`sh.ocx.`) gets `r`, also when it is documented by the other
  module. So the plugin's `EnvName` parameter links to the library page. The site fails the build when `r` names no
  page.
- A JDK type gets `u` to the Java 17 docs (the bytecode floor), by its module.
- A Gradle API type gets `u` to `https://docs.gradle.org/<wrapper version>/javadoc/`. The version comes from Gradle
  at run time, so the link never drifts to `current`.
- Any other type is plain text.

### 3.6 Doc

| Field | Type | Meaning |
|---|---|---|
| `summary` | Fragment | The first sentence. |
| `body` | Fragment | The rest of the main description. May be empty. |
| `params` | map of string to Fragment, optional | `@param`. A type parameter key is written `<T>`. |
| `returns` | Fragment, optional | `@return`. |
| `throws` | list of `{type: Tokens, doc: Fragment}`, optional | `@throws` in source order. |
| `see` | list of Fragment, optional | `@see`. |
| `since` | Fragment, optional | `@since`. |
| `deprecated` | Fragment, optional | `@deprecated`. |
| `tags` | list of `{name, text: Fragment}`, optional | Any other block tag, such as `@apiNote`. |

A Fragment is an HTML string under the rule of section 8. A link to a documented element is
`<a data-ref="<id>[#<memberId>]">label</a>`. The site turns `data-ref` into `href`.

The doclet fails the run on `{@inheritDoc}`, `{@snippet}`, `{@value}` and an annotation type. The tree has none today.
Failing loud keeps a silent gap out of the pages. A sealed type is not refused: the generated `JsonValue` is one. It is
written with the modifier `sealed` and its permitted subtypes in `subtypes`.

### 3.7 Example

From the doclet prototype on the real sources, the method `withMaxDelay` of `RetryPolicy` (file
`site/api-data/library/sh.ocx.sdk.retry.RetryPolicy.json`, the member inside `methods`):

```json
{
  "name": "withMaxDelay",
  "id": "withMaxDelay-Duration",
  "modifiers": ["public"],
  "returns": [{"t": "RetryPolicy", "r": "sh.ocx.sdk.retry.RetryPolicy"}],
  "params": [
    {"name": "delay", "type": [{"t": "Duration", "u": "https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/time/Duration.html"}]}
  ],
  "doc": {
    "summary": "Sets the largest wait bound.",
    "body": "",
    "params": {"delay": "the bound"},
    "returns": "a new policy",
    "throws": [
      {"type": [{"t": "IllegalArgumentException", "u": "https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/lang/IllegalArgumentException.html"}],
       "doc": "when the delay is negative"}
    ]
  }
}
```

The head of the same type file:

```json
{
  "schema": 1,
  "module": "library",
  "package": "sh.ocx.sdk.retry",
  "id": "sh.ocx.sdk.retry.RetryPolicy",
  "name": "RetryPolicy",
  "kind": "CLASS",
  "modifiers": ["public", "final"],
  "doc": {
    "summary": "How often, and how long apart, a failed <code>ocx</code> call is retried.",
    "body": "Immutable and thread-safe.\n\n<p>The defaults are the family's shared schedule: 3 attempts in total, a 1 s first wait that doubles up to a 30 s cap,\nfull jitter, no retry of a mutating command, no cancel token, real waiting.</p>"
  },
  "methods": ["..."]
}
```

The sketches above show the shape, not the bytes; the golden files of [section 3.10](#310-the-fixture-and-its-golden-data)
show the bytes. The prototype wrote one file per module without `schema`, `module` and `package` on each type. The per-type layout,
those three fields, `enclosing`, `--ref-prefix` and the pinned Gradle link are the changes of this contract.

### 3.8 Byte form and the details left open

Both lanes read this section as one rule. The golden files follow it, and `site/scripts/api-contract.test.mjs` holds a
reference writer for it: a golden file that differs from the writer's output by one byte fails the test.

**Encoding.** UTF-8 without a byte order mark, LF line ends, one final newline, two spaces per level, no trailing
space. A string escapes `"` and `\` with a backslash, the line feed, carriage return and tab as `\n`, `\r` and `\t`, and any other
character below U+0020 as `\u00xx` with lower case hex. Every other character stays literal, `<`, `>`, `&`, `/`, DEL and
non-ASCII included. There is no `\b` or `\f`.

**Key order** is the order of the tables in sections 3.2 to 3.6, row by row: the index file as `schema`, `module`,
`packages`, with a package as `name`, `doc`, `types`; a type file, a member, a param, a type param, an inherited entry
and a doc in the order of their tables; a `throws` item as `type`, `doc`; a `tags` item as `name`, `text`; a token as
`t`, then `r` or `u`. The keys of `doc.params` keep the order of the `@param` tags in the comment; the key of a type
parameter reads `<T>`.

**Layout.** An object is written with one key per line: `"key": value`, one space after the colon, the closing brace on
its own line. Two forms are written on one line:

- A token object: `{"t": "Duration", "u": "https://..."}` (one space after each colon and comma).
- An array whose every element is a string, a number, a boolean or a token object, when it holds a token object, or
  when its one-line text is at most 80 characters (UTF-16 code units, brackets included). The one-line text is `[`,
  the elements joined by `, `, `]`. So a Tokens list is always one line, and a long list of ids is one id per line.

Every other array has one element per line. An empty array and an empty object are never written (section 3.1), so the
rule needs no case for them. A list of Tokens is an array of arrays: it is written one Tokens per line.

**Order of content.**

| What | Order |
|---|---|
| Files of a data directory | One directory per module; inside it `index.json` and one `<id>.json` per type. Nothing else. |
| `index.json` packages | By package name, then `types` by canonical name. |
| Sorting | Code unit order of the string (Java `String.compareTo`, the JavaScript default sort), not locale order. `fx.Hostile` sorts before `fx.Hostile.Inner`, and a capital letter before a lower case one. |
| `subtypes`, `inherited[].names` | Sorted as above. |
| `inherited` | By the canonical name of the declaring type. |
| `nested` | Declaration order. |
| Members of a group | Declaration order as `getEnclosedElements` gives it, which for a record puts the implicit members after the explicit ones in javac's own order. Nothing is re-sorted. |
| Overridden methods and the inherited-doc rule | A method with no comment takes the comment of the method it overrides or implements; an override with its own comment keeps it. |

**Details the doclet takes from javac as it comes.** The implicit members of a record (`toString`, `hashCode`, `equals`
and the accessors), of an enum (`values`, `valueOf`) and the implicit constructor are members like any other, with the
modifiers and parameter names javac gives them. The golden data is made by the Temurin 25 of `ocx.toml`, so a JDK bump
that changes `java.lang.Enum` or `java.lang.Throwable` regenerates the `inherited` lists and nothing else.

**Fragments.**

- A Fragment is written as the doclet's walk of the comment gives it, with the tags of the allow-list in section 8. A
  `<p>` is closed before the next block element and at the end. A list item the comment leaves open stays open
  (`<ul><li>a<li>b</ul>`); the HTML parser closes it, so the site does not check for balance.
- Text between tags escapes `&`, `<`, `>` and `"` as `&amp;`, `&lt;`, `&gt;` and `&quot;`. A raw `>` or a loose `&` in a
  fragment is an error. An entity of the comment (`&copy;`) stays as written.
- An attribute is written with double quotes. An `a` whose `href` was refused stays an `a` without attributes; the
  site unwraps it when it renders (`frag`).
- A dropped element leaves its surrounding whitespace behind, so two spaces can meet where a `script` or an `img` stood.
- A `{@link}` to a documented element is `<code><a data-ref="id">label</a></code>`, `{@linkplain}` has no `code`. A link
  with no label of its own reads as the standard doclet writes it: a type by its name, a member of the comment's own
  type as `member(Params)` and a member of another type as `Type.member(Params)`, the parameters as written. A
  `{@link}` to an element with no page is `<code>label</code>`, and a JDK or Gradle element is an `a` with an `href`.

**Not carried.** The prototype fields `value` (a constant's value) and the `deprecated` pseudo modifier are dropped. A
block tag the standard tag set does not know becomes a `tags` item `{name, text}`; the golden data holds none, because
the fixture run declares no `-tag` option, and the contract test covers the field with a synthetic file.

### 3.9 The loader

`site/api/data.mjs` is the only reader of the data. It resolves the directory from `API_DATA_DIR`, then `api-data`,
against `process.cwd()`, which is `site/` for every site command. It never uses `import.meta.url`, which breaks in
Astro's prerender bundle. The directory holds one subdirectory per module. It is committed and required: a missing
directory fails the content generator, the build and the Lighthouse run, and no page degrades to an empty state.

`loadData(dir?)` returns `{ dir, modules, types, members }` and throws one line, `<file>: <what>`, on the first problem:

- a file with `schema` other than `1`, a JSON syntax error, a key the schema does not know (every object is strict), a
  `kind` outside the four;
- a module, package or id that differs from its directory, the index or its file name; a type file the index does not
  list, or a listed one that is missing; a nested type with no `enclosing`, or an `enclosing` on a top-level type;
- a member id used twice in one type;
- a fragment with an element, an attribute, a value or a character the allow-list of section 8 does not allow;
- a `r`, a `data-ref`, a `subtypes`, `nested` or `enclosing` entry that names no type or no member, in any module of
  the directory.

Exports besides `loadData`: `BASE` (`/integrations/java/`, pinned equal to `astro.config.mjs` and `gen-content.mjs` by
a test), `API_ROOT`, `typeUrl(id)`, `refUrl(ref)`, `twinUrl(ref)`, `twinOf(pageUrl)`, `moduleUrl(module)`,
`packageUrl(module, package)`, `frag(html)`, `plain(html)` and `checkFragment(html, where)`. Each takes the loaded data
as an optional last argument and defaults to `loadData()`.

| Call | Result for the fixture |
|---|---|
| `typeUrl('fx.Hostile.Inner')` | `/integrations/java/api/fixture/fx/Hostile.Inner/` |
| `refUrl('fx.Hostile#pick-List-ComparableArray')` | `/integrations/java/api/fixture/fx/Hostile/#pick-List-ComparableArray` |
| `twinUrl('fx.Hostile#pick-List-ComparableArray')` | `/integrations/java/api/fixture/fx/Hostile.md` (the member is checked and dropped) |
| `twinOf(API_ROOT)` | `/integrations/java/api.md`: a page URL loses its trailing slash and gains `.md` |

`frag(html)` checks the fragment again, then turns each `data-ref` into the `href` of `refUrl`, adds `rel="external"`
to an `http(s)` or `mailto` link, leaves a `#` link as it is and unwraps an `a` with no target, so that every `a` of a
page has an `href`. `plain(html)` strips the tags, decodes `&amp; &lt; &gt; &quot; &apos;` and numeric references, and
collapses whitespace; Astro escapes the result.

### 3.10 The fixture and its golden data

`tools/apidoc/fixture/src` holds the sources of package `fx` and, beside it, `fxsupport/Nullable.java`, a type-use
annotation. The annotation lives outside the documented package on purpose: a documented annotation type fails the
doclet run (section 3.6), and a signature still has to carry `@Nullable`. A run documents the package `fx` with
`-sourcepath tools/apidoc/fixture/src`. `tools/apidoc/fixture/golden/fixture/` is the expected output, module label
`fixture`, so `API_DATA_DIR=../tools/apidoc/fixture/golden` loads it from `site/`.

| Type | What it covers |
|---|---|
| `Hostile` | The hostile comment (script, `onclick`, `javascript:` href, `img onerror`, `&amp;` in a query), type parameters with bounds, `implements`, a nested type, a generic method with wildcards and varargs, `see`, a parameter type that is a JDK type in an array and a map, `{@link}` to a missing element. |
| `Hostile.Inner` | A nested type: `enclosing`. |
| `Shape` | An interface, a default method, `subtypes`. |
| `Circle` | A record: `recordComponents`, a `@Nullable` type-use annotation, implicit members, a method with no comment that takes the comment of `Shape.area`, `inherited` from a documented interface. |
| `Mode` | An enum: `constants`, the implicit `values` and `valueOf`, `inherited` from `java.lang.Enum`. |
| `Box` | A field, an overload pair (`add-int`, `add-long`), a `throws` clause, `@Nullable` on a return type and a parameter, `since` and `deprecated`. |
| `BoxException` | A subclass of a JDK exception: `extends`, `inherited` from `java.lang.Throwable`. |
| package `fx` | A `package-info.java` comment: `packages[].doc`. |

The doclet's failure cases (`{@inheritDoc}`, a duplicate member id) are not in this tree, because a failing run writes
no data. The doclet lane keeps them in their own sources.

## 4 Page model and URLs

| Page | URL under `/integrations/java/` | Count |
|---|---|---|
| Landing | `api/` | 1 |
| Module index | `api/library/`, `api/plugin/` | 2 |
| Package | `api/library/sh.ocx.sdk.retry/` | 7 |
| Type | `api/library/sh.ocx.sdk.retry/RetryPolicy/` | 492 |
| Nested type | `api/library/sh.ocx.sdk.provision/OcxProvisionException.Kind/` | (in the 492) |
| Member | `api/library/sh.ocx.sdk.retry/RetryPolicy/#withMaxDelay-Duration` | fragment |

One function in `site/api/data.mjs` maps an id to a URL. The routes, `gen-content.mjs` and the checker all call it,
so they cannot disagree.

A type page holds, in order:

1. The kicker line: kind and a link to the package page, for example "Class in `sh.ocx.sdk.retry`".
2. The declaration as a signature box: modifiers, name, type parameters, `extends`, `implements`.
3. The summary and the body.
4. Subtypes, nested types and record components.
5. A member overview when the sections hold more than ten members: the member labels as links to their anchors, one
   line per group. A group rendered as a table is its own overview and is left out.
6. The groups Constants, Fields, Constructors and Methods, each an `h2`. A member is an `h3` with its `id` and the label
   `name(ParamType, ...)`, so two overloads read differently in the page and in a search result. Below it come a
   signature box (not for a constant, which is its name), its doc and a list of parameters, return and throws.
7. A group with more than 20 constants or fields renders as a table of name and summary, one row per member, with
   the row carrying the `id`. `ErrorDetail` (586 fields) is the case today.
8. Inherited methods, as one line of names per declaring type.

The table of contents lists only the `h2` groups, through the `headings` prop of `StarlightPage`.

The package page lists its types in a table of name, kind and summary. The module index lists its packages. The
landing page lists the two modules.

The breadcrumb of an API page leads through the landing page, the module and the package, as a guide's leads through its
section. The theme builds a trail from the sidebar group that holds the page, which a type page has none, so a route
middleware (`site/src/api-route.mjs`) sets it from the path. The same middleware marks the module entry of the sidebar as
current on a package or type page.

Sidebar: one group "API" with the two module indexes, two links. A first form with the two module indexes and the seven
package pages, nine links, pushed six guide pages over the HTML or DOM budget, because Starlight prints the sidebar into
every page. Types and packages are never in the sidebar, and the landing page is reached from the trail. The group is built
from the data by `apiSidebar()` and written as `items: apiSidebar()`. `docs_inventory.py` reads only literal
`items: [...]` arrays, so the inventory stays 27 pages. A literal link object inside such an array would be read,
label and link both; a test pins this.

Readers reach a type from the package page, the kicker line, a link in a guide or a signature, and search.

## 5 Links from guides

A guide writes `` [`RetryPolicy`](api:sh.ocx.sdk.retry.RetryPolicy) ``,
`` [`withMaxDelay`](api:sh.ocx.sdk.retry.RetryPolicy#withMaxDelay-Duration) ``, a package as `api:sh.ocx.sdk.retry` or a
module as `api:library`.

- `gen-content.mjs` rewrites it to the relative site URL in the page and to the twin URL in the Markdown twin.
- An unknown type id or member id fails `gen-content.mjs`, and so `docs:build`.
- `links_raw.py` treats any `scheme:` target as external (`EXTERNAL_RE`), so `docs:check` accepts it. Checked by
  reading the regex.
- On GitHub's own rendering of `docs/` the link is dead. That view is not the published site.

## 6 Gates

| Gate | Treatment of the API pages |
|---|---|
| `docs:inventory` | Unchanged. API pages are not in `docs/`, not in the plan table and not in a literal `items` array. |
| `docs:links` | Unchanged. lychee offline with fragments checks every API page, every member anchor and every cross-page link. External JDK and Gradle links are skipped offline. |
| `docs:lighthouse` | A matrix entry for `^.*/integrations/java/api/` asserts the four categories at `minScore 1` and no budget. The catch-all entry excludes `api/`. `pages()` keeps every guide page and adds an API sample by rule (below). |
| `check-api` (new, in `pnpm check`) | Over every built API page: each data type has exactly one page and each API page has a data type; one `h1`; unique ids; no `data-ref` left; every `a` has an `href`. |
| `ocx-site check` | Unchanged. The pages sit under the claim path. |
| Markdown twin | `gen-content.mjs` writes a twin per API page under `site/public/api/...`: signatures as `java` fences, doc text as Markdown, links to other twins. |
| `llms.txt` | One section "API" with the landing, the two module and the seven package twins, ten lines. Not one line per type: the package twin lists its types. |
| Search | Pagefind indexes API pages through `data-pagefind-body`. Each member `h3` is a sub-result. The index grows from about 820 KB to about 3.1 MB, loaded in fragments per query. |
| `docs:sources` | `pnpm --dir site test` runs the new node tests. |
| `api:check` (new, in `ci:lint`) | Freshness, section 7. |
| `api:test` (new, in `ci:lint`) | The doclet against its fixture and golden files. |

The Lighthouse sample, chosen from the data so a new kind or a new largest page enters by itself:

- the landing, both module indexes and all seven package pages;
- every plugin type page (17);
- the three library type pages with the largest built HTML;
- one library page per kind (`CLASS`, `INTERFACE`, `ENUM`, `RECORD`), one nested type and one exception;
- every 50th library type page in sorted order.

That is about 45 pages, a few minutes on three lanes. `LH_API=all` audits every API page for a manual run.

Budgets off follows the owner's rule. It contradicts the theme guidance to split a long generated page and never
raise a cap. The comment beside the matrix entry says so and names the rule. The Python site splits its reference to
pass the budgets; this site does not.

## 7 Where the data is produced

Gradle produces the data; the site only reads it.

1. A developer changes a comment or a signature.
2. `ocx exec -- task api:generate` runs `gradle_run.py :ocx-sdk:apiData :ocx-gradle-plugin:apiData` and replaces
   `site/api-data/` with the output.
3. The developer commits the code and the data together.
4. `api:check` in `ci:lint` runs the same tasks into a temporary directory and fails on any difference, naming the
   first differing files and the command that fixes them.
5. `docs:build` reads `site/api-data/`. No JDK, no Gradle.

The Gradle side is one convention plugin, `build-logic/src/main/kotlin/ocx.api-data.gradle.kts` (about 30 lines):

- `compileApiDoclet`: a `JavaCompile` of `tools/apidoc/` with `--release 25` and no classpath.
- `apiData`: a `Javadoc` task over the main source set, with the doclet, member level public, the options
  `--module-label`, `--ref-prefix sh.ocx.`, `--link org.gradle=<pinned URL>` and, in the plugin, `--exclude-package
  sh.ocx.gradle.internal`.

Scope rule inside the doclet: when the run documents a module, only its unqualified exports count. Otherwise every
included package counts, minus `--exclude-package`. Excluding the internal source files instead breaks symbol
resolution; the prototype tried it.

No new Gradle dependency, so no lockfile or verification-metadata change. The doclet adds no `-Werror` flag, so
`scripts:structure` keeps its one `-Werror` home.

The existing `javadoc` task with doclint under `-Werror` stays the lint of every comment, the generated ones
included. The doclet adds no doclint of its own.

## 8 Security rule for doc comments

Doc comments are rendered with `set:html`. They are trusted source, but the generated ones come from another
repository and the data is a committed file that a hand can edit. The rule:

1. The doclet walks the comment as a `DocTree`, never as text. Text is escaped.
2. Only these elements survive: `p br ul ol li dl dt dd code pre em strong b i sup sub table thead tbody tr th td
   caption blockquote hr a kbd var samp`. Any other element is dropped and its text kept.
3. `script style iframe object template` are dropped with their content. `img` is dropped.
4. Every attribute is dropped, except `a href` matching `^(https?://|mailto:|#)[^\s"'<>]*$`, `a data-ref` written by
   the doclet itself, and `colspan` and `rowspan` of `td` and `th` with digits only.
5. An entity passes only as `&[A-Za-z0-9#]+;`.
6. The site checks every fragment again when it loads the data, with the same allow-list. A fragment with another
   element, another attribute or a `javascript:` URL fails the build. This catches a hand edit even before
   `api:check` runs.
7. Titles and meta descriptions take plain text: tags stripped, the five XML entities decoded, then escaped by Astro.
8. External links carry `rel="external"` and no `target`.

The prototype's hostile fixture holds a script element, `onclick`, `onmouseover`, a `javascript:` href, an `img` with
`onerror` and an `&amp;` in a query string. Only the safe link, `<b>`, `<code>` and escaped text came out.

## 9 Options rejected

| # | Option | Why not |
|---|---|---|
| R-1 | Stock Javadoc HTML copied to `site/dist/api` (the site lane's `docs:javadoc`) | The owner rejected it: no theme chrome, no sidebar, no site search. |
| R-2 | Convert the standard doclet's HTML into Starlight pages at build time (parse5) | Couples to the HTML classes of the standard doclet, which moved between JDK 17 and 25. The site build needs Gradle and a JDK in the docs and deploy jobs, so Gradle runs next to the deploy secret; the fallback commits about 9 MB of HTML. Its pages are twice as heavy: `ErrorDetail` 5,141 DOM elements and performance 0.98 to 1 against 2,645 and 1 with the doclet data. The twin must parse HTML again. |
| R-3 | Parse the sources with tree-sitter in the site build | Re-implements javac: name resolution, visibility, implicit members, override matching. It cannot list members inherited from the JDK or Gradle. Its own correctness gate, a `javap` census, needs a JDK in `ci:lint` anyway. Adds a WASM grammar and an install script to the site. |
| R-4 | Run the doclet in the site build, with a JDK added to the `docs` group | The plugin's classpath, the Gradle API, comes only from Gradle. So Gradle would run in the docs and deploy jobs, as in R-2. |
| R-5 | Dokka | Renders Java in Kotlin terms (`open fun`, `Int`, "Companion functions"). Has no JSON output. About 35 jars of verification metadata. |
| R-6 | Published Markdown or JSON doclets | Marklet uses the removed `com.sun.javadoc` API. Others are dead, Clojure, GPL-3.0, or a one-maintainer 0.2.0 with unlinked types and signature-slug anchors (DocletMD). |
| R-7 | Split API pages until they pass the budgets, as the Python site does | The owner's rule turns budgets off for generated API pages. The measured categories are 1 without a split. |

## 10 Risks and exits

| Risk | Mitigation | Exit |
|---|---|---|
| We own about 450 lines of doclet code against the `DocTree` and `javax.lang.model` APIs. | Split into four files. A fixture tree with golden JSON is its test. Unsupported constructs fail loud. | The site reads only the schema. Any extractor that writes schema 1 replaces the doclet without a site change. |
| The doclet sits outside Error Prone, NullAway and Spotless. | The golden test and the `api:check` determinism cover its behaviour. | Move it into a build-logic source set if it grows. |
| Data churn: a generator update can touch hundreds of type files. | One file per type keeps a diff local. One command regenerates. | None needed. |
| A contributor forgets `api:generate`. | `api:check` fails `ci:lint` and names the command. | None needed. |
| A rare layout escapes the Lighthouse sample. | `check-api` covers every page structurally; the sample takes every kind. | `LH_API=all`. |
| `ErrorDetail` or `Ocx` grows past what performance 1 allows. | Measured today at 1 with 2,645 and 2,115 DOM elements. | Move the constants table to its own page; that is a page-model change, not a gate change. |
| Search results rank signature text like prose. | Member sub-results deep-link. | `data-pagefind-weight` lower on API bodies, or `data-pagefind-ignore` on the inherited and constants blocks. |
| A guide's `api:` link is dead on GitHub's view of `docs/`. | The published site is the reading surface. | None needed. |
| Styling of the new components is not reviewed yet. | Theme tokens only (`--ocx-*`, `--sl-*`); the four categories measured at 1 on the unstyled prototype; lane B takes light and dark screenshots of five pages for review. | Restyle; the data does not change. |
| A type page has no sidebar entry of its own. | The route middleware marks the module entry current, and the trail names the package. | None needed. |
| External links (JDK 17 docs, Gradle docs) are not checked offline. | Both are pinned to a version, not `current`. | A manual online lychee run. |

## 11 Evidence

All from prototypes in a scratch copy; no repository was edited.

- The doclet ran on the real `ocx-sdk` sources in about 3 s and on the plugin with the Gradle API classpath. Output:
  6 library packages, 475 types; 1 plugin package, 17 types; byte-identical on a rerun.
- The site prototype built 521 pages (29 existing, 492 API) in about 6 s. `ocx-site check` exited 0. lychee offline
  with fragments found no error on an API target. (Reported by the doclet prototype; not rerun.)
- Lighthouse, mobile, the repository's own `scripts/lighthouse.mjs`, on the doclet prototype's unstyled pages
  (rerun for this decision): `Ocx` (2,115 DOM, 18,148 B HTML), `ErrorDetail` (2,645 DOM, 28,408 B HTML) and
  `RetryPolicy` scored 1 in all four categories with total blocking time 0. Only the HTML and DOM budgets failed,
  which A-05 turns off.
- The converter prototype (R-2) on the same pages: `ErrorDetail` at 5,141 DOM scored performance 0.98, 0.99 and 1 over
  three runs; its screenshots show the theme chrome around token-styled signatures in light and dark.
- Read in the repository: `docs_inventory.py` captures every quoted word inside a literal `items: [...]`, so a link
  object there would be counted; `links_raw.py` treats `api:` as external; the plugin's prototype data rendered
  `EnvName` as plain text, which `--ref-prefix` fixes.

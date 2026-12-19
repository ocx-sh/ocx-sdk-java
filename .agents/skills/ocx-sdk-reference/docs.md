# The SDK documentation site

Lessons for the published site of an SDK. They came from an owner review of the Java SDK site and hold for every SDK. Each section is named by its rule ID. The page-level rules of `docs-quality` still apply. These rules add what an SDK site needs on top.

Contents: [SDK-DOC-01](#sdk-doc-01) · [SDK-DOC-02](#sdk-doc-02) · [SDK-DOC-03](#sdk-doc-03) · [SDK-DOC-04](#sdk-doc-04) · [SDK-DOC-05](#sdk-doc-05) · [SDK-DOC-06](#sdk-doc-06) · [SDK-DOC-07](#sdk-doc-07) · [SDK-DOC-08](#sdk-doc-08) · [SDK-DOC-09](#sdk-doc-09) · [SDK-DOC-10](#sdk-doc-10) · [SDK-DOC-11](#sdk-doc-11)

## SDK-DOC-01

Rule: publish the generated API reference (rustdoc, Javadoc, the Python API pages) at a stable URL and link it from the reference page. Render it as pages of the docs site, with the site's theme, sidebar and search. The exception is a language whose readers expect the registry's own host, as Rust readers expect docs.rs. The page budgets of the site do not apply to a generated API page.

A hand-written reference page keeps only what the generator cannot say: coordinates, naming rules, environment behaviour and stability. It never repeats item lists.

Where the site renders the API from generated data, that data is committed and a regenerate-and-diff task guards it, like the generated layer. Markup of a doc comment reaches a page only through an allow-list of elements and attributes. The sidebar links the API by module, never by package or type.

Rationale: a reader who wants one method must not unpack a jar. A hand-written item list drifts from the code. The generator is the only source that cannot. A reference in a foreign layout reads as another product, and the site search does not find it. A generated page is as long as the API, so a weight budget on it only pushes content out.

A doc comment is text a contributor wrote, and a page that copies its markup unfiltered runs whatever the comment holds. Every guide page pays for every sidebar link. Nine API links pushed six guide pages of the Java site over their HTML and DOM budgets.

Verification: a link check that the reference page links a URL on the docs host or on the language's own registry host. That the page lists no items is unverified: reading heuristic. A reviewer looks for a table or list of classes, functions or methods. That the API pages wear the site's theme is unverified: reading heuristic. A reviewer opens one API page and looks for the site's header, sidebar and search.

A generated API page still scores 1 in the four Lighthouse categories. A large set is audited on a sample that the data picks, and a structure check reads every page. A test feeds the allow-list a comment with a script element and expects a failure.

## SDK-DOC-02

Rule: where a page shows one example in several languages or variants, one switch changes every such block on the site and remembers the choice. Every group uses the same sync key and the same labels.

Rationale: a reader picks a language once. A page with one heading per language, or a switch that resets per block, makes the reader pick again on each example.

Verification: a test over the built pages that every variant group carries the same sync key and the same label set. Where no such test exists: unverified: reading heuristic. A reviewer looks for a heading per language or for two different sync keys.

## SDK-DOC-03

Rule: a code fence shows its content from column 0. When a fence is cut from inside a function, the binding check compares after it removes the common indent. It fails on a fence that still carries one.

Rationale: a fence with eight leading spaces looks broken and cannot be pasted. The comparison with the example file must survive the cut, or the page and the tested file drift apart.

Verification: the example binding check of the SDK repository. It strips the common leading whitespace of the file region and compares the result with the fence. It fails when every non-blank line of the fence starts with the same whitespace.

## SDK-DOC-04

Rule: an example that uses a value from a configuration file shows that file beside it, or writes the value in the example. A comment on a line that sets a value describes that value, not its default.

Rationale: a group name or a path with no file behind it cannot be run or understood. A comment that names the default tells the reader nothing about the value they just read.

Verification: unverified: reading heuristic. A reviewer looks for a name in an example that no file on the page declares, and for a comment that starts with "default".

## SDK-DOC-05

Rule: a terminal recording earns its place only when its output is long, changes over time or cannot be a text fence. It starts collapsed. A recording that shows a single line is removed.

Rationale: a recording is heavy and the reader cannot search it. A text fence is lighter and can be copied. A recording of one line costs more than it shows.

Verification: a script that fails on a recording embed outside a collapsed wrapper. Whether the output is worth a recording is unverified: reading heuristic. A reviewer looks for a cast whose output is one or two lines.

## SDK-DOC-06

Rule: the page for a build-system integration (a Gradle plugin, a Bazel rule, a pytest fixture cache) states four things under fixed headings:

- "What enters the cache key": the inputs of a cached step, and how a lock or a digest pin enters the key.
- "Where the tool comes from": the source of the tool bytes, and whether the build cache ever stores them.
- "What a remote cache carries": what a remote cache transports and what stays on the machine.
- "How strict the model is": how the integration behaves next to a sandboxed build.

The page also says that a cache opt-in makes a task eligible and does not force caching.

Rationale: a build engineer decides on trust from these four answers. A page that explains the design but not the cache gives them nothing to decide on. A reader who sees "opt-in" must not assume the task is always cached.

Verification: a grep that the four headings exist on the integration page. The answers themselves are unverified: reading heuristic. A reviewer checks each answer against the integration's code.

## SDK-DOC-07

Rule: the integration page says where the integration looks for the project file. It says that the integration does not walk up the directory tree when the file is absent. It says how a build points the integration at another file.

Rationale: a tool that finds no project file and then reads a parent's file changes behaviour with the checkout location. A reader needs the lookup rule to predict which file applies.

Verification: unverified: reading heuristic. A reviewer reads the lookup in the integration's code and compares it with the three statements. A test that runs the integration in a subdirectory of a project proves the no-walk claim.

## SDK-DOC-08

Rule: the docs give one complete view of what the installer and the setup step evaluate. Every knob of the shared installer knob list has a row, whatever its class: a download option, a session variable or a knob without effect. Every argument of the setup commands has a row too. Each row names the route in the SDK: the option, the session variable, the command argument, or none. A check fails when a table and its source differ.

The how-to page may keep a short table of the download options. A knob that is no download option still has its row in the complete view. The managed configuration is one, and the how-to links its row.

Rationale: a reader cannot use an option the page does not name. A table written by hand drifts when the installer adds a knob. A check that reads only the download options lets the managed configuration fall off the page, and a reader then takes it for unsupported. The vendored list is the copy the SDK already checks against `www-setup`.

Verification: a test or script that reads each table and its source. The sources are the vendored knob list, by class, and the setters of the provision options and of the setup command arguments. It fails on any name that is in one and not in the other, and on a knob in the table of another class. Where the SDK does not implement an option yet, the table says so in that row.

## SDK-DOC-09

Rule: tests that run on three operating systems compare real paths and fold line ends. They never use a shell script as a stand-in for a binary on Windows.

Rationale: a temporary directory is often a link on macOS and a short name on Windows. A text compare breaks on a carriage return. A shell script is not an executable on Windows.

Verification: the matrix run on all three systems. Whether a test avoids these three traps is unverified: reading heuristic.

## SDK-DOC-10

Rule: every task of the docs gate that imports from the site's dependency tree depends on the site install. A check that plants a violation in a scratch tree links the installed dependencies into it. It reports a missing install as an error, never as a catch.

Rationale: a site test that imports the site generator passes on a developer machine, where an earlier task installed the tree. On a clean runner it fails. A planted violation that dies on a failed import looks caught, so the check proves nothing.

Verification: run the docs source task in a copy of the repository that has no installed tree, and expect a pass. A test over the task files fails when such a task does not name the install as a dependency.

## SDK-DOC-11

Rule: keep the HTML of every guide page at least 200 bytes under the site's budget. When a page comes closer, tighten its prose or move a paragraph to the page that owns the topic. A page at the budget is fixed in its text, never by a raised budget.

Rationale: Lighthouse measures the transferred document, and the number moves by about 150 bytes between two runs of the same page. A page that passes by ten bytes fails on the next build or on the CI runner. The Java site failed its gate by one byte.

Verification: after a build, rank the guide pages by compressed size and compare the largest with the budget. Where no script does that: unverified: reading heuristic. A reviewer reads the Lighthouse report for a page within 200 bytes of the budget.

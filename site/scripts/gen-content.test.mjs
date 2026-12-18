// Covers C-403: each transform of the content generator, run over fixture pages in a temporary directory.
import assert from 'node:assert/strict';
import { cpSync, existsSync, mkdtempSync, readFileSync, readdirSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { mkdirSync, writeFileSync } from 'node:fs';
import { dirname } from 'node:path';
import { loadData } from '../api/data.mjs';
import { generate } from './gen-content.mjs';

const fixtures = fileURLToPath(new URL('./fixtures/docs/', import.meta.url));
const golden = fileURLToPath(new URL('../../tools/apidoc/fixture/golden/', import.meta.url));
const data = loadData(golden);

function run(mutate) {
  const root = mkdtempSync(join(tmpdir(), 'gen-content-'));
  const docs = join(root, 'docs');
  cpSync(fixtures, docs, { recursive: true });
  if (mutate) mutate(docs);
  const out = join(root, 'out');
  const pub = join(root, 'public');
  const pages = generate({ docs, out, pub, data });
  const read = (base, rel) => readFileSync(join(base, rel), 'utf8');
  return { out, pub, pages, site: (rel) => read(out, rel), twin: (rel) => read(pub, rel) };
}

test('fixtures are not empty', () => {
  assert.ok(readdirSync(fixtures).length >= 3);
});

test('C-403 declaration comments go, both forms', () => {
  const g = run();
  for (const rel of ['index.md', 'library/page.md', 'start/library.mdx']) {
    assert.ok(!/doc_(type|tier)/.test(g.site(rel)), rel);
  }
});

test('C-403 the key line and the doc-begin and doc-end markers leave the fences only', () => {
  const g = run();
  const mdx = g.site('start/library.mdx');
  assert.ok(!mdx.includes('// doc: start-library-java') && !mdx.includes('doc-begin') && !mdx.includes('doc-end'));
  assert.ok(mdx.includes('System.out.println("ocx");'));
  const md = g.site('library/page.md');
  assert.ok(!md.includes('// doc: page-kotlin'));
  assert.ok(md.includes('`// doc: inline-not-a-fence`'), 'prose is untouched');
});

test('C-403 no output file keeps a key line or a declaration', () => {
  const g = run();
  const files = [...readdirSync(g.out, { recursive: true }), ...readdirSync(g.pub, { recursive: true })].filter((f) => /\.mdx?$/.test(f));
  assert.ok(files.length >= 8);
  for (const f of files) {
    const text = existsSync(join(g.out, f)) ? g.site(f) : g.twin(f);
    assert.ok(!/^\s*\/\/ doc: /m.test(text) && !/doc_(type|tier)/.test(text), f);
  }
});

test('C-403 the title comes from the H1 without ticks and without the id', () => {
  const g = run();
  assert.match(g.site('start/library.mdx'), /^---\ntitle: "Run the quickstart"\n---/);
  assert.match(g.site('reference/library.md'), /^---\ntitle: "Reference names"\n---/);
  assert.ok(!g.site('index.md').includes('# Fixture landing'));
});

test('C-403 relative .md and .mdx links become directory links', () => {
  const g = run();
  assert.ok(g.site('index.md').includes('](start/library/)'));
  assert.ok(g.site('index.md').includes('](reference/library/#names)'));
  const q = g.site('start/library.mdx');
  assert.ok(q.includes('](../../library/page/)'), q);
  assert.ok(q.includes('](../../reference/library/)'), q);
});

test('C-403 404.md is written', () => {
  assert.match(run().site('404.md'), /title: Not Found/);
});

test('C-403 the .md and .mdx pages are copied under their own extension', () => {
  const g = run();
  assert.ok(existsSync(join(g.out, 'start/library.mdx')));
  assert.ok(existsSync(join(g.out, 'library/page.md')));
});

test('C-403 a twin exists for every page and an mdx twin is plain Markdown', () => {
  const g = run();
  for (const p of g.pages) assert.ok(existsSync(join(g.pub, `${p.slug}.md`)), p.slug);
  const twin = g.twin('start/library.md');
  assert.ok(!twin.includes('import ') && !twin.includes('<Terminal') && !twin.includes('doc_type'));
  assert.ok(twin.startsWith('# Run the quickstart\n'));
  assert.ok(twin.includes('](../library/page.md)') && twin.includes('](../reference/library.md)'), twin);
  assert.ok(!twin.includes('// doc:'));
});

test('C-403 llms.txt has a title, a summary line and sections of links', () => {
  const txt = run().twin('llms.txt');
  const lines = txt.split('\n');
  assert.match(lines[0], /^# /);
  assert.ok(lines.some((l) => l.startsWith('> ')));
  assert.ok(lines.some((l) => l.startsWith('## ')));
  assert.ok(txt.includes('(/integrations/java/start/library.md)'));
});

test('C-403 the twin keeps each tab as its label and its content, one heading level below its section', () => {
  const g = run();
  const twin = g.twin('library/tabs.md');
  assert.ok(!/<\/?(Tabs|TabItem)\b/.test(twin.replace(/^```[\s\S]*?^```$/gm, '')), twin);
  assert.ok(!twin.includes('import '), twin);
  // Under "## Call it" the labels are H3; under "### Deeper" the label is H4; under H6 it is a bold line.
  assert.match(twin, /^### Java\n/m);
  assert.match(twin, /^### Kotlin\n/m);
  assert.match(twin, /^#### Groovy\n/m);
  assert.match(twin, /^\*\*Java\*\*\n/m);
  assert.ok(twin.includes('System.out') === false && twin.includes('String link = "[not a link](page.md)";'), twin);
  assert.ok(!twin.includes('doc: tabs-') && twin.includes('a.b=1'), twin);
  assert.ok(twin.includes('val x = 1') && twin.includes('def x = 1') && twin.includes('Last words.'), twin);
});

test('C-403 a tag line inside a fence stays, and a link inside a tab is rewritten while a fence link is not', () => {
  const g = run();
  const twin = g.twin('library/tabs.md');
  assert.ok(twin.includes('<TabItem label="Inside a fence">'), twin);
  assert.ok(twin.includes('[not a link](page.md)'), twin);
  assert.ok(twin.includes('](page.md)') && twin.includes('](../reference/library.md#names)'), twin);
  const site = g.site('library/tabs.mdx');
  assert.ok(site.includes('[the first page](../page/)') && site.includes('(../../reference/library/#names)'), site);
  assert.ok(site.includes('<Tabs syncKey="lang">'), 'the site page keeps the component');
});

test('C-403 the twin of a tabs page keeps its fences closed and its text in order', () => {
  const twin = run().twin('library/tabs.md');
  assert.equal(twin.match(/^\s*```/gm).length % 2, 0, twin);
  const order = ['### Java', 'String link', '### Kotlin', 'val x', '#### Groovy', 'def x', '**Java**', 'Last words.'];
  const at = order.map((t) => twin.indexOf(t));
  assert.deepEqual([...at].sort((a, b) => a - b), at, twin);
  assert.ok(at.every((i) => i >= 0), twin);
});

// ---- api: links (design section 5) ----

const apiPage = (docs, rel, text) => {
  mkdirSync(dirname(join(docs, rel)), { recursive: true });
  writeFileSync(join(docs, rel), `<!-- doc_type: reference -->\n\n# Linked\n\n${text}\n`);
};
const LINKS = 'A [`Hostile`](api:fx.Hostile) and [`pick`](api:fx.Hostile#pick-List-ComparableArray) and [nested](api:fx.Hostile.Inner).\n';

test('the api: link becomes a relative site URL in the page and a relative twin URL in the twin', () => {
  const g = run((docs) => apiPage(docs, 'library/linked.md', LINKS));
  const site = g.site('library/linked.md');
  assert.ok(site.includes('](../../api/fixture/fx/Hostile/)'), site);
  assert.ok(site.includes('](../../api/fixture/fx/Hostile/#pick-List-ComparableArray)'), site);
  assert.ok(site.includes('](../../api/fixture/fx/Hostile.Inner/)'), site);
  const twin = g.twin('library/linked.md');
  assert.ok(twin.includes('](../api/fixture/fx/Hostile.md)'), twin);
  assert.ok(twin.includes('[`pick`](../api/fixture/fx/Hostile.md)'), 'the member is dropped in a twin');
  assert.ok(!site.includes('api:') && !twin.includes('api:fx'));
});

test('an api: link names a package or a module as well as a type, and an unknown one fails', () => {
  const g = run((docs) => apiPage(docs, 'library/linked.md', 'The [package](api:fx) and the [module](api:fixture).\n'));
  assert.ok(g.site('library/linked.md').includes('[package](../../api/fixture/fx/) and the [module](../../api/fixture/)'));
  assert.ok(g.twin('library/linked.md').includes('[package](../api/fixture/fx.md) and the [module](../api/fixture.md)'));
  assert.throws(() => run((docs) => apiPage(docs, 'library/linked.md', '[x](api:fx.nope)\n')), /library\/linked.md.*api:fx.nope/);
});

test('an api: link inside a fence is left alone', () => {
  const g = run((docs) => apiPage(docs, 'library/fenced.md', '```text\n[x](api:no.Such)\n```\n'));
  assert.ok(g.site('library/fenced.md').includes('[x](api:no.Such)'));
});

test('an unknown api: type id fails the generator and names the page and the link', () => {
  assert.throws(
    () => run((docs) => apiPage(docs, 'library/linked.md', '[x](api:fx.NoSuch)\n')),
    (e) => e.message.includes('library/linked.md') && e.message.includes('api:fx.NoSuch') && !e.message.includes('\n'),
  );
});

test('an unknown api: member id fails the generator and names the page and the link', () => {
  assert.throws(
    () => run((docs) => apiPage(docs, 'library/linked.md', '[x](api:fx.Hostile#nope-int)\n')),
    (e) => e.message.includes('library/linked.md') && e.message.includes('api:fx.Hostile#nope-int'),
  );
});

// ---- the API twins and llms.txt ----

const apiLines = (txt) => txt.split('\n').filter((l) => l.includes('/api'));

test('every API page has a twin under the path twinOf gives it', () => {
  const g = run();
  const expected = [
    'api.md', 'api/fixture.md', 'api/fixture/fx.md',
    ...data.modules.flatMap((m) => m.packages.flatMap((p) => p.types.map((t) => `api/${m.name}/${p.name}/${t.name}.md`))),
  ];
  assert.equal(expected.length, 3 + 7);
  for (const f of expected) assert.ok(existsSync(join(g.pub, f)), f);
});

test('llms.txt gains exactly the landing, the module and the package twins, in an API section', () => {
  const lines = run().twin('llms.txt').split('\n');
  assert.deepEqual(apiLines(lines.join('\n')).map((l) => /\((\S+?)\)/.exec(l)[1]), [
    '/integrations/java/api.md',
    '/integrations/java/api/fixture.md',
    '/integrations/java/api/fixture/fx.md',
  ]);
  const at = lines.indexOf('## API');
  assert.ok(at > 0 && lines[at + 1] === '' && lines[at + 2].startsWith('- [API reference]'), lines.join('\n'));
  assert.ok(lines.indexOf('## Reference') < at, 'the API section follows Reference');
  assert.deepEqual(lines.filter((l) => l.startsWith('## ')).at(-1), '## API', 'and the fixture has no section after it');
});

test('a stale API twin is removed on the next run', () => {
  const g = run();
  writeFileSync(join(g.pub, 'api/fixture/fx/Gone.md'), 'old');
  generate({ docs: join(g.out, '..', 'docs'), out: g.out, pub: g.pub, data });
  assert.ok(!existsSync(join(g.pub, 'api/fixture/fx/Gone.md')));
});

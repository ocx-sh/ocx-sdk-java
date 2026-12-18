// Covers C-403: each transform of the content generator, run over fixture pages in a temporary directory.
import assert from 'node:assert/strict';
import { cpSync, existsSync, mkdtempSync, readFileSync, readdirSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { generate } from './gen-content.mjs';

const fixtures = fileURLToPath(new URL('./fixtures/docs/', import.meta.url));

function run(mutate) {
  const root = mkdtempSync(join(tmpdir(), 'gen-content-'));
  const docs = join(root, 'docs');
  cpSync(fixtures, docs, { recursive: true });
  if (mutate) mutate(docs);
  const out = join(root, 'out');
  const pub = join(root, 'public');
  const pages = generate({ docs, out, pub });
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
  assert.match(g.site('start/library.mdx'), /^---\ntitle: "Run the quickstart"\n/);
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

test('C-403 a page with a Terminal has no outline, any other page keeps it', () => {
  const g = run();
  assert.match(g.site('start/library.mdx'), /^---\ntitle: [^\n]*\ntableOfContents: false\n---\n/);
  assert.ok(!g.site('library/page.md').includes('tableOfContents'));
});

test('C-403 llms.txt has a title, a summary line and sections of links', () => {
  const txt = run().twin('llms.txt');
  const lines = txt.split('\n');
  assert.match(lines[0], /^# /);
  assert.ok(lines.some((l) => l.startsWith('> ')));
  assert.ok(lines.some((l) => l.startsWith('## ')));
  assert.ok(txt.includes('(/integrations/java/start/library.md)'));
});

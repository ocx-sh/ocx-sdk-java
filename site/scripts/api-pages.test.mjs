// The API page model, the sidebar and the structure check of the built pages, over the golden fixture data.
import assert from 'node:assert/strict';
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { loadData } from '../api/data.mjs';
import { WRAP_AT, flat, memberSignature, optionalData, sectionId, tokenParts, typePaths, typeSections, typeSignature } from '../api/pages.mjs';
import { apiSidebar } from '../api/sidebar.mjs';
import { checkApi, expectedPages, scanPage } from './check-api.mjs';

const golden = fileURLToPath(new URL('../../tools/apidoc/fixture/golden/', import.meta.url));
const data = loadData(golden);
const type = (id) => data.types.get(id);

// A page the way the routes lay it out: one h1, the member ids as h3 ids and the group headings with their prefix.
function pageFor(path) {
  const t = data.modules.flatMap((m) => m.packages.flatMap((p) => p.types)).find((x) => path.endsWith(`/${x.name}`));
  const members = t ? typeSections(t).flatMap((s) => (s.members ?? []).map((m) => `<h3 id="${m.id}">${m.name}</h3>`)) : [];
  const groups = t ? typeSections(t).map((s) => `<h2 id="${s.id}">${s.label}</h2>`) : [];
  return `<!doctype html><html><body><h1 id="_top">x</h1><main><a href="/x/">ok</a>${groups.join('')}${members.join('')}</main></body></html>`;
}

function builtSite(edit = () => {}) {
  const dist = mkdtempSync(join(tmpdir(), 'api-dist-'));
  const pages = new Map([...expectedPages(data)].map((p) => [p, pageFor(p)]));
  edit(pages);
  for (const [path, html] of pages) {
    mkdirSync(join(dist, path), { recursive: true });
    writeFileSync(join(dist, path, 'index.html'), html);
  }
  return dist;
}

function findings(edit) {
  const dist = builtSite(edit);
  try {
    return checkApi(dist, data);
  } finally {
    rmSync(dist, { recursive: true });
  }
}

test('check-api passes a site that has one sound page per data page', () => {
  assert.deepEqual(findings(), []);
  assert.equal(expectedPages(data).size, 10);
});

test('check-api names a duplicate id, a leftover data-ref, a second h1 and a link with no href', () => {
  const path = 'api/fixture/fx/Box';
  const found = findings((pages) => {
    pages.set(path, pages.get(path).replace('</main>', '<h3 id="LIMIT">again</h3><a data-ref="fx.Box">x</a><h1>two</h1><a>bare</a></main>'));
  });
  assert.deepEqual(found, [
    `${path}/: 2 h1 elements, expected 1`,
    `${path}/: id "LIMIT" is used twice`,
    `${path}/: 1 data-ref attribute(s) left in the page`,
    `${path}/: 2 link(s) with no href`,
  ]);
});

test('check-api fails on a data type with no page and on a page with no data type', () => {
  const found = findings((pages) => {
    pages.delete('api/fixture/fx/Circle');
    pages.set('api/fixture/fx/Ghost', pageFor('api/fixture/fx/Ghost'));
  });
  assert.deepEqual(found, ['api/fixture/fx/Circle/: no built page for data of this name', 'api/fixture/fx/Ghost/: built page with no data']);
});

test('check-api ignores tags inside comments, scripts and styles', () => {
  const scan = scanPage('<h1 id="a">t</h1><!-- <h1 id="a"> --><script>"<h1 id=\'a\'>"</script><style>a{}</style><a href="#a">x</a>');
  assert.deepEqual(scan, { h1: 1, ids: ['a'], dataRefs: 0, linksWithoutHref: 0 });
});

test('a member named methods keeps its own anchor beside the group heading', () => {
  assert.equal(sectionId('methods'), 'section-methods');
  const box = structuredClone(type('fx.Box'));
  box.methods = [{ ...box.methods[0], name: 'methods', id: 'methods' }];
  const ids = typeSections(box).flatMap((s) => [s.id, ...(s.members ?? []).map((m) => m.id)]);
  assert.equal(new Set(ids).size, ids.length);
  assert.ok(ids.includes('methods') && ids.includes('section-methods'));
  assert.ok(typeSections(box).every((s) => s.id.startsWith('section-')));
  // A group heading written without the prefix would collide with that member on the page, which check-api reports.
  const html = (h2) => `<h1>t</h1><h2 id="${h2}">Methods</h2><h3 id="methods">methods()</h3>`;
  assert.deepEqual(scanPage(html('section-methods')).ids, ['section-methods', 'methods']);
  assert.deepEqual(scanPage(html('methods')).ids, ['methods', 'methods']);
});

test('the table of contents lists h2 groups only, and a group with more than 20 fields becomes a table', () => {
  const box = structuredClone(type('fx.Box'));
  assert.deepEqual(typeSections(box).map((s) => [s.id, s.compact]), [['section-fields', false], ['section-constructors', false], ['section-methods', false]]);
  box.fields = Array.from({ length: 21 }, (_, i) => ({ ...box.fields[0], name: `F${i}`, id: `F${i}` }));
  assert.equal(typeSections(box)[0].compact, true);
  assert.deepEqual(typeSections(type('fx.Circle')).at(-1), { key: 'inherited', label: 'Inherited methods', id: 'section-inherited' });
});

test('apiSidebar gives the module link and then the package link of the fixture', () => {
  assert.deepEqual(apiSidebar(data), [
    { label: 'fixture', link: '/api/fixture/' },
    { label: 'fx', link: '/api/fixture/fx/' },
  ]);
});

test('apiSidebar is empty without data, and an absent or empty directory is no data', () => {
  const empty = mkdtempSync(join(tmpdir(), 'api-empty-'));
  try {
    assert.equal(optionalData(empty), null);
    assert.equal(optionalData(join(empty, 'absent')), null);
    assert.deepEqual(apiSidebar(null), []);
  } finally {
    rmSync(empty, { recursive: true });
  }
});

test('a link token whose reference names no page throws instead of rendering as text', () => {
  assert.throws(() => tokenParts([{ t: 'Ghost', r: 'fx.Ghost' }], data), /names no page/);
  assert.throws(() => tokenParts([{ t: 'Box', r: 'fx.Box#nope' }], data), /names no member/);
  assert.deepEqual(tokenParts([{ t: 'Box', r: 'fx.Box' }, 'int', '@Nullable '], data), [
    { text: 'Box', href: '/integrations/java/api/fixture/fx/Box/' },
    { text: 'int', kind: 'k' },
    { text: '@Nullable ', kind: 'a' },
  ]);
});

test('every type of the fixture has a route and a signature', () => {
  assert.equal(typePaths(data).length, 7);
  assert.equal(flat(typeSignature(type('fx.Circle'), data)), 'public record Circle(double radius, @Nullable String label)\n    implements Shape');
  assert.equal(flat(typeSignature(type('fx.Shape'), data)), 'public interface Shape');
  assert.equal(flat(typeSignature(type('fx.Hostile'), data)), 'public class Hostile<T extends Comparable<T>>\n    implements Comparable<Hostile<T>>');
});

test('a signature that passes the width breaks its parameters, and varargs read as dots', () => {
  const hostile = type('fx.Hostile');
  const pick = hostile.methods.find((m) => m.name === 'pick');
  const text = flat(memberSignature(pick, 'methods', hostile, data));
  assert.equal(text, 'public static <E extends Comparable<? super E>> E pick(\n    List<? extends E> items,\n    E... more)');
  const short = hostile.methods.find((m) => m.name === 'compareTo');
  assert.equal(flat(memberSignature(short, 'methods', hostile, data)), 'public int compareTo(Hostile<T> o)');
  assert.ok(flat(memberSignature(short, 'methods', hostile, data)).length <= WRAP_AT);
  const box = type('fx.Box');
  const add = box.methods.find((m) => m.id === 'add-int');
  assert.equal(flat(memberSignature(add, 'methods', box, data)), 'public Box add(int value) throws BoxException');
});

test('implied modifiers stay out of a signature, and a constant is its name', () => {
  const shape = type('fx.Shape');
  assert.equal(flat(memberSignature(shape.methods[0], 'methods', shape, data)), 'public double area()');
  const mode = type('fx.Mode');
  assert.equal(flat(memberSignature(mode.constants[0], 'constants', mode, data)), 'EAGER');
  assert.equal(flat(memberSignature(type('fx.Box').constructors[0], 'constructors', type('fx.Box'), data)), 'public Box()');
});

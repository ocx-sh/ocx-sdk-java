// The API page model, the sidebar and the structure check of the built pages, over the golden fixture data.
import assert from 'node:assert/strict';
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { loadData } from '../api/data.mjs';
import { WRAP_AT, applyApiRoute, apiTrail, flat, memberLabel, memberOverview, memberSignature, optionalData, sectionId, tokenParts, typePaths, typeSections, typeSignature } from '../api/pages.mjs';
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

test('apiSidebar gives one link per module, and no package and no type', () => {
  assert.deepEqual(apiSidebar(data), [{ label: 'fixture', link: '/api/fixture/' }]);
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

test('overloads read differently in their heading, with the parameter types and no annotations', () => {
  const box = type('fx.Box');
  const label = (id) => memberLabel(box.methods.find((m) => m.id === id), 'methods', box);
  assert.deepEqual([label('add-int'), label('add-long')], ['add(int)', 'add(long)']);
  const hostile = type('fx.Hostile');
  assert.equal(memberLabel(hostile.methods.find((m) => m.name === 'pick'), 'methods', hostile), 'pick(List<? extends E>, E...)');
  assert.equal(memberLabel(box.constructors[0], 'constructors', box), 'Box()');
  assert.equal(memberLabel(type('fx.Mode').constants[0], 'constants', type('fx.Mode')), 'EAGER');
  const circle = type('fx.Circle');
  const annotated = circle.constructors.find((c) => c.params.some((p) => p.type.some((t) => typeof t === 'string' && t.startsWith('@'))));
  assert.ok(annotated && !memberLabel(annotated, 'constructors', circle).includes('@'));
});

test('a type page of more than ten members lists them, linking each anchor; a short one and a table do not', () => {
  const box = structuredClone(type('fx.Box'));
  assert.deepEqual(memberOverview(box), []);
  const method = box.methods[0];
  const methods = (n) => Array.from({ length: n }, (_, i) => ({ ...method, name: `m${i}`, id: `m${i}`, params: [] }));
  box.methods = methods(10 - box.fields.length - box.constructors.length);
  assert.deepEqual(memberOverview(box), [], 'ten members are read in place');
  box.methods = methods(11 - box.fields.length - box.constructors.length);
  const [group] = memberOverview(box).filter((g) => g.label === 'Methods');
  assert.equal(group.items.length, 11 - box.fields.length - box.constructors.length);
  assert.deepEqual(group.items[0], { id: 'm0', label: 'm0()' });
  box.fields = Array.from({ length: 21 }, (_, i) => ({ ...box.fields[0], name: `F${i}`, id: `F${i}` }));
  assert.ok(!memberOverview(box).some((g) => g.label === 'Fields'));
});

test('the trail of an API page leads through the landing page, the module and the package', () => {
  assert.equal(apiTrail('/integrations/java/guide/'), null);
  assert.deepEqual(apiTrail('/integrations/java/api/fixture/fx/Box/').map((c) => [c.label, c.href]), [
    ['API reference', '/integrations/java/api/'],
    ['fixture', '/integrations/java/api/fixture/'],
    ['fx', '/integrations/java/api/fixture/fx/'],
  ]);
  const route = (sidebar) => ({ ocxTrail: [{ label: 'integrations', href: '/integrations/' }, { label: 'Box' }], sidebar });
  const sidebar = () => [{ type: 'group', label: 'API', entries: [{ type: 'link', href: '/integrations/java/api/fixture/', isCurrent: false }] }];
  const type = route(sidebar());
  applyApiRoute(type, '/integrations/java/api/fixture/fx/Box/', 'Box');
  assert.deepEqual(type.ocxTrail.map((c) => c.label), ['integrations', 'API reference', 'fixture', 'fx', 'Box']);
  assert.equal(type.sidebar[0].entries[0].isCurrent, true);
  const pkg = route(sidebar());
  applyApiRoute(pkg, '/integrations/java/api/fixture/fx/', 'fx');
  assert.deepEqual(pkg.ocxTrail.map((c) => c.label), ['integrations', 'API reference', 'fixture', 'fx']);
  assert.equal(pkg.sidebar[0].entries[0].isCurrent, true);
  const module = route(sidebar());
  applyApiRoute(module, '/integrations/java/api/fixture/', 'fixture API');
  assert.deepEqual(module.ocxTrail.map((c) => c.label), ['integrations', 'API reference', 'fixture API']);
  assert.equal(module.sidebar[0].entries[0].isCurrent, false);
  const other = route(sidebar());
  applyApiRoute(other, '/integrations/java/start/', 'Start');
  assert.equal(other.ocxTrail.length, 2);
});

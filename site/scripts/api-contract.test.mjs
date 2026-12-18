// The API data contract: the golden files of the doclet fixture parse against the schema, are written in the byte
// form of design section 3.8, and a hand-edited copy that breaks a rule fails to load.
import assert from 'node:assert/strict';
import { cpSync, mkdtempSync, readFileSync, readdirSync, renameSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { BASE, frag, loadData, plain, refUrl, twinUrl, typeUrl } from '../api/data.mjs';
import { ALLOWED, SCHEMA } from '../api/schema.mjs';
import { BASE as CONTENT_BASE } from './gen-content.mjs';

const golden = fileURLToPath(new URL('../../tools/apidoc/fixture/golden/', import.meta.url));
const MODULE = join(golden, 'fixture');
const jsonFiles = readdirSync(MODULE).filter((f) => f.endsWith('.json'));

// ---- the byte form of design section 3.8, written once more here as the reference the Java writer must match ----

const ORDER = {
  index: ['schema', 'module', 'packages'],
  package: ['name', 'doc', 'types'],
  type: 'schema module package id name kind modifiers typeParams extends implements enclosing recordComponents doc subtypes inherited nested constants fields constructors methods'.split(' '),
  member: 'name id modifiers typeParams returns type params throws doc'.split(' '),
  param: ['name', 'type', 'varargs'],
  typeParam: ['name', 'bounds'],
  inherited: ['from', 'names'],
  doc: 'summary body params returns throws see since deprecated tags'.split(' '),
  throwsItem: ['type', 'doc'],
  tagItem: ['name', 'text'],
};
// key -> context of its value (a list of objects, or one object); every other key holds a leaf.
const CHILD = {
  index: { packages: ['package'] },
  package: { doc: 'doc' },
  type: {
    typeParams: ['typeParam'], recordComponents: ['param'], doc: 'doc', inherited: ['inherited'],
    constants: ['member'], fields: ['member'], constructors: ['member'], methods: ['member'],
  },
  member: { typeParams: ['typeParam'], params: ['param'], doc: 'doc' },
  doc: { throws: ['throwsItem'], tags: ['tagItem'] },
};

function ordered(value, ctx) {
  const keys = Object.keys(value);
  const unknown = keys.filter((k) => !ORDER[ctx].includes(k));
  assert.deepEqual(unknown, [], `unknown key in a ${ctx}`);
  const out = {};
  for (const k of ORDER[ctx].filter((key) => key in value)) {
    const child = CHILD[ctx]?.[k];
    if (Array.isArray(child)) out[k] = value[k].map((v) => ordered(v, child[0]));
    else if (child) out[k] = ordered(value[k], child);
    else out[k] = value[k];
  }
  return out;
}

const isToken = (v) => v !== null && typeof v === 'object' && !Array.isArray(v) && ['t,r', 't,u'].includes(Object.keys(v).join());
const isScalar = (v) => typeof v === 'string' || typeof v === 'number' || typeof v === 'boolean';
const ESCAPES = { '"': '\\"', '\\': '\\\\', '\n': '\\n', '\r': '\\r', '\t': '\\t' };
// Only these five escapes and \u00xx for the other control characters; every other character, non-ASCII included, stays literal.
const str = (s) => `"${s.replace(/["\\\u0000-\u001f]/g, (c) => ESCAPES[c] ?? `\\u${c.charCodeAt(0).toString(16).padStart(4, '0')}`)}"`;
const scalar = (v) => (typeof v === 'string' ? str(v) : String(v));
const compact = (v) =>
  Array.isArray(v) ? `[${v.map(compact).join(', ')}]` : isToken(v) ? `{${Object.entries(v).map(([k, x]) => `${str(k)}: ${str(x)}`).join(', ')}}` : scalar(v);
const flat = (v) => Array.isArray(v) && v.every((e) => isScalar(e) || isToken(e)) && (v.some(isToken) || compact(v).length <= 80);

function ser(v, depth = 0) {
  const pad = '  '.repeat(depth);
  if (isScalar(v) || isToken(v)) return compact(v);
  if (Array.isArray(v)) return flat(v) ? compact(v) : `[\n${v.map((e) => `${pad}  ${ser(e, depth + 1)}`).join(',\n')}\n${pad}]`;
  return `{\n${Object.entries(v).map(([k, x]) => `${pad}  ${str(k)}: ${ser(x, depth + 1)}`).join(',\n')}\n${pad}}`;
}

// ---- helpers: a mutable copy of the golden tree ----

function copy() {
  const dir = mkdtempSync(join(tmpdir(), 'api-contract-'));
  cpSync(golden, dir, { recursive: true });
  return dir;
}

/** Loads a copy of the golden data after `edit` changed the parsed JSON of one file (`file` without `.json`). */
function loadMutated(file, edit) {
  const dir = copy();
  const path = join(dir, 'fixture', `${file}.json`);
  const value = JSON.parse(readFileSync(path, 'utf8'));
  edit(value);
  writeFileSync(path, `${JSON.stringify(value, null, 2)}\n`);
  return () => loadData(dir);
}

const method = (value, name) => value.methods.find((m) => m.name === name);

// ---- the golden tree ----

test('every golden file parses against the schema and every id resolves', () => {
  const data = loadData(golden);
  assert.equal(SCHEMA, 1);
  assert.deepEqual([...data.types.keys()].sort(), [
    'fx.Box', 'fx.BoxException', 'fx.Circle', 'fx.Hostile', 'fx.Hostile.Inner', 'fx.Mode', 'fx.Shape',
  ]);
  assert.deepEqual(data.modules.map((m) => m.name), ['fixture']);
  assert.equal(jsonFiles.length, data.types.size + 1, 'one file per type plus index.json');
});

test('the golden tree holds every kind and every optional field of the contract', () => {
  const { types } = loadData(golden);
  assert.deepEqual([...new Set([...types.values()].map((t) => t.kind))].sort(), ['CLASS', 'ENUM', 'INTERFACE', 'RECORD']);
  const seen = new Set();
  const visit = (v) => {
    if (Array.isArray(v)) v.forEach(visit);
    else if (v && typeof v === 'object') for (const [k, x] of Object.entries(v)) { seen.add(k); visit(x); }
  };
  for (const t of types.values()) visit(t);
  // `tags` needs an unknown block tag, which javadoc refuses without `-tag`: a synthetic test below covers it.
  for (const key of ['typeParams', 'extends', 'implements', 'enclosing', 'recordComponents', 'subtypes', 'inherited', 'nested',
    'constants', 'fields', 'constructors', 'methods', 'returns', 'type', 'params', 'throws', 'varargs', 'bounds', 'see', 'since', 'deprecated']) {
    assert.ok(seen.has(key), `the golden data never uses "${key}"`);
  }
});

test('every golden file is in the byte form of design section 3.8', () => {
  for (const file of jsonFiles) {
    const bytes = readFileSync(join(MODULE, file), 'utf8');
    const value = JSON.parse(bytes);
    const expected = `${ser(ordered(value, file === 'index.json' ? 'index' : 'type'))}\n`;
    assert.equal(bytes, expected, `${file} is not canonical`);
  }
});

test('the reference writer escapes as section 3.8 says', () => {
  assert.equal(ser({ k: 'a"b\\c\n\r\t\b\u001f\u007f\u00e9/' }), '{\n  "k": "a\\"b\\\\c\\n\\r\\t\\u0008\\u001f\u007f\u00e9/"\n}');
});

test('the reference writer refuses a misordered file', () => {
  const bytes = readFileSync(join(MODULE, 'fx.Box.json'), 'utf8');
  const value = JSON.parse(bytes);
  const swapped = { name: value.name, id: value.id, ...value };
  assert.notEqual(`${ser(swapped)}\n`, bytes);
});

test('index.json sorts packages and type ids, and lists nested types', () => {
  const index = JSON.parse(readFileSync(join(MODULE, 'index.json'), 'utf8'));
  const names = index.packages.map((p) => p.name);
  assert.deepEqual(names, [...names].sort());
  for (const p of index.packages) assert.deepEqual(p.types, [...p.types].sort());
  assert.ok(index.packages[0].types.includes('fx.Hostile.Inner'));
});

// ---- urls and fragments ----

test('the base is the one of the site', () => {
  assert.equal(BASE, CONTENT_BASE);
  const config = readFileSync(fileURLToPath(new URL('../astro.config.mjs', import.meta.url)), 'utf8');
  assert.equal(config.match(/base: '([^']+)'/)?.[1], BASE);
});

test('one function maps an id to its page, its member anchor and its twin', () => {
  const data = loadData(golden);
  assert.equal(typeUrl('fx.Hostile', data), '/integrations/java/api/fixture/fx/Hostile/');
  assert.equal(typeUrl('fx.Hostile.Inner', data), '/integrations/java/api/fixture/fx/Hostile.Inner/');
  assert.equal(refUrl('fx.Hostile#pick-List-ComparableArray', data), '/integrations/java/api/fixture/fx/Hostile/#pick-List-ComparableArray');
  assert.equal(twinUrl('fx.Hostile#pick-List-ComparableArray', data), '/integrations/java/api/fixture/fx/Hostile.md');
  assert.equal(twinUrl('fx.Hostile.Inner', data), '/integrations/java/api/fixture/fx/Hostile.Inner.md');
  assert.throws(() => typeUrl('fx.Nope', data), /fx\.Nope/);
  assert.throws(() => refUrl('fx.Hostile#nope', data), /fx\.Hostile#nope/);
  assert.throws(() => twinUrl('fx.Hostile#nope', data), /fx\.Hostile#nope/);
});

test('the default data directory is API_DATA_DIR, resolved against the working directory', () => {
  const before = process.env.API_DATA_DIR;
  process.env.API_DATA_DIR = golden;
  try {
    assert.equal(typeUrl('fx.Mode'), '/integrations/java/api/fixture/fx/Mode/');
  } finally {
    if (before === undefined) delete process.env.API_DATA_DIR;
    else process.env.API_DATA_DIR = before;
  }
  assert.throws(() => loadData(join(tmpdir(), 'api-contract-no-such-dir')), /no-such-dir/);
});

test('frag turns data-ref into href, marks external links and unwraps a link without a target', () => {
  const data = loadData(golden);
  const body = frag(data.types.get('fx.Hostile').doc.body, data);
  assert.match(body, /<a href="\/integrations\/java\/api\/fixture\/fx\/Hostile\/#pick-List-ComparableArray">the picker<\/a>/);
  assert.match(body, /<a href="https:\/\/example\.org\/a\?b=1&amp;c=2" rel="external">good link<\/a>/);
  assert.ok(!body.includes('data-ref'));
  assert.ok(!body.includes('<a>') && !body.includes('bad link</a>'), 'the link without href is unwrapped');
  assert.match(body, /bad link and/);
  assert.equal(frag('<a href="#x">y</a>', data), '<a href="#x">y</a>');
});

test('plain strips tags and decodes the five XML entities', () => {
  assert.equal(plain('A <code>x &amp; y</code> &lt;b&gt; &quot;q&quot; &apos;s&apos;\n  z'), 'A x & y <b> "q" \'s\' z');
  const { types } = loadData(golden);
  assert.equal(plain(types.get('fx.Hostile').doc.summary), 'Summary with List<String> & "quotes" and a script.');
});

test('the allow-list is the one of design section 8', () => {
  assert.deepEqual([...ALLOWED.elements].sort(), 'a b blockquote br caption code dd dl dt em hr i kbd li ol p pre samp strong sub sup table tbody td th thead tr ul var'.split(' ').sort());
  assert.ok(ALLOWED.attributes.a.href.test('https://x.org/a?b=1&amp;c=2'));
  assert.ok(ALLOWED.attributes.a.href.test('mailto:a@b.c'));
  assert.ok(ALLOWED.attributes.a.href.test('#frag'));
  assert.ok(!ALLOWED.attributes.a.href.test('javascript:alert(1)'));
  assert.ok(!ALLOWED.attributes.a.href.test('https://x.org/"'));
  assert.ok(!ALLOWED.attributes.a.href.test(' https://x.org/'));
  assert.ok(!ALLOWED.attributes.td.colspan.test('2x'));
});

// ---- a hand edit that breaks a rule fails the load, and the message names the file ----

test('a script element in a fragment fails the load', () => {
  const load = loadMutated('fx.Circle', (v) => { v.doc.summary = 'A circle.<script>alert(1)</script>'; });
  assert.throws(load, /fx\.Circle\.json.*script/);
});

test('an event attribute fails the load', () => {
  const load = loadMutated('fx.Circle', (v) => { v.doc.body = '<p><a href="https://x.org/" onclick="x()">go</a></p>'; });
  assert.throws(load, /fx\.Circle\.json.*onclick/);
});

test('a javascript: href fails the load', () => {
  const load = loadMutated('fx.Circle', (v) => { v.doc.body = '<a href="javascript:alert(1)">go</a>'; });
  assert.throws(load, /fx\.Circle\.json.*href/);
});

test('an element outside the allow-list fails the load, in a member comment too', () => {
  for (const html of ['<img src="x">', '<iframe src="https://x.org/"></iframe>', '<style>p{}</style>', '<div>x</div>', '<!-- c -->']) {
    const load = loadMutated('fx.Box', (v) => { method(v, 'find').doc.returns = html; });
    assert.throws(load, /fx\.Box\.json/, html);
  }
});

test('an attribute outside the allow-list fails the load', () => {
  for (const html of ['<p style="color:red">x</p>', '<code data-ref="fx.Box">x</code>', '<td colspan="x">x</td>', "<a href='https://x.org/'>x</a>", '<a href=https://x.org/>x</a>']) {
    const load = loadMutated('fx.Box', (v) => { method(v, 'find').doc.returns = html; });
    assert.throws(load, /fx\.Box\.json/, html);
  }
});

test('a raw angle bracket or a loose ampersand in text fails the load', () => {
  for (const html of ['a < b', 'a > b', 'fish & chips', '&foo bar', 'x &#x3C;script&#x3E; &']) {
    const load = loadMutated('fx.Box', (v) => { method(v, 'find').doc.returns = html; });
    assert.throws(load, /fx\.Box\.json/, html);
  }
});

test('an allowed table, entity and data-ref load', () => {
  const html = '<table><tr><td colspan="2">a &amp; b &#169; &copy;</td></tr></table><p>x<br>y<hr><a data-ref="fx.Box#add-int">add</a>';
  const data = loadMutated('fx.Box', (v) => { method(v, 'find').doc.returns = html; })();
  assert.equal(method(data.types.get('fx.Box'), 'find').doc.returns, html);
});

test('a type file with another schema version fails the load', () => {
  assert.throws(loadMutated('fx.Box', (v) => { v.schema = 2; }), /fx\.Box\.json.*schema.*2/);
  assert.throws(loadMutated('fx.Box', (v) => { delete v.schema; }), /fx\.Box\.json.*schema/);
  assert.throws(loadMutated('index', (v) => { v.schema = 2; }), /index\.json.*schema.*2/);
});

test('a link token that names no page fails the load', () => {
  const load = loadMutated('fx.Box', (v) => { method(v, 'find').returns = [{ t: 'Nope', r: 'fx.Nope' }]; });
  assert.throws(load, /fx\.Box\.json.*fx\.Nope/);
});

test('a link token or a data-ref that names no member fails the load', () => {
  assert.throws(loadMutated('fx.Box', (v) => { method(v, 'find').returns = [{ t: 'Mode', r: 'fx.Mode#nope' }]; }), /fx\.Mode#nope/);
  assert.throws(loadMutated('fx.Box', (v) => { method(v, 'find').doc.returns = '<a data-ref="fx.Box#nope">x</a>'; }), /fx\.Box#nope/);
  assert.throws(loadMutated('fx.Box', (v) => { method(v, 'find').doc.returns = '<a data-ref="fx.Nope">x</a>'; }), /fx\.Nope/);
});

test('an id list that names no page fails the load', () => {
  assert.throws(loadMutated('fx.Shape', (v) => { v.subtypes = ['fx.Nope']; }), /fx\.Nope/);
  assert.throws(loadMutated('fx.Hostile', (v) => { v.nested = ['fx.Nope']; }), /fx\.Nope/);
  assert.throws(loadMutated('fx.Hostile.Inner', (v) => { v.enclosing = 'fx.Nope'; }), /fx\.Nope/);
});

test('a key the schema does not know fails the load', () => {
  assert.throws(loadMutated('fx.Box', (v) => { v.bogus = 1; }), /fx\.Box\.json.*bogus/);
  assert.throws(loadMutated('fx.Box', (v) => { method(v, 'find').bogus = 1; }), /fx\.Box\.json.*bogus/);
});

test('a duplicate member id fails the load', () => {
  assert.throws(loadMutated('fx.Box', (v) => { method(v, 'mode').id = 'add-int'; }), /fx\.Box\.json.*add-int/);
  assert.throws(loadMutated('fx.Box', (v) => { v.fields[0].id = 'find-String'; }), /fx\.Box\.json.*find-String/);
});

test('a token of another shape, a kind outside the four and an http link fail the load', () => {
  assert.throws(loadMutated('fx.Box', (v) => { method(v, 'find').returns = [{ t: 'X', r: 'fx.Box', u: 'https://x.org/' }]; }), /fx\.Box\.json/);
  assert.throws(loadMutated('fx.Box', (v) => { method(v, 'find').returns = [{ t: 'X', u: 'http://x.org/' }]; }), /fx\.Box\.json/);
  assert.throws(loadMutated('fx.Box', (v) => { method(v, 'find').returns = [{ t: 'X', u: 'javascript:alert(1)' }]; }), /fx\.Box\.json/);
  assert.throws(loadMutated('fx.Box', (v) => { v.kind = 'ANNOTATION_TYPE'; }), /fx\.Box\.json.*kind/);
});

test('files and index must agree', () => {
  const orphan = copy();
  writeFileSync(join(orphan, 'fixture', 'fx.Ghost.json'), readFileSync(join(MODULE, 'fx.Box.json')));
  assert.throws(() => loadData(orphan), /fx\.Ghost\.json/);

  const missing = copy();
  rmSync(join(missing, 'fixture', 'fx.Shape.json'));
  assert.throws(() => loadData(missing), /fx\.Shape/);

  const renamed = copy();
  renameSync(join(renamed, 'fixture', 'fx.Box.json'), join(renamed, 'fixture', 'fx.Boxes.json'));
  assert.throws(() => loadData(renamed), /fx\.Box/);

  assert.throws(loadMutated('fx.Box', (v) => { v.id = 'fx.Other'; }), /fx\.Box\.json.*id/);
  assert.throws(loadMutated('fx.Box', (v) => { v.module = 'other'; }), /fx\.Box\.json.*module/);
  assert.throws(loadMutated('fx.Box', (v) => { v.package = 'gx'; }), /fx\.Box\.json.*package/);
  assert.throws(loadMutated('index', (v) => { v.module = 'other'; }), /index\.json.*module/);
  assert.throws(loadMutated('fx.Hostile.Inner', (v) => { delete v.enclosing; }), /fx\.Hostile\.Inner\.json.*enclosing/);
  assert.throws(loadMutated('fx.Box', (v) => { v.enclosing = 'fx.Hostile'; }), /fx\.Box\.json.*enclosing/);
});

test('an unknown block tag and an empty list are legal', () => {
  const data = loadMutated('fx.Box', (v) => {
    method(v, 'find').doc.tags = [{ name: 'apiNote', text: 'Reads <code>null</code> as unknown.' }];
  })();
  assert.equal(method(data.types.get('fx.Box'), 'find').doc.tags[0].name, 'apiNote');
  assert.deepEqual(data.types.get('fx.Box').subtypes ?? [], []);
});

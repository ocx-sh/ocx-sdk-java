// Offline check of the budgets and page discovery: `node --test scripts/lighthouse.test.mjs` (task docs:sources).
import assert from 'node:assert/strict';
import { mkdirSync, mkdtempSync, readFileSync, readdirSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join, relative } from 'node:path';
import { fileURLToPath } from 'node:url';
import { test } from 'node:test';
import { BASE, BUDGET, CATEGORIES, SCRIPT_CAPS, apiPages, assertMatrix, assertions, categoryAssertions, pages } from '../lighthouse.budgets.mjs';
import { loadData } from '../api/data.mjs';
import {
  ASSERT_MATRIX,
  BrowserLaunchError,
  INSTALL_COMMAND,
  LAUNCH_EXIT,
  DEFAULT_LANES,
  HEADROOM_BYTES,
  LANE_BYTES,
  REPORTS,
  auditRuns,
  cachedKey,
  existingReports,
  judgedRun,
  laneCount,
  launchBrowser,
  pageKey,
  pending,
  pool,
  requirePages,
  runMetrics,
  storeKey,
} from './lighthouse.mjs';

// Ceilings: ocx-sh/website tests/budgets.mjs (`content` class, HTML_GZ_MAX). Lower them, never raise.
const CEILING = { htmlBytes: 14_200, scriptBytes: 11 * 1024, totalBytes: 147 * 1024, domElements: 925 };
// The website gives its Terminal page 13.5 KiB of script (`PRE_JS_VISIBLE`); a page cap stays below it.
const CAP_CEILING = 13.5 * 1024;

test('budgets never exceed the website ceilings', () => {
  for (const [k, max] of Object.entries(CEILING)) assert.ok(BUDGET[k] <= max, `${k} ${BUDGET[k]} > ${max}`);
  assert.deepEqual(Object.keys(BUDGET).sort(), Object.keys(CEILING).sort());
});

test('script caps: each capped page embeds a Terminal, sits above the default and below the website cap', () => {
  const docs = fileURLToPath(new URL('../../docs/', import.meta.url));
  const embedding = readdirSync(docs, { recursive: true, encoding: 'utf8' })
    .filter((f) => /\.mdx?$/.test(f) && /<Terminal\b/.test(readFileSync(join(docs, f), 'utf8')))
    .map((f) => `${BASE}${f.replace(/\.mdx?$/, '')}/`);
  for (const [path, cap] of Object.entries(SCRIPT_CAPS)) {
    assert.ok(embedding.includes(path), `${path} embeds no Terminal`);
    assert.ok(cap > BUDGET.scriptBytes && cap < CAP_CEILING, `${path} ${cap}`);
  }
});

test('assertMatrix: a capped page gets its cap, any other page the default, and no page both', () => {
  const caps = { [`${BASE}concepts/plugin-cache/`]: 12 * 1024 };
  const matrix = assertMatrix(BUDGET, caps);
  const script = (entry) => entry.assertions['resource-summary:script:size'][1].maxNumericValue;
  const urlOf = (path) => `http://127.0.0.1:4331${path}`;
  const limits = (path) =>
    matrix.filter((e) => new RegExp(e.matchingUrlPattern).test(urlOf(path))).map(script);
  assert.deepEqual(limits(`${BASE}concepts/plugin-cache/`), [12 * 1024]);
  assert.deepEqual(limits(`${BASE}start/plugin/`), [BUDGET.scriptBytes]);
  assert.deepEqual(limits(`${BASE}library/session/`), [BUDGET.scriptBytes]);
  assert.deepEqual(limits(`${BASE}`), [BUDGET.scriptBytes]);
  assert.equal(assertMatrix(BUDGET, {}).length, 2, 'the catch-all and the API entry');
  assert.equal(assertMatrix().length, Object.keys(SCRIPT_CAPS).length + 2);
});

// The owner's rule: a generated API page has no HTML, script, weight or DOM budget, and still scores 1 in all four
// categories. The two halves are pinned together so that neither can move alone.
const matching = (path, matrix = assertMatrix()) =>
  matrix.filter((e) => new RegExp(e.matchingUrlPattern).test(`http://127.0.0.1:4331${path}`));
const BUDGETED = ['resource-summary:document:size', 'resource-summary:script:size', 'total-byte-weight', 'dom-size'];

test('assertMatrix: an API page has the four categories at 1 and no budget, and no other page gets that', () => {
  for (const path of [`${BASE}api/`, `${BASE}api/library/`, `${BASE}api/library/sh.ocx.sdk.retry/`, `${BASE}api/library/sh.ocx.sdk.retry/RetryPolicy/`, `${BASE}api/plugin/sh.ocx.gradle/OcxExec/`]) {
    const hits = matching(path);
    assert.equal(hits.length, 1, `${path}: exactly one entry applies`);
    assert.deepEqual(Object.keys(hits[0].assertions).sort(), CATEGORIES.map((c) => `categories:${c}`).sort(), path);
    for (const c of CATEGORIES) assert.deepEqual(hits[0].assertions[`categories:${c}`], ['error', { minScore: 1 }], path);
    assert.deepEqual(hits[0].assertions, categoryAssertions());
  }
  const guides = [`${BASE}`, `${BASE}library/retry/`, `${BASE}start/library/`, `${BASE}start/plugin/`, `${BASE}reference/api/`, `${BASE}reference/library/`, `${BASE}troubleshooting/`];
  for (const path of guides) {
    const hits = matching(path);
    assert.equal(hits.length, 1, `${path}: exactly one entry applies`);
    for (const key of [...BUDGETED, ...CATEGORIES.map((c) => `categories:${c}`)]) assert.ok(key in hits[0].assertions, `${path} lacks ${key}`);
  }
  // A page cap is still a budget of a guide page, and the catch-all of an empty cap table keeps the API apart.
  assert.equal(matching(`${BASE}api/library/`, assertMatrix(BUDGET, {})).length, 1);
  assert.deepEqual(Object.keys(matching(`${BASE}library/retry/`, assertMatrix(BUDGET, {}))[0].assertions).length, 8);
});


test('browser launch failure: one line that names the install command', async () => {
  const quiet = console.error;
  console.error = () => {};
  try {
    await assert.rejects(
      launchBrowser(() => Promise.reject(new Error('libnss3.so: cannot open shared object file')), {}),
      (err) => err instanceof BrowserLaunchError && !err.message.includes('\n') && err.message.includes(INSTALL_COMMAND),
    );
    assert.equal(await launchBrowser(() => Promise.resolve('up'), {}), 'up');
  } finally {
    console.error = quiet;
  }
  assert.equal(INSTALL_COMMAND, 'ocx exec -g docs -- pnpm exec playwright-core install --with-deps chromium');
  assert.equal(LAUNCH_EXIT, 70);
});

test('assertions: four categories at 1 plus every budget', () => {
  const a = assertions();
  for (const c of CATEGORIES) assert.deepEqual(a[`categories:${c}`], ['error', { minScore: 1 }]);
  assert.equal(a['dom-size'][1].maxNumericValue, BUDGET.domElements);
  assert.equal(a['total-byte-weight'][1].maxNumericValue, BUDGET.totalBytes);
  assert.equal(a['resource-summary:script:size'][1].maxNumericValue, BUDGET.scriptBytes);
  assert.equal(a['resource-summary:document:size'][1].maxNumericValue, BUDGET.htmlBytes);
  assert.deepEqual(ASSERT_MATRIX[0].assertions, a);
});

test('pages: every built HTML file but 404, frag/ and the top-level api/, under the base path, sorted', () => {
  const dist = mkdtempSync(join(tmpdir(), 'lh-'));
  const built = [
    'index.html', '404.html', 'start/library/index.html', 'frag/x/index.html', 'pagefind/pagefind.js',
    'api/library/index.html', 'api/plugin/sh/ocx/gradle/OcxExec.html', 'reference/api/index.html',
  ];
  for (const f of built) {
    mkdirSync(join(dist, f, '..'), { recursive: true });
    writeFileSync(join(dist, f), '');
  }
  // Only the top-level api/ directory holds generated pages, which `apiPages` chooses from: a docs page of that name stays audited.
  assert.deepEqual(pages(dist), [`${BASE}`, `${BASE}reference/api/`, `${BASE}start/library/`]);
  assert.deepEqual(pages(dist, BASE, [`${BASE}api/library/`, `${BASE}api/`]), [`${BASE}`, `${BASE}api/`, `${BASE}api/library/`, `${BASE}reference/api/`, `${BASE}start/library/`]);
  assert.equal(BASE, '/integrations/java/');
  assert.throws(() => pages(join(dist, 'nope')), /missing dist/);
});

test('reports land under target/reports, which CI uploads', () => {
  const repo = join(import.meta.dirname, '..', '..');
  assert.equal(relative(repo, REPORTS), join('target', 'reports', 'lighthouse'));
});

// Ported from ocx-sh/website scripts/lighthouse.test.ts (vitest there, node:test here).
const root = mkdtempSync(join(tmpdir(), 'lh-key-'));
const put = (path, body) => {
  mkdirSync(dirname(join(root, path)), { recursive: true });
  writeFileSync(join(root, path), body);
};
put(
  'docs/p/index.html',
  '<link rel="stylesheet" href="/docs/_astro/a.css"><script type="module" src="/docs/_astro/m.js"></script>' +
    '<img src="../img.png" width="1" height="1"><a href="/docs/404.html">404</a><a href="/docs/q/">q</a>',
);
put('docs/_astro/a.css', '@font-face{src:url(./f.woff2)}');
put('docs/_astro/f.woff2', 'font');
put('docs/_astro/m.js', 'import"./c.js";const u=`/docs/_astro/lazy.js`;');
put('docs/_astro/c.js', 'chunk');
put('docs/_astro/lazy.js', 'lazy');
put('docs/img.png', 'png');
put('docs/404.html', 'other page');
put('docs/q/index.html', 'other page');
put('docs/_astro/unrelated.css', 'x{}');
const key = () => pageKey(root, '/docs/p/', 'salt');

test('pageKey changes when a file the page pulls in changes', () => {
  for (const path of ['docs/_astro/f.woff2', 'docs/_astro/c.js', 'docs/_astro/lazy.js', 'docs/img.png', 'docs/_astro/a.css']) {
    const was = key();
    put(path, `changed ${path} @font-face{src:url(./f.woff2)}`);
    assert.notEqual(key(), was, path);
  }
});

test('pageKey ignores files the page does not reference, other pages included', () => {
  const was = key();
  for (const path of ['docs/_astro/unrelated.css', 'docs/404.html', 'docs/q/index.html']) put(path, 'changed');
  assert.equal(key(), was);
});

test('pageKey changes with the salt and with the page itself', () => {
  const was = key();
  assert.notEqual(pageKey(root, '/docs/p/', 'other'), was);
  put('docs/p/index.html', 'changed');
  assert.notEqual(key(), was);
});

test('pageKey under a base path maps served paths onto the directory', () => {
  const base = '/b/';
  put('x/index.html', '<link href="/b/_astro/s.css"><link href="/other/o.css">');
  put('_astro/s.css', 'a{}');
  const k = () => pageKey(root, '/b/x/', 'salt', base);
  const was = k();
  put('_astro/s.css', 'b{}');
  assert.notEqual(k(), was);
});

test('pool runs every item once on at most n lanes, results in item order', async () => {
  let running = 0;
  let peak = 0;
  const lanes = new Set();
  const items = Array.from({ length: 10 }, (_, i) => i);
  const out = await pool(items, 3, async (item, lane) => {
    lanes.add(lane);
    peak = Math.max(peak, ++running);
    await new Promise((r) => setTimeout(r, (item % 3) * 5));
    running--;
    return item * 2;
  });
  assert.deepEqual(out, items.map((i) => i * 2));
  assert.equal(peak, 3);
  assert.deepEqual([...lanes].sort(), [0, 1, 2]);
});

test('pool starts no more lanes than items', async () => {
  const lanes = new Set();
  await pool(['a'], 4, (_, lane) => Promise.resolve(lanes.add(lane)));
  assert.deepEqual([...lanes], [0]);
});

test('laneCount: request, default, memory clamp, starved host', () => {
  const room = (lanes) => HEADROOM_BYTES + lanes * LANE_BYTES;
  assert.equal(laneCount(5, room(8)), 5);
  assert.equal(laneCount(NaN, room(8)), DEFAULT_LANES);
  assert.equal(laneCount(5, room(2) + 1), 2);
  assert.equal(laneCount(5, 0), 1);
});

const metrics = (score) => ({ score, fcp: 800, lcp: 1000, tbt: 50, cls: 0.01, si: 900 });
const pass = () => ({ failures: [], metrics: metrics(1) });
const fail = (...failures) => ({ failures, metrics: metrics(0.99) });

test('runMetrics reads the score and the five audits, rounded', () => {
  const num = (numericValue) => ({ numericValue });
  assert.deepEqual(
    runMetrics({
      categories: { performance: { score: 0.994 } },
      audits: {
        'first-contentful-paint': num(812.4),
        'largest-contentful-paint': num(1500.6),
        'total-blocking-time': num(0),
        'cumulative-layout-shift': num(0.01234),
        'speed-index': num(900),
      },
    }),
    { score: 0.99, fcp: 812, lcp: 1501, tbt: 0, cls: 0.012, si: 900 },
  );
  assert.equal(runMetrics({}).lcp, undefined);
});

test('judgedRun: the median run once retries ran, else the last run (crash included)', () => {
  const runs = [fail('a', 'b'), pass(), fail('a')];
  assert.equal(judgedRun({ path: '/', ms: 0, runs, median: 2 }), runs[2]);
  assert.equal(judgedRun({ path: '/', ms: 0, runs: [runs[0]] }), runs[0]);
  const crash = { failures: ['lighthouse error: boom'] };
  assert.equal(judgedRun({ path: '/', ms: 0, runs: [runs[0], crash] }), crash);
  assert.deepEqual(judgedRun({ path: '/', ms: 0, runs: [] }).failures, ['no run']);
});

test('cache: read, write, and pending skips only a recorded green key', () => {
  const dir = mkdtempSync(join(tmpdir(), 'lh-cache-'));
  const keys = new Map([['/a/', 'k1'], ['/b/', 'k2']]);
  assert.equal(cachedKey(dir, '/a/'), undefined);
  assert.deepEqual(pending(['/a/', '/b/'], keys, dir, false), ['/a/', '/b/']);
  storeKey(dir, '/a/', 'k1');
  assert.equal(cachedKey(dir, '/a/'), 'k1');
  assert.deepEqual(pending(['/a/', '/b/'], keys, dir, false), ['/b/']);
  assert.deepEqual(pending(['/a/', '/b/'], keys, dir, true), ['/a/', '/b/'], 'LH_NO_CACHE audits everything');
  keys.set('/a/', 'k1-changed');
  assert.deepEqual(pending(['/a/'], keys, dir, false), ['/a/'], 'a changed key audits again');
  rmSync(dir, { recursive: true });
});

test('requirePages: an empty list names the dist directory and the filter', () => {
  assert.deepEqual(requirePages(['/a/', '/b/'], '^/b'), ['/b/']);
  assert.throws(() => requirePages([], undefined, '/x/dist'), /no page to audit under \/x\/dist/);
  assert.throws(() => requirePages(['/a/'], '^/zzz', '/x/dist'), /--only=\^\/zzz/);
});

test('existingReports: a crashed run leaves no file and keeps the others at their own index', () => {
  const dir = mkdtempSync(join(tmpdir(), 'lh-rep-'));
  writeFileSync(join(dir, 'p-2.report.json'), '{"n":2}');
  writeFileSync(join(dir, 'p-3.report.json'), '{"n":3}');
  assert.deepEqual(existingReports(dir, 'p', 3), [
    { lhr: { n: 2 }, index: 1 },
    { lhr: { n: 3 }, index: 2 },
  ]);
  assert.deepEqual(existingReports(dir, 'p', 1), []);
  rmSync(dir, { recursive: true });
});

// The retry pass of one URL (runs 2 and 3) after a first run that `first` ('fail' or 'crash') ended. Run k writes
// report k unless it crashes; `fate` is the fate of runs 2 and 3. The median pick takes the last report.
async function retries(first, fate) {
  const dir = mkdtempSync(join(tmpdir(), 'lh-audit-'));
  if (first === 'fail') writeFileSync(join(dir, 'p-1.report.json'), '{"k":1}');
  const once = async (k) => {
    const f = fate[k - 2];
    if (f === 'crash') throw new Error(`boom ${k}`);
    writeFileSync(join(dir, `p-${k}.report.json`), JSON.stringify({ k }));
    return { failures: f === 'fail' ? [`budget ${k}`] : [] };
  };
  const pick = (last) => existingReports(dir, 'p', last).at(-1)?.index;
  const res = await auditRuns({ once, runs: 2, from: 2, pick });
  rmSync(dir, { recursive: true });
  const prior = { failures: [first === 'crash' ? 'boom 1' : 'budget 1'], ...(first === 'crash' ? { crash: true } : {}) };
  return { runs: [prior, ...res.runs], median: res.median };
}

for (const [name, first, fate, crashAt, median] of [
  ['first', 'crash', ['ok', 'ok'], 0, 2],
  ['middle', 'fail', ['crash', 'ok'], 1, 2],
  ['last', 'fail', ['ok', 'crash'], 2, 1],
]) {
  test(`auditRuns: a crashed ${name} run keeps its slot and the page is never green`, async () => {
    const r = await retries(first, fate);
    assert.equal(r.runs.length, 3);
    assert.equal(r.runs[crashAt].crash, true);
    assert.match(r.runs[crashAt].failures[0], new RegExp(`boom ${crashAt + 1}`));
    assert.equal(r.median, median, 'the last run with a report; run k sits at index k - 1');
    assert.equal(r.runs[r.median].crash, undefined);
    const verdict = judgedRun({ path: '/', ms: 0, ...r });
    assert.equal(verdict, r.runs[crashAt]);
    assert.ok(verdict.failures.length > 0);
  });
}

test('auditRuns: run 1 passing ends the loop; a clean retry pass judges the median run', async () => {
  const once = async () => ({ failures: [] });
  assert.equal((await auditRuns({ once, runs: 3, from: 1, pick: () => 0 })).runs.length, 1);
  const r = await retries('fail', ['ok', 'ok']);
  assert.equal(r.runs.length, 3);
  assert.equal(judgedRun({ path: '/', ms: 0, ...r }), r.runs[2]);
});

// ---- the sample of API pages (design section 6) ----

/** A data directory of minimal type files: `spec` maps a module to its types `{ id, kind?, enclosing?, extends? }`. */
function synth(spec) {
  const dir = mkdtempSync(join(tmpdir(), 'lh-api-'));
  for (const [module, types] of Object.entries(spec)) {
    mkdirSync(join(dir, module));
    const packages = new Map();
    for (const t of types) {
      const pkg = (t.enclosing ?? t.id).slice(0, (t.enclosing ?? t.id).lastIndexOf('.'));
      const name = t.id.slice(pkg.length + 1);
      writeFileSync(join(dir, module, `${t.id}.json`), JSON.stringify({
        schema: 1, module, package: pkg, id: t.id, name, kind: t.kind ?? 'CLASS',
        ...(t.enclosing ? { enclosing: t.enclosing } : {}),
        ...(t.extends ? { extends: [[{ t: t.extends, u: 'https://example.org/x' }]] } : {}),
      }));
      packages.set(pkg, [...(packages.get(pkg) ?? []), t.id]);
    }
    const listed = [...packages].sort().map(([name, ids]) => ({ name, types: ids.sort() }));
    writeFileSync(join(dir, module, 'index.json'), JSON.stringify({ schema: 1, module, packages: listed }));
  }
  return dir;
}

const urlOfType = (data, id) => {
  const t = data.types.get(id);
  return `${BASE}api/${t.module}/${t.package}/${t.name}/`;
};

/** A dist holding the page of every URL of the data, each with the HTML size `sizes` gives (default 100 bytes). */
function distOf(data, sizes = {}) {
  const dist = mkdtempSync(join(tmpdir(), 'lh-dist-'));
  const put = (url, size) => {
    const file = join(dist, url.slice(BASE.length), 'index.html');
    mkdirSync(dirname(file), { recursive: true });
    writeFileSync(file, 'x'.repeat(size));
  };
  put(`${BASE}api/`, 100);
  for (const m of data.modules) {
    put(`${BASE}api/${m.name}/`, 100);
    for (const p of m.packages) {
      put(`${BASE}api/${m.name}/${p.name}/`, 100);
      for (const t of p.types) put(urlOfType(data, t.id), sizes[t.id] ?? 100);
    }
  }
  return dist;
}

const lib = (id, extra = {}) => ({ id: `sh.x.${id}`, ...extra });
const many = Array.from({ length: 130 }, (_, i) => lib(`one.T${String(i).padStart(3, '0')}`));
const SPEC = {
  library: [
    ...many,
    lib('two.Face', { kind: 'INTERFACE' }),
    lib('two.Mode', { kind: 'ENUM' }),
    lib('two.Rec', { kind: 'RECORD' }),
    lib('two.Outer'),
    lib('two.Outer.Inner', { enclosing: 'sh.x.two.Outer' }),
    lib('two.BadThing', { extends: 'RuntimeException' }),
  ],
  plugin: [{ id: 'sh.y.gradle.Ext' }, { id: 'sh.y.gradle.Task' }, { id: 'sh.y.gradle.Spec', kind: 'INTERFACE' }],
};
const data = loadData(synth(SPEC));
const sizes = { 'sh.x.one.T007': 900, 'sh.x.one.T071': 800, 'sh.x.two.Outer': 700, 'sh.x.one.T090': 600 };
const dist = distOf(data, sizes);
const sample = apiPages(data, dist, BASE);
const has = (id) => sample.includes(urlOfType(data, id));

test('the sample holds the landing, every module and every package page', () => {
  for (const url of [`${BASE}api/`, `${BASE}api/library/`, `${BASE}api/plugin/`, `${BASE}api/library/sh.x.one/`, `${BASE}api/library/sh.x.two/`, `${BASE}api/plugin/sh.y.gradle/`]) {
    assert.ok(sample.includes(url), url);
  }
});

test('the sample holds every plugin type, the three largest pages, and nothing of the fourth', () => {
  for (const id of ['sh.y.gradle.Ext', 'sh.y.gradle.Task', 'sh.y.gradle.Spec']) assert.ok(has(id), id);
  for (const id of ['sh.x.one.T007', 'sh.x.one.T071', 'sh.x.two.Outer']) assert.ok(has(id), id);
  assert.ok(!has('sh.x.one.T090'), 'the fourth largest is not sampled');
});

test('the sample holds one page per kind, one nested type and one exception', () => {
  for (const id of ['sh.x.two.Face', 'sh.x.two.Mode', 'sh.x.two.Rec', 'sh.x.two.Outer.Inner', 'sh.x.two.BadThing']) assert.ok(has(id), id);
  assert.ok(has('sh.x.one.T000'), 'the first class is the page of its kind');
});

test('the sample holds every 50th library type in sorted order and no other class page', () => {
  const ids = [...data.modules.find((m) => m.name === 'library').packages.flatMap((p) => p.types.map((t) => t.id))].sort();
  for (let i = 0; i < ids.length; i += 50) assert.ok(sample.includes(urlOfType(data, ids[i])), ids[i]);
  assert.ok(!has('sh.x.one.T003') && !has('sh.x.one.T120'));
  assert.deepEqual(sample, [...new Set(sample)].sort());
});

test('a page of a new kind enters the sample by itself', () => {
  const without = { ...SPEC, library: SPEC.library.filter((t) => t.kind !== 'INTERFACE') };
  const old = loadData(synth(without));
  assert.ok(!apiPages(old, distOf(old), BASE).some((u) => u.endsWith('/Face/')));
  assert.ok(sample.some((u) => u.endsWith('/Face/')));
});

test('LH_API=all audits every API page', () => {
  const all = apiPages(data, dist, BASE, { all: true });
  assert.equal(all.length, 1 + 2 + 3 + data.types.size);
  assert.ok(all.length > sample.length);
  for (const url of sample) assert.ok(all.includes(url), url);
});

test('an API page of the data that the build does not hold is named', () => {
  const partial = distOf(data, sizes);
  rmSync(join(partial, 'api/library/sh.x.one/T000'), { recursive: true });
  assert.throws(() => apiPages(data, partial, BASE), /api\/library\/sh\.x\.one\/T000\/.*not in the build/);
});

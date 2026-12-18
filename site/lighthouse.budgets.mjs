/**
 * Lighthouse budgets and page discovery for `task docs:lighthouse` (scripts/lighthouse.mjs).
 * Trimmed from ocx-sh/website `tests/budgets.mjs` (`content` class): a value here never goes above
 * the website's, and only goes down. A value goes up, to at most the website's, only with a written reason. Sizes are bytes as Lighthouse measures them (transfer size).
 */
import { existsSync, readdirSync, statSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { API_ROOT, BASE as API_BASE, loadData, moduleUrl, packageUrl, typeUrl } from './api/data.mjs';

const KB = 1024;

/** Where the site is mounted (astro.config.mjs `base`). */
export const BASE = '/integrations/java/';

/** Built output served by `astro preview`. */
export const DIST = fileURLToPath(new URL('./dist/', import.meta.url));

export const BUDGET = {
  /** Every page's HTML (website HTML_GZ_MAX: one TCP initial window). */
  htmlBytes: 14_200,
  /** Scripts before any interaction (website `content.preJsGz`). */
  scriptBytes: 11 * KB,
  /** Whole page weight (website `content.totalBytes`). */
  totalBytes: 147 * KB,
  /**
   * DOM elements (website `content.domElements`). 925 since 2026-12-18: the website's own `content` value
   * (925 since 2026-11-13), which the theme skill's table still lists as 800. A code frame costs about 12 elements
   * a line, so the guides with three languages per example need it. No page has a cap above it.
   */
  domElements: 925,
};

/**
 * Per-page script caps, by served path. 2026-12-18: the two pages that embed a Terminal measure 11,590 B of
 * script, 326 B over `BUDGET.scriptBytes`: the Terminal player chunk, which the outline script shares, so the page
 * cannot shed it. The cap is the measurement rounded up to the next 0.5 KiB (12 KiB) so one more request trips it.
 * The website gives its own Terminal page 13.5 KiB (`PRE_JS_VISIBLE`); this stays below that.
 */
export const SCRIPT_CAPS = {
  [`${BASE}start/library/`]: 12 * KB,
  [`${BASE}start/plugin/`]: 12 * KB,
};

export const CATEGORIES = ['performance', 'accessibility', 'best-practices', 'seo'];

/** The four categories at 1, with no budget: all a generated API page is held to. */
export function categoryAssertions() {
  return Object.fromEntries(CATEGORIES.map((c) => [`categories:${c}`, ['error', { minScore: 1 }]]));
}

/** lhci assertions: all four categories at 1, plus the budgets above. */
export function assertions(budget = BUDGET) {
  return {
    ...categoryAssertions(),
    'resource-summary:document:size': ['error', { maxNumericValue: budget.htmlBytes }],
    'resource-summary:script:size': ['error', { maxNumericValue: budget.scriptBytes }],
    'total-byte-weight': ['error', { maxNumericValue: budget.totalBytes }],
    'dom-size': ['error', { maxNumericValue: budget.domElements }],
  };
}

const reEscape = (/** @type {string} */ s) => s.replace(/[.*+?^${}()|[\]\\/]/g, '\\$&');

/** The URLs of the generated API pages, which only the entry of `assertMatrix` for them may judge. */
const API_URL = `https?://[^/]+${reEscape(BASE)}api/`;

/**
 * lhci assertion matrix. lhci applies every entry whose pattern matches, so the entries are exclusive: one for the
 * generated API pages, one per capped page with its own script ceiling, and one for every other page.
 *
 * The API entry holds the four categories and no budget: no HTML, script, weight or DOM ceiling. That is the owner's
 * rule for generated API pages, and it goes against the theme guidance to split a long generated page instead of
 * raising a cap (`ErrorDetail` alone has 586 fields). The categories are the whole gate there, so they never go down,
 * and lighthouse.test.mjs pins both halves. Guide pages keep every budget.
 * @param {typeof BUDGET} [budget]
 * @param {Record<string, number>} [caps]
 */
export function assertMatrix(budget = BUDGET, caps = SCRIPT_CAPS) {
  const paths = Object.keys(caps);
  const notApi = `(?!${API_URL})`;
  return [
    {
      matchingUrlPattern: paths.length ? `^${notApi}(?!.*(?:${paths.map(reEscape).join('|')})$)` : `^${notApi}`,
      assertions: assertions(budget),
    },
    ...paths.map((path) => ({
      matchingUrlPattern: `${reEscape(path)}$`,
      assertions: assertions({ ...budget, scriptBytes: /** @type {number} */ (caps[path]) }),
    })),
    { matchingUrlPattern: `^${API_URL}`, assertions: categoryAssertions() },
  ];
}

/**
 * Every HTML page of the build as a sorted URL path under `base` (`index.html` -> base,
 * `x/index.html` -> `base x/`), except the 404 page, the noindex frag/ fragments (C-415) and the generated pages under
 * the top-level api/, which `apiPages` chooses from. `api` is that choice, merged into the list.
 * @param {string} [dist]
 * @param {string} [base]
 * @param {string[]} [api]
 * @returns {string[]}
 */
export function pages(dist = DIST, base = BASE, api = []) {
  if (!existsSync(dist)) throw new Error(`missing dist: ${dist}`);
  return readdirSync(dist, { recursive: true, encoding: 'utf8' })
    .map((f) => f.split('\\').join('/'))
    // frag/ pages are noindex Deferred fragments, 404 is no page of the IA and api/ is generated: `api` names the ones audited.
    .filter((f) => f.endsWith('.html') && f !== '404.html' && !/(?:^|\/)frag\//.test(f) && !f.startsWith('api/'))
    .map((f) => base + f.replace(/(?:^|\/)index\.html$/, (m) => (m.startsWith('/') ? '/' : '')))
    .concat(api)
    .sort();
}

/** One in this many library types is sampled, in sorted order. */
const EVERY = 50;
/** The largest built pages of the library that the sample always holds. */
const LARGEST = 3;
const THROWABLE = /(?:Exception|Error|Throwable)$/;

const tokenText = (/** @type {Array<string | {t: string}>} */ tokens) => tokens.map((t) => (typeof t === 'string' ? t : t.t)).join('');
const isException = (/** @type {any} */ t) =>
  t.kind === 'CLASS' && (THROWABLE.test(t.name.split('.').at(-1)) || t.extends.some((/** @type {any} */ e) => THROWABLE.test(tokenText(e))));

/**
 * The API pages to audit, as served paths under `base`, sorted. By rule, from the data and the built sizes, so a new
 * kind or a new largest page enters by itself: the landing, every module and package page; every type of the plugin
 * module; of the other modules the `LARGEST` pages by built HTML, the first page of each kind, the first nested
 * type, the first exception and every `EVERY`th type in sorted order. `all` takes every API page instead
 * (`LH_API=all`). A page the data names and the build lacks throws: `check-api` owns that, this must not skip it.
 * @param {ReturnType<typeof loadData>} [data]
 * @param {string} [dist]
 * @param {string} [base]
 * @param {{all?: boolean}} [options]
 * @returns {string[]}
 */
export function apiPages(data = loadData(), dist = DIST, base = BASE, { all = false } = {}) {
  const served = (/** @type {string} */ url) => base + url.slice(API_BASE.length);
  const file = (/** @type {string} */ url) => join(dist, url.slice(API_BASE.length), 'index.html');
  const size = (/** @type {string} */ url) => {
    if (!existsSync(file(url))) throw new Error(`${served(url)}: an API page of the data that is not in the build`);
    return statSync(file(url)).size;
  };
  const urls = new Set([API_ROOT]);
  const own = [];
  for (const m of data.modules) {
    urls.add(moduleUrl(m.name, data));
    for (const p of m.packages) {
      urls.add(packageUrl(m.name, p.name, data));
      for (const t of p.types) {
        if (all || m.name === 'plugin') urls.add(typeUrl(t.id, data));
        else own.push(t);
      }
    }
  }
  if (!all) {
    const types = own.sort((a, b) => (a.id < b.id ? -1 : 1));
    const first = (/** @type {(t: any) => boolean} */ keep) => types.find(keep);
    const picks = [
      ...[...types].sort((a, b) => size(typeUrl(b.id, data)) - size(typeUrl(a.id, data)) || (a.id < b.id ? -1 : 1)).slice(0, LARGEST),
      ...['CLASS', 'INTERFACE', 'ENUM', 'RECORD'].map((kind) => first((t) => t.kind === kind)),
      first((t) => t.enclosing !== undefined),
      first(isException),
      ...types.filter((_, i) => i % EVERY === 0),
    ];
    for (const t of picks) if (t) urls.add(typeUrl(t.id, data));
  }
  for (const url of urls) size(url);
  return [...urls].map(served).sort();
}

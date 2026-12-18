/**
 * Lighthouse budgets and page discovery for `task docs:lighthouse` (scripts/lighthouse.mjs).
 * Trimmed from ocx-sh/website `tests/budgets.mjs` (`content` class): a value here never goes above
 * the website's, and only goes down. A value goes up, to at most the website's, only with a written reason. Sizes are bytes as Lighthouse measures them (transfer size).
 */
import { existsSync, readdirSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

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

/** lhci assertions: all four categories at 1, plus the budgets above. */
export function assertions(budget = BUDGET) {
  return {
    ...Object.fromEntries(CATEGORIES.map((c) => [`categories:${c}`, ['error', { minScore: 1 }]])),
    'resource-summary:document:size': ['error', { maxNumericValue: budget.htmlBytes }],
    'resource-summary:script:size': ['error', { maxNumericValue: budget.scriptBytes }],
    'total-byte-weight': ['error', { maxNumericValue: budget.totalBytes }],
    'dom-size': ['error', { maxNumericValue: budget.domElements }],
  };
}

const reEscape = (/** @type {string} */ s) => s.replace(/[.*+?^${}()|[\]\\/]/g, '\\$&');

/**
 * lhci assertion matrix. lhci applies every entry whose pattern matches, so the entries are exclusive: one per
 * capped page with its own script ceiling, and one for every other page.
 * @param {typeof BUDGET} [budget]
 * @param {Record<string, number>} [caps]
 */
export function assertMatrix(budget = BUDGET, caps = SCRIPT_CAPS) {
  const paths = Object.keys(caps);
  return [
    { matchingUrlPattern: paths.length ? `^(?!.*(?:${paths.map(reEscape).join('|')})$)` : '.*', assertions: assertions(budget) },
    ...paths.map((path) => ({
      matchingUrlPattern: `${reEscape(path)}$`,
      assertions: assertions({ ...budget, scriptBytes: /** @type {number} */ (caps[path]) }),
    })),
  ];
}

/**
 * Every HTML page of the build as a sorted URL path under `base` (`index.html` -> base,
 * `x/index.html` -> `base x/`), except the 404 page, the noindex frag/ fragments (C-415) and the Javadoc under api/.
 * @param {string} [dist]
 * @param {string} [base]
 * @returns {string[]}
 */
export function pages(dist = DIST, base = BASE) {
  if (!existsSync(dist)) throw new Error(`missing dist: ${dist}`);
  return readdirSync(dist, { recursive: true, encoding: 'utf8' })
    .map((f) => f.split('\\').join('/'))
    // frag/ pages are noindex Deferred fragments, 404 is no page of the IA and api/ is generated Javadoc: none is audited.
    .filter((f) => f.endsWith('.html') && f !== '404.html' && !/(?:^|\/)frag\//.test(f) && !f.startsWith('api/'))
    .map((f) => base + f.replace(/(?:^|\/)index\.html$/, (m) => (m.startsWith('/') ? '/' : '')))
    .sort();
}

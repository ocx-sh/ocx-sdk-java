// The structural check of the built API pages (design section 6): every data type has exactly one page and every page
// has data, and each page has one h1, unique ids, no data-ref left over and no link without a target. Runs over `dist`,
// appended to `pnpm check`; the Lighthouse sample only covers some pages, this covers all of them.
import { existsSync, readFileSync, readdirSync } from 'node:fs';
import { join, relative, sep } from 'node:path';
import { pathToFileURL } from 'node:url';
import { optionalData } from '../api/pages.mjs';

const OPEN_TAG = /<([A-Za-z][A-Za-z0-9-]*)((?:\s+[^\s=>/"']+(?:\s*=\s*(?:"[^"]*"|'[^']*'|[^\s"'>]+))?)*)\s*\/?>/g;
const ATTRIBUTE = /([^\s=>/"']+)(?:\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'>]+)))?/g;
// Comments, scripts and styles hold text that looks like tags and never is one.
const INERT = /<!--[\s\S]*?-->|<(script|style)\b[\s\S]*?<\/\1\s*>/gi;

/** What the structure check needs from one page: the h1 count, every id, every data-ref and the links with no href. */
export function scanPage(html) {
  const page = { h1: 0, ids: [], dataRefs: 0, linksWithoutHref: 0 };
  for (const [, name, attributes] of html.replace(INERT, '').matchAll(OPEN_TAG)) {
    const attrs = new Map([...attributes.matchAll(ATTRIBUTE)].map((m) => [m[1].toLowerCase(), m[2] ?? m[3] ?? m[4] ?? '']));
    if (name.toLowerCase() === 'h1') page.h1 += 1;
    if (attrs.has('id')) page.ids.push(attrs.get('id'));
    if (attrs.has('data-ref')) page.dataRefs += 1;
    if (name.toLowerCase() === 'a' && !attrs.has('href')) page.linksWithoutHref += 1;
  }
  return page;
}

/** Pages the data asks for, as `api/...` directory paths: landing, modules, packages and types. */
export function expectedPages(data) {
  const pages = new Set(['api']);
  for (const m of data.modules) {
    pages.add(`api/${m.name}`);
    for (const p of m.packages) {
      pages.add(`api/${m.name}/${p.name}`);
      for (const t of p.types) pages.add(`api/${m.name}/${p.name}/${t.name}`);
    }
  }
  return pages;
}

function* pagesUnder(dir, root) {
  for (const e of readdirSync(dir, { withFileTypes: true })) {
    const path = join(dir, e.name);
    if (e.isDirectory()) yield* pagesUnder(path, root);
    else if (e.name === 'index.html') yield relative(root, dir).split(sep).join('/');
  }
}

/** Findings, one line each, for the built site in `dist` against the loaded `data`. Empty when the pages are sound. */
export function checkApi(dist, data) {
  const findings = [];
  const apiDir = join(dist, 'api');
  const built = existsSync(apiDir) ? new Set(pagesUnder(apiDir, dist)) : new Set();
  const expected = expectedPages(data);
  for (const page of [...expected].sort()) if (!built.has(page)) findings.push(`${page}/: no built page for data of this name`);
  for (const page of [...built].sort()) if (!expected.has(page)) findings.push(`${page}/: built page with no data`);
  for (const page of [...built].filter((p) => expected.has(p)).sort()) {
    const scan = scanPage(readFileSync(join(dist, page, 'index.html'), 'utf8'));
    if (scan.h1 !== 1) findings.push(`${page}/: ${scan.h1} h1 elements, expected 1`);
    const seen = new Set();
    for (const id of scan.ids) {
      if (seen.has(id)) findings.push(`${page}/: id "${id}" is used twice`);
      seen.add(id);
    }
    if (scan.dataRefs > 0) findings.push(`${page}/: ${scan.dataRefs} data-ref attribute(s) left in the page`);
    if (scan.linksWithoutHref > 0) findings.push(`${page}/: ${scan.linksWithoutHref} link(s) with no href`);
  }
  return findings;
}

function main(argv) {
  const dist = argv.includes('--dist') ? argv[argv.indexOf('--dist') + 1] : 'dist';
  const data = optionalData();
  if (!data) {
    console.log('check-api: no API data, nothing to check');
    return 0;
  }
  const findings = checkApi(dist, data);
  for (const f of findings) console.error(`check-api: ${f}`);
  if (findings.length === 0) console.log(`check-api: ${expectedPages(data).size} API pages ok`);
  return findings.length === 0 ? 0 : 1;
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) process.exit(main(process.argv.slice(2)));

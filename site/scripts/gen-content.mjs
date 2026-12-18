// Generates site/src/content/docs from ../docs and the Markdown twins and llms.txt into site/public.
// docs/ stays the source of truth (the docs gate and the example binding read it); nothing here edits it.
import { existsSync, mkdirSync, readFileSync, readdirSync, rmSync, writeFileSync } from 'node:fs';
import { dirname, join, posix, relative } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadData, pageUrl, twinUrl } from '../api/data.mjs';
import { writeApiTwins } from './api-twin.mjs';

export const BASE = '/integrations/java/';
const PAGE = /\.mdx?$/;

const walk = (dir, keep) =>
  readdirSync(dir, { withFileTypes: true }).flatMap((e) =>
    e.isDirectory() ? walk(join(dir, e.name), keep) : keep(e.name) ? [join(dir, e.name)] : [],
  );

/** docs-relative page path -> directory-style URL path ("start/library/", "" for the index). */
export const urlOf = (rel) => rel.replace(/(^|\/)index\.mdx?$/, '$1').replace(PAGE, '/').replace(/^\.\/$/, '');

/** docs-relative page path -> slug without extension ("start/library", "index"). */
const slugOf = (rel) => rel.replace(PAGE, '');

const DECLARATION = /^(?:<!-- doc_(?:type|tier): [\w-]+ -->|\{\/\* doc_(?:type|tier): [\w-]+ \*\/\})[ \t]*\n/gm;
const FENCE = /^(\s*)(`{3,}|~{3,})/;
const KEY_LINE = /^\s*(?:\/\/|#) doc: [\w.-]+\s*$/;
const MARKER_LINE = /^\s*\/\/ doc-(?:begin|end)\s*$/;

/** Maps the lines outside fences with `fn`; inside a fence drops the key line and the doc-begin and doc-end markers. */
function eachLine(body, fn) {
  let fence = null;
  let first = false;
  const out = [];
  for (const line of body.split('\n')) {
    const m = FENCE.exec(line);
    if (!fence && m) {
      fence = m[2];
      first = true;
      out.push(line);
    } else if (fence) {
      const closes = m && m[2][0] === fence[0] && m[2].length >= fence.length && line.trim() === m[2];
      if (closes) {
        fence = null;
        out.push(line);
      } else {
        const drop = (first && KEY_LINE.test(line)) || MARKER_LINE.test(line);
        first = false;
        if (!drop) out.push(line);
      }
    } else {
      out.push(fn(line));
    }
  }
  return out.join('\n');
}

const stripCode = (s) => s.replace(/`/g, '').replace(/\s*\{#[\w-]+\}$/, '');

/** Splits a source page into its title, its body (declarations, H1, key lines and markers removed) and its summary. */
export function parsePage(rel, src) {
  let body = src.replace(DECLARATION, '').replace(/^\n+/, '');
  const h1 = /^# (.+)\n/m.exec(body);
  const title = h1 ? stripCode(h1[1]) : rel;
  if (h1) body = body.replace(h1[0], '').replace(/^\n+/, '');
  body = eachLine(body, (l) => l);
  const para = body.split(/\n\s*\n/).find((p) => p.trim() && !/^(?:#|import |<|\{\/\*|```|- |\d+\. )/.test(p.trim()));
  const summary = (para ?? '').replace(/\s+/g, ' ').replace(/\[([^\]]+)\]\([^)]*\)/g, '$1').replace(/[`*]/g, '').trim();
  return { title, body, summary };
}

/** Rewrites relative links to .md and .mdx pages; `to` maps a target slug path to the new link target. */
function rewriteLinks(body, rel, to) {
  return eachLine(body, (line) =>
    line.replace(/\]\(((?!https?:|mailto:|#|\/)[^)\s]+?\.mdx?)(#[^)\s]*)?\)/g, (_, target, frag = '') => {
      const abs = posix.normalize(posix.join(posix.dirname(rel), target));
      return `](${to(abs)}${frag})`;
    }),
  );
}

const API_LINK = /\]\(api:([^)\s]+)\)/g;

/**
 * Rewrites `[text](api:<type id>[#<member id>])`, or `api:<package>` and `api:<module>`, outside fences. `to` maps the resolved reference to the new target
 * and throws on an unknown type or member, which this names with the page and the link: a dead API link fails the build.
 */
function rewriteApiLinks(body, rel, to) {
  return eachLine(body, (line) =>
    line.replace(API_LINK, (_, ref) => {
      try {
        return `](${to(ref)})`;
      } catch (error) {
        throw new Error(`${rel}: link api:${ref}: ${error.message}`);
      }
    }),
  );
}

/** Body of a page for the site: directory-style links, and the API links as site URLs relative to the page. */
export function siteBody(rel, body, data) {
  const from = posix.join('/', urlOf(rel));
  const pages = rewriteLinks(body, rel, (abs) => `${posix.relative(from, posix.join('/', urlOf(abs))) || '.'}/`);
  return rewriteApiLinks(pages, rel, (ref) => {
    const [target, member] = pageUrl(ref, data).slice(BASE.length - 1).split('#');
    return `${posix.relative(from, target)}/${member === undefined ? '' : `#${member}`}`;
  });
}

const TAB_ITEM = /^\s*<TabItem\s[^>]*?\blabel=(?:"([^"]*)"|'([^']*)')[^>]*>\s*$/;
const TAB_WRAP = /^\s*<\/?(?:Tabs(?:\s[^>]*)?|\/TabItem)>\s*$/;

/** A line mapper for `eachLine`: a TabItem becomes its label as a heading (a bold line below H5), Tabs wrappers go. */
function tabLines() {
  let level = 1; // the twin opens with the page title, an H1
  return (line) => {
    const h = /^(#{1,6})\s/.exec(line);
    if (h) level = h[1].length;
    const tab = TAB_ITEM.exec(line);
    if (tab) return level < 6 ? `${'#'.repeat(level + 1)} ${tab[1] ?? tab[2]}` : `**${tab[1] ?? tab[2]}**`;
    return TAB_WRAP.test(line) ? '' : line;
  };
}

/** Plain Markdown twin: no import lines, no component tags, no JSX comments; links point at the other twins. */
export function twinBody(rel, title, body, data) {
  let text = eachLine(body, tabLines());
  text = text
    .split('\n')
    .filter((l) => !/^import\s.+from\s.+;?\s*$/.test(l) && !/^\s*\{\/\*.*\*\/\}\s*$/.test(l))
    .join('\n')
    .replace(/^<[A-Z][\w.]*(?:\s[^>]*?)?\/>[ \t]*$/gm, '')
    .replace(/^<([A-Z][\w.]*)(?:\s[^>]*)?>[\s\S]*?^<\/\1>[ \t]*$/gm, '');
  const here = posix.dirname(`${slugOf(rel)}.md`);
  text = rewriteLinks(text, rel, (abs) => posix.relative(here, `${slugOf(abs)}.md`));
  text = rewriteApiLinks(text, rel, (ref) => posix.relative(`/${here}`, twinUrl(ref, data).slice(BASE.length - 1)));
  return `# ${title}\n\n${text.replace(/\n{3,}/g, '\n\n').trim()}\n`;
}

const SECTIONS = [
  ['Start', ['index', 'start']],
  ['Library guides', ['library']],
  ['Plugin guides', ['plugin']],
  ['Integration', ['ci']],
  ['Concepts', ['concepts']],
  ['Reference', ['reference']],
  ['Troubleshooting', ['troubleshooting']],
];

/** llms.txt in the spec shape: `# title`, a `> ` summary, `## ` sections of links. */
export function llmsText(pages, base, api = []) {
  const lines = ['# ocx-sdk-java', '', '> Java SDK for ocx and the sh.ocx Gradle plugin: typed calls from JVM programs and pinned tools in a Gradle build.', ''];
  for (const [label, dirs] of SECTIONS) {
    if (label === 'Troubleshooting' && api.length) {
      lines.push('## API', '');
      for (const t of api) lines.push(`- [${t.title}](${base}${t.path})${t.summary ? `: ${t.summary}` : ''}`);
      lines.push('');
    }
    const own = pages.filter((p) => dirs.includes(p.slug.split('/')[0])).sort((a, b) => a.slug.localeCompare(b.slug));
    if (!own.length) continue;
    lines.push(`## ${label}`, '');
    for (const p of own) lines.push(`- [${p.title}](${base}${p.slug}.md)${p.summary ? `: ${p.summary}` : ''}`);
    lines.push('');
  }
  return `${lines.join('\n').trimEnd()}\n`;
}

const NOT_FOUND = (base) => `---
title: Not Found
description: The page you are looking for does not exist.
---

The page does not exist. It may have moved, or the link that brought you here may have a typo.

- Start again from the [home page](${base}).
- Use the search in the header to find the topic by name.
- Check the address for a missing or extra trailing slash.
`;

/**
 * Writes the content collection under `out`, the twins (the API ones included) and llms.txt under `pub`. Returns the
 * page list of the guides. `data` is the loaded API data: a guide may link it, and its pages get twins.
 */
export function generate({ docs, out, pub, base = BASE, data = loadData() }) {
  rmSync(out, { recursive: true, force: true });
  if (existsSync(pub)) for (const f of walk(pub, (n) => n.endsWith('.md'))) rmSync(f);
  rmSync(join(pub, 'llms.txt'), { force: true });
  const pages = [];
  for (const abs of walk(docs, (n) => PAGE.test(n))) {
    const rel = relative(docs, abs).split('\\').join('/');
    const { title, body, summary } = parsePage(rel, readFileSync(abs, 'utf8'));
    const file = join(out, rel);
    mkdirSync(dirname(file), { recursive: true });
    writeFileSync(file, `---\ntitle: ${JSON.stringify(title)}\n---\n\n${siteBody(rel, body, data).trimEnd()}\n`);
    const twin = join(pub, `${slugOf(rel)}.md`);
    mkdirSync(dirname(twin), { recursive: true });
    writeFileSync(twin, twinBody(rel, title, body, data));
    pages.push({ slug: slugOf(rel), title, summary });
  }
  writeFileSync(join(out, '404.md'), NOT_FOUND(base));
  writeFileSync(join(pub, 'llms.txt'), llmsText(pages, base, writeApiTwins(data, pub)));
  return pages;
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const site = fileURLToPath(new URL('../', import.meta.url));
  generate({ docs: join(site, '../docs'), out: join(site, 'src/content/docs'), pub: join(site, 'public') });
}

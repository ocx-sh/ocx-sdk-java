// Markdown twins of the API pages (design sections 4 and 6): one text file per page, for readers that take no HTML.
// Signatures are built from the tokens of the data; doc text comes from the HTML fragments, which only ever hold the
// elements of the allow-list, so the converter below knows exactly those and refuses any other.
import { mkdirSync, writeFileSync } from 'node:fs';
import { dirname, join, posix } from 'node:path';
import { API_ROOT, BASE, checkFragment, loadData, moduleUrl, packageUrl, twinOf, twinUrl, typeUrl } from '../api/data.mjs';
import { moduleLabel } from '../api/pages.mjs';

/** A constants or fields group above this size is a table of name and summary, as on the page. */
const TABLE_ABOVE = 20;
const GROUPS = [
  ['constants', 'Constants'],
  ['fields', 'Fields'],
  ['constructors', 'Constructors'],
  ['methods', 'Methods'],
];
const KEYWORD = { CLASS: 'class', INTERFACE: 'interface', ENUM: 'enum', RECORD: 'record' };
// Modifiers javac reports for a kind that the keyword already says, so `public final enum` never reaches a fence.
const IMPLIED = { INTERFACE: ['abstract', 'static'], ENUM: ['final', 'static'], RECORD: ['final'] };

// ---- HTML fragment to Markdown ----

const NAMED = { amp: '&', lt: '<', gt: '>', quot: '"', apos: "'", nbsp: ' ', copy: '©', reg: '®', ndash: '–', mdash: '—', hellip: '…', rarr: '→', larr: '←' };
const decode = (s) =>
  s.replace(/&(#x[0-9a-f]+|#\d+|[A-Za-z0-9]+);/gi, (all, body) => {
    if (body[0] !== '#') return NAMED[body.toLowerCase()] ?? all;
    const code = body[1].toLowerCase() === 'x' ? Number.parseInt(body.slice(2), 16) : Number(body.slice(1));
    return code > 0 && code <= 0x10ffff ? String.fromCodePoint(code) : all;
  });
// Text a Markdown reader would take for markup; a bare `<` would read as an HTML tag.
const escape = (s) => s.replace(/[\\`*[\]<>]/g, '\\$&');

const TAG = /<(\/?)([A-Za-z][A-Za-z0-9]*)((?:\s+[A-Za-z][A-Za-z-]*="[^"<>]*")*)\s*>/g;
const VOID = new Set(['br', 'hr']);
const BLOCK = new Set(['p', 'ul', 'ol', 'dl', 'pre', 'table', 'blockquote', 'hr']);
// An element that an open sibling of the same family ends, and the element that stops the search for that sibling.
const SIBLING = { li: ['li', ['ul', 'ol']], dt: ['dt dd', ['dl']], dd: ['dt dd', ['dl']], td: ['td th', ['tr']], th: ['td th', ['tr']], tr: ['tr', ['table', 'thead', 'tbody']] };

/** The element tree of a fragment. A fragment may leave `p`, `li`, `dt`, `dd`, `tr`, `td` open; HTML closes them. */
function parse(html) {
  const root = { tag: '', attrs: {}, kids: [] };
  const stack = [root];
  const open = (tag) => stack.findLastIndex((n) => n.tag === tag);
  const closeSibling = (tag) => {
    const [names, stop] = SIBLING[tag];
    for (let i = stack.length - 1; i > 0 && !stop.includes(stack[i].tag); i--) {
      if (names.split(' ').includes(stack[i].tag)) return void (stack.length = i);
    }
  };
  let at = 0;
  for (const m of html.matchAll(TAG)) {
    if (m.index > at) stack.at(-1).kids.push(html.slice(at, m.index));
    at = m.index + m[0].length;
    const [, slash, raw, attributes] = m;
    const tag = raw.toLowerCase();
    if (slash) {
      const i = open(tag);
      if (i > 0) stack.length = i;
      continue;
    }
    if (tag in SIBLING) closeSibling(tag);
    if (BLOCK.has(tag) && stack.at(-1).tag === 'p') stack.pop();
    const node = { tag, attrs: Object.fromEntries([...attributes.matchAll(/([A-Za-z-]+)="([^"]*)"/g)].map((a) => [a[1], a[2]])), kids: [] };
    stack.at(-1).kids.push(node);
    if (!VOID.has(tag)) stack.push(node);
  }
  if (at < html.length) stack.at(-1).kids.push(html.slice(at));
  return root;
}

const textOf = (node) => (typeof node === 'string' ? decode(node) : node.kids.map(textOf).join(''));
const collapse = (s) => s.replace(/\s+/g, ' ');
const code = (s) => {
  const text = collapse(s).trim();
  return text.includes('`') ? `\`\` ${text} \`\`` : `\`${text}\``;
};

/** Path of a twin as a link target seen from the twin at `from`; both are paths under the site base. */
const link = (from, url) => posix.relative(posix.dirname(`/${from}`), url.slice(BASE.length - 1));

// A decoded href may hold `)` or a space, which would end the Markdown link early and start a second one.
const safeTarget = (s) => s.replace(/[()<>\\\s]/g, (c) => `%${c.charCodeAt(0).toString(16).toUpperCase().padStart(2, '0')}`);

// An in-page `#` link has no anchor in a twin, and an `a` with no target is only its text.
function anchor(n, ctx, text) {
  const ref = n.attrs['data-ref'];
  const target = ref !== undefined ? link(ctx.from, twinUrl(ref, ctx.data)) : n.attrs.href && safeTarget(decode(n.attrs.href));
  return target && !target.startsWith('#') ? `[${text}](${target})` : text;
}

function inline(nodes, ctx) {
  return nodes
    .map((n) => {
      if (typeof n === 'string') return escape(collapse(decode(n)));
      const inner = () => inline(n.kids, ctx);
      switch (n.tag) {
        // `{@link}` writes <code><a>label</a></code>: the link wraps the code span, not the other way round.
        case 'code': case 'kbd': case 'var': case 'samp':
          return n.kids.length === 1 && n.kids[0].tag === 'a' ? anchor(n.kids[0], ctx, code(textOf(n))) : code(textOf(n));
        case 'em': case 'i': return `*${inner()}*`;
        case 'strong': case 'b': return `**${inner()}**`;
        case 'sup': return `^${inner()}`;
        case 'br': return '  \n';
        case 'a': return anchor(n, ctx, inner());
        default: return inner();
      }
    })
    .join('');
}

const cell = (md) => md.replace(/\s*\n\s*/g, ' ').replace(/\|/g, '\\|').trim();
const indent = (text, pad) => text.split('\n').map((l, i) => (i === 0 || !l ? l : pad + l)).join('\n');

function blocks(nodes, ctx) {
  const out = [];
  let run = [];
  const flush = () => {
    const text = inline(run, ctx).trim();
    if (text) out.push(text);
    run = [];
  };
  for (const n of nodes) {
    if (typeof n === 'string' || !BLOCK.has(n.tag)) {
      run.push(n);
      continue;
    }
    flush();
    out.push(...block(n, ctx));
  }
  flush();
  return out;
}

function block(n, ctx) {
  switch (n.tag) {
    case 'p': return blocks(n.kids, ctx);
    case 'hr': return ['---'];
    case 'pre': return [`\`\`\`\n${textOf(n).replace(/^\n+|\s+$/g, '')}\n\`\`\``];
    case 'blockquote': return [blocks(n.kids, ctx).join('\n\n').replace(/^/gm, '> ')];
    case 'ul': case 'ol': {
      const items = n.kids.filter((k) => typeof k !== 'string' && k.tag === 'li');
      return [items.map((li, i) => {
        const marker = n.tag === 'ul' ? '- ' : `${i + 1}. `;
        return marker + indent(blocks(li.kids, ctx).join('\n\n'), ' '.repeat(marker.length));
      }).join('\n')];
    }
    case 'dl': {
      const lines = [];
      for (const k of n.kids.filter((x) => typeof x !== 'string')) {
        const text = blocks(k.kids, ctx).join(' ');
        if (k.tag === 'dt') lines.push(`- **${text}**`);
        else if (k.tag === 'dd') lines[lines.length - 1] = `${lines.at(-1) ?? '-'}: ${text}`;
      }
      return [lines.join('\n')];
    }
    case 'table': {
      const rows = [];
      const caption = [];
      const walk = (kids) => {
        for (const k of kids.filter((x) => typeof x !== 'string')) {
          if (k.tag === 'tr') rows.push(k.kids.filter((c) => typeof c !== 'string').map((c) => cell(blocks(c.kids, ctx).join(' '))));
          else if (k.tag === 'caption') caption.push(...blocks(k.kids, ctx));
          else walk(k.kids);
        }
      };
      walk(n.kids);
      if (!rows.length) return caption;
      const width = Math.max(...rows.map((r) => r.length));
      const line = (r) => `| ${Array.from({ length: width }, (_, i) => r[i] ?? '').join(' | ')} |`;
      return [...caption, [line(rows[0]), line(Array(width).fill('---')), ...rows.slice(1).map(line)].join('\n')];
    }
    default: return blocks(n.kids, ctx);
  }
}

/**
 * Markdown of a doc fragment. `from` is the path of the twin it lands in, under the site base, so that a `data-ref`
 * becomes a relative link to another twin. A fragment the allow-list refuses throws, as it does when the data loads.
 */
export function htmlToMarkdown(html, from, data) {
  checkFragment(html, 'fragment');
  return blocks(parse(html).kids, { from, data }).join('\n\n');
}

// ---- signatures ----

const tok = (tokens) => tokens.map((t) => (typeof t === 'string' ? t : t.t)).join('');
const typeParams = (list) =>
  list.length ? `<${list.map((p) => p.name + (p.bounds.length ? ` extends ${p.bounds.map(tok).join(' & ')}` : '')).join(', ')}>` : '';
const param = (p) => `${p.varargs ? tok(p.type).replace(/\[\]$/, '...') : tok(p.type)} ${p.name}`;
const words = (...w) => w.filter(Boolean).join(' ');
const simple = (name) => name.slice(name.lastIndexOf('.') + 1);

function typeSignature(t) {
  const head = words(t.modifiers.filter((m) => !IMPLIED[t.kind]?.includes(m)).join(' '), KEYWORD[t.kind], simple(t.name) + typeParams(t.typeParams));
  const comps = t.kind === 'RECORD' ? `(${t.recordComponents.map(param).join(', ')})` : '';
  const ext = t.extends.length ? ` extends ${t.extends.map(tok).join(', ')}` : '';
  const impl = t.implements.length ? ` implements ${t.implements.map(tok).join(', ')}` : '';
  return `${head}${comps}${ext}${impl}`;
}

function memberSignature(m, group, owner) {
  if (group === 'constants') return m.name;
  if (group === 'fields') return words(m.modifiers.join(' '), tok(m.type), m.name);
  const throws = m.throws.length ? ` throws ${m.throws.map(tok).join(', ')}` : '';
  const args = `(${m.params.map(param).join(', ')})`;
  if (m.name === '<init>') return words(m.modifiers.join(' '), typeParams(m.typeParams), simple(owner.name)) + args + throws;
  return words(m.modifiers.join(' '), typeParams(m.typeParams), tok(m.returns ?? ['void']), m.name) + args + throws;
}

// ---- pages ----

const fence = (code) => `\`\`\`java\n${code}\n\`\`\``;

/** The doc of a type or member: its text, then the tag lists. */
function docMarkdown(doc, ctx) {
  if (!doc) return [];
  const md = (html) => htmlToMarkdown(html, ctx.from, ctx.data);
  const out = [md(doc.summary), md(doc.body)].filter(Boolean);
  const list = (title, items) => items.length && out.push(`**${title}**\n\n${items.join('\n')}`);
  list('Parameters', Object.entries(doc.params).map(([k, v]) => `- ${code(k)}: ${cell(md(v))}`));
  if (doc.returns !== undefined) out.push(`**Returns** ${cell(md(doc.returns))}`);
  list('Throws', doc.throws.map((t) => `- ${code(tok(t.type))}: ${cell(md(t.doc))}`));
  list('See also', doc.see.map((f) => `- ${cell(md(f))}`));
  for (const [title, html] of [['Since', doc.since], ['Deprecated', doc.deprecated]]) if (html !== undefined) out.push(`**${title}** ${cell(md(html))}`);
  list('Notes', doc.tags.map((t) => `- ${code(t.name)}: ${cell(md(t.text))}`));
  return out.filter(Boolean);
}

const summaryOf = (doc, ctx) => (doc ? cell(htmlToMarkdown(doc.summary, ctx.from, ctx.data)) : '');
const count = (n, noun) => `${n} ${noun}${n === 1 ? '' : 's'}`;
const capital = (s) => s[0].toUpperCase() + s.slice(1);
const table = (head, rows) => [`| ${head.join(' | ')} |`, `| ${head.map(() => '---').join(' | ')} |`, ...rows.map((r) => `| ${r.join(' | ')} |`)].join('\n');
const pathOf = (url) => twinOf(url).slice(BASE.length);

function typeTwin(t, data) {
  const path = pathOf(typeUrl(t.id, data));
  const ctx = { from: path, data };
  const kicker = `${capital(KEYWORD[t.kind])} in [\`${t.package}\`](${link(path, twinOf(packageUrl(t.module, t.package, data)))})`;
  const typeLink = (id) => `[\`${data.types.get(id).name}\`](${link(path, twinUrl(id, data))})`;
  const out = [`# ${t.name}`, kicker];
  if (t.enclosing) out.push(`Enclosing type: ${typeLink(t.enclosing)}`);
  out.push(fence(typeSignature(t)), ...docMarkdown(t.doc, ctx));
  if (t.subtypes.length) out.push('## Subtypes', t.subtypes.map((id) => `- ${typeLink(id)}`).join('\n'));
  if (t.nested.length) out.push('## Nested types', t.nested.map((id) => `- ${typeLink(id)}`).join('\n'));
  if (t.recordComponents.length) {
    out.push('## Record components', t.recordComponents.map((p) => `- ${code(param(p))}${t.doc?.params[p.name] ? `: ${cell(htmlToMarkdown(t.doc.params[p.name], path, data))}` : ''}`).join('\n'));
  }
  for (const [group, title] of GROUPS) {
    const list = t[group];
    if (!list.length) continue;
    out.push(`## ${title}`);
    if ((group === 'constants' || group === 'fields') && list.length > TABLE_ABOVE) {
      out.push(table(['Name', 'Summary'], list.map((m) => [code(m.name), summaryOf(m.doc, ctx)])));
      continue;
    }
    for (const m of list) {
      out.push(`### ${m.name === '<init>' ? simple(t.name) : m.name}`, fence(memberSignature(m, group, t)), ...docMarkdown(m.doc, ctx));
    }
  }
  if (t.inherited.length) {
    out.push('## Inherited methods', t.inherited.map((i) => `- From ${code(tok(i.from))}: ${i.names.map((n) => `\`${n}\``).join(', ')}`).join('\n'));
  }
  return { path, title: t.name, summary: summaryOf(t.doc, ctx), level: 'type', markdown: `${out.join('\n\n')}\n` };
}

function packageTwin(m, p, data) {
  const path = pathOf(packageUrl(m.name, p.name, data));
  const ctx = { from: path, data };
  const rows = p.types.map((t) => [`[\`${t.name}\`](${link(path, twinUrl(t.id, data))})`, KEYWORD[t.kind], summaryOf(t.doc, ctx)]);
  const out = [`# ${p.name}`, ...docMarkdown(p.doc, ctx), '## Types', table(['Type', 'Kind', 'Summary'], rows)];
  const summary = p.doc ? htmlToMarkdown(p.doc.summary, path, data) : count(p.types.length, 'type');
  return { path, title: p.name, summary: cell(summary), level: 'package', markdown: `${out.join('\n\n')}\n` };
}

function moduleTwin(m, data) {
  const path = pathOf(moduleUrl(m.name, data));
  const ctx = { from: path, data };
  const items = m.packages.map((p) => `- [\`${p.name}\`](${link(path, twinOf(packageUrl(m.name, p.name, data)))}): ${summaryOf(p.doc, ctx) || count(p.types.length, 'type')}`);
  const title = `${moduleLabel(m.name)} API`;
  const types = m.packages.reduce((n, p) => n + p.types.length, 0);
  return {
    path,
    title,
    summary: `${count(m.packages.length, 'package')}, ${count(types, 'type')}`,
    level: 'module',
    markdown: `# ${title}\n\nThe public packages of the \`${m.name}\` module.\n\n${items.join('\n')}\n`,
  };
}

function landingTwin(data) {
  const path = pathOf(API_ROOT);
  const items = data.modules.map((m) => `- [${moduleLabel(m.name)} API](${link(path, twinOf(moduleUrl(m.name, data)))})`);
  return {
    path,
    title: 'API reference',
    summary: 'The public types of the library and the plugin, with their members and doc comments.',
    level: 'landing',
    markdown: `# API reference\n\nThe public types of each module, from their doc comments.\n\n${items.join('\n')}\n`,
  };
}

/** Every twin of the data, the landing first: `{path, title, summary, level, markdown}`, `path` under the site base. */
export function apiTwins(data = loadData()) {
  const twins = [landingTwin(data)];
  for (const m of data.modules) {
    twins.push(moduleTwin(m, data));
    for (const p of m.packages) {
      twins.push(packageTwin(m, p, data));
      for (const t of p.types) twins.push(typeTwin(t, data));
    }
  }
  return twins;
}

/** Writes the twins under `pub` and returns the landing, module and package ones, the lines of llms.txt. */
export function writeApiTwins(data, pub) {
  const twins = apiTwins(data);
  for (const t of twins) {
    mkdirSync(dirname(join(pub, t.path)), { recursive: true });
    writeFileSync(join(pub, t.path), t.markdown);
  }
  return twins.filter((t) => t.level !== 'type');
}

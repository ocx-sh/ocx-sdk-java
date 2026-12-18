// Loads the API data of site/api-data, refuses anything that breaks the contract of design section 3, and holds the one
// function per URL that routes, the content generator and the page checker all call.
import { existsSync, readFileSync, readdirSync } from 'node:fs';
import { join, resolve } from 'node:path';
import { ALLOWED, SCHEMA, REF, indexSchema, typeSchema } from './schema.mjs';

// The same value as `base` of astro.config.mjs and BASE of scripts/gen-content.mjs; api-contract.test.mjs pins all three.
// It is repeated because an Astro route must not import the content generator.
export const BASE = '/integrations/java/';
export const API_ROOT = `${BASE}api/`;

const fail = (where, what) => {
  throw new Error(`${where}: ${what}`);
};

// ---- fragments ----

const TAG = /<(\/?)([A-Za-z][A-Za-z0-9]*)((?:\s+[A-Za-z][A-Za-z-]*="[^"<>]*")*)\s*>/y;
const ATTRIBUTE = /\s+([A-Za-z][A-Za-z-]*)="([^"<>]*)"/g;
const ENTITY = /&[A-Za-z0-9#]+;/y;

/** Checks a doc fragment against ALLOWED and throws on the first element, attribute, value or character it does not allow. */
export function checkFragment(html, where) {
  for (let i = 0; i < html.length; ) {
    const c = html[i];
    if (c === '&') {
      ENTITY.lastIndex = i;
      if (!ENTITY.exec(html)) fail(where, `a loose "&" near "${html.slice(i, i + 20)}"; write &amp;`);
      i = ENTITY.lastIndex;
    } else if (c === '>') {
      fail(where, `a raw ">" near "${html.slice(Math.max(0, i - 20), i + 1)}"; write &gt;`);
    } else if (c === '<') {
      TAG.lastIndex = i;
      const m = TAG.exec(html);
      if (!m) fail(where, `markup the allow-list cannot read near "${html.slice(i, i + 30)}"`);
      const [, slash, raw, attributes] = m;
      const name = raw.toLowerCase();
      if (!ALLOWED.elements.has(name)) fail(where, `element <${name}> is not allowed`);
      if (slash && (attributes || ALLOWED.void.has(name))) fail(where, `end tag </${name}> is not allowed here`);
      for (const [, key, value] of attributes.matchAll(ATTRIBUTE)) {
        const allowed = ALLOWED.attributes[name]?.[key];
        if (!allowed) fail(where, `attribute ${key} on <${name}> is not allowed`);
        if (!allowed.test(value)) fail(where, `attribute ${key} on <${name}> has a value that is not allowed: "${value}"`);
        if (value.replace(/&[A-Za-z0-9#]+;/g, '').includes('&')) fail(where, `a loose "&" in attribute ${key} on <${name}>`);
      }
      i = TAG.lastIndex;
    } else {
      i += 1;
    }
  }
}

// ---- loading ----

const cache = new Map();

function readJson(root, rel) {
  let raw;
  try {
    raw = JSON.parse(readFileSync(join(root, rel), 'utf8'));
  } catch (error) {
    fail(rel, error.message);
  }
  if (raw === null || typeof raw !== 'object' || raw.schema !== SCHEMA) {
    fail(rel, `schema ${JSON.stringify(raw?.schema)} is not supported, this site reads schema ${SCHEMA}`);
  }
  return raw;
}

function parse(schema, raw, rel) {
  const result = schema.safeParse(raw);
  if (!result.success) {
    const issue = result.error.issues[0];
    fail(rel, `${issue.path.join('.') || 'file'}: ${issue.message}`);
  }
  return result.data;
}

/** Every fragment of a Doc, with the path it sits at. */
function* fragments(doc, at) {
  if (!doc) return;
  yield [doc.summary, `${at}.summary`];
  yield [doc.body, `${at}.body`];
  for (const [key, value] of Object.entries(doc.params)) yield [value, `${at}.params.${key}`];
  for (const key of ['returns', 'since', 'deprecated']) if (doc[key] !== undefined) yield [doc[key], `${at}.${key}`];
  for (const [i, t] of doc.throws.entries()) yield [t.doc, `${at}.throws.${i}`];
  for (const [i, f] of doc.see.entries()) yield [f, `${at}.see.${i}`];
  for (const [i, t] of doc.tags.entries()) yield [t.text, `${at}.tags.${i}`];
}

const GROUPS = ['constants', 'fields', 'constructors', 'methods'];

/** Every `r` of a link token and every `data-ref` of a fragment inside a value, with its path. */
function* references(value, at) {
  if (Array.isArray(value)) {
    for (const [i, v] of value.entries()) yield* references(v, `${at}.${i}`);
  } else if (value !== null && typeof value === 'object') {
    if (typeof value.r === 'string' && typeof value.t === 'string') yield [value.r, at];
    for (const [k, v] of Object.entries(value)) yield* references(v, `${at}.${k}`);
  } else if (typeof value === 'string' && value.includes('data-ref=')) {
    for (const m of value.matchAll(/\sdata-ref="([^"]*)"/g)) yield [m[1], at];
  }
}

function loadModule(root, name) {
  const dir = join(root, name);
  const index = parse(indexSchema, readJson(root, `${name}/index.json`), `${name}/index.json`);
  if (index.module !== name) fail(`${name}/index.json`, `module "${index.module}" differs from its directory "${name}"`);

  const listed = new Map();
  for (const pkg of index.packages) for (const id of pkg.types) {
    if (listed.has(id)) fail(`${name}/index.json`, `type ${id} is listed twice`);
    listed.set(id, pkg.name);
  }
  for (const file of readdirSync(dir)) {
    if (file === 'index.json') continue;
    if (!file.endsWith('.json') || !listed.has(file.slice(0, -5))) fail(`${name}/${file}`, 'is not listed in index.json');
  }

  const types = new Map();
  for (const [id, pkgName] of listed) {
    const rel = `${name}/${id}.json`;
    if (!existsSync(join(root, rel))) fail(rel, 'is listed in index.json and missing');
    const type = parse(typeSchema, readJson(root, rel), rel);
    if (type.id !== id) fail(rel, `id "${type.id}" differs from the file name`);
    if (type.module !== name) fail(rel, `module "${type.module}" differs from its directory "${name}"`);
    if (type.package !== pkgName) fail(rel, `package "${type.package}" differs from the package of index.json, "${pkgName}"`);
    if (type.id !== `${type.package}.${type.name}`) fail(rel, `id "${type.id}" is not package "${type.package}" plus name "${type.name}"`);
    if (type.name.includes('.') !== (type.enclosing !== undefined)) fail(rel, 'a nested type, and only a nested type, names its enclosing type');
    const seen = new Set();
    for (const group of GROUPS) for (const member of type[group]) {
      if (seen.has(member.id)) fail(rel, `member id "${member.id}" is used twice`);
      seen.add(member.id);
    }
    for (const [html, at] of [...fragments(type.doc, 'doc'), ...GROUPS.flatMap((g) => type[g].flatMap((m, i) => [...fragments(m.doc, `${g}.${i}.doc`)]))]) {
      checkFragment(html, `${rel}: ${at}`);
    }
    types.set(id, { type, rel, memberIds: seen });
  }
  for (const pkg of index.packages) for (const [html, at] of fragments(pkg.doc, `packages.${pkg.name}.doc`)) {
    checkFragment(html, `${name}/index.json: ${at}`);
  }
  return { name, index, types };
}

/**
 * Loads the data directory: one subdirectory per module, each with an index.json and one file per type. `dir` defaults
 * to `API_DATA_DIR`, then `api-data`, resolved against the working directory (`site/` for every site command).
 */
export function loadData(dir = process.env.API_DATA_DIR || 'api-data') {
  const root = resolve(dir);
  const hit = cache.get(root);
  if (hit) return hit;
  if (!existsSync(root)) fail(root, 'the API data directory does not exist; run `ocx exec -- task api:generate`');

  const loaded = readdirSync(root, { withFileTypes: true })
    .filter((e) => e.isDirectory())
    .map((e) => e.name)
    .sort()
    .map((name) => loadModule(root, name));
  if (loaded.length === 0) fail(root, 'holds no module directory');

  const types = new Map();
  const members = new Map();
  for (const m of loaded) for (const [id, entry] of m.types) {
    if (types.has(id)) fail(entry.rel, `type ${id} is also in another module`);
    types.set(id, entry.type);
    members.set(id, entry.memberIds);
  }
  const data = {
    dir: root,
    types,
    members,
    modules: loaded.map((m) => ({
      name: m.name,
      packages: m.index.packages.map((p) => ({ name: p.name, doc: p.doc, types: p.types.map((id) => types.get(id)) })),
    })),
  };

  // Every reference resolves against the whole directory, so the plugin module may link a library page.
  for (const m of loaded) for (const entry of m.types.values()) {
    const { type, rel } = entry;
    const targets = [
      ...type.subtypes.map((id) => [id, 'subtypes']),
      ...type.nested.map((id) => [id, 'nested']),
      ...(type.enclosing ? [[type.enclosing, 'enclosing']] : []),
      ...references(type, 'type'),
    ];
    for (const [ref, at] of targets) {
      try {
        resolveRef(ref, data);
      } catch (error) {
        fail(rel, `${at}: ${error.message}`);
      }
    }
  }
  for (const m of loaded) for (const pkg of m.index.packages) for (const [ref, at] of references(pkg.doc ?? {}, `packages.${pkg.name}.doc`)) {
    try {
      resolveRef(ref, data);
    } catch (error) {
      fail(`${m.name}/index.json`, `${at}: ${error.message}`);
    }
  }
  cache.set(root, data);
  return data;
}

// ---- urls ----

/** The type a reference names, and its member id when it has one. Throws on an unknown type or member. */
function resolveRef(ref, data) {
  if (!REF.test(ref)) throw new Error(`reference "${ref}" is not a type id or typeId#memberId`);
  const [id, member] = ref.split('#');
  const type = data.types.get(id);
  if (!type) throw new Error(`reference "${ref}" names no page`);
  if (member !== undefined && !data.members.get(id).has(member)) throw new Error(`reference "${ref}" names no member of ${id}`);
  return { type, member };
}

/** Page URL of a type id, `<base>api/<module>/<package>/<Outer.Inner>/`. */
export function typeUrl(id, data = loadData()) {
  if (id.includes('#')) throw new Error(`"${id}" is a member reference, not a type id`);
  const { type } = resolveRef(id, data);
  return `${API_ROOT}${type.module}/${type.package}/${type.name}/`;
}

/** URL of a type id or `typeId#memberId`: the type page, and the member anchor when there is one. */
export function refUrl(ref, data = loadData()) {
  const { type, member } = resolveRef(ref, data);
  return `${typeUrl(type.id, data)}${member === undefined ? '' : `#${member}`}`;
}

/**
 * The page a guide links to: a type id, `typeId#memberId`, a package name or a module name. A package or a module
 * has no member, so `pkg#x` is an unknown type id like any other.
 */
export function pageUrl(ref, data = loadData()) {
  for (const m of data.modules) {
    if (m.name === ref) return moduleUrl(ref, data);
    if (m.packages.some((p) => p.name === ref)) return packageUrl(m.name, ref, data);
  }
  return refUrl(ref, data);
}

/** URL of the Markdown twin of a page URL: the trailing slash becomes `.md`, so the landing page is `<base>api.md`. */
export const twinOf = (pageUrl) => `${pageUrl.replace(/\/$/, '')}.md`;

/** Twin of the type a reference names; the member part is checked and dropped, as a twin has no member anchors. */
export function twinUrl(ref, data = loadData()) {
  const page = pageUrl(ref, data);
  return twinOf(page.slice(0, page.includes('#') ? page.indexOf('#') : undefined));
}

export function moduleUrl(module, data = loadData()) {
  if (!data.modules.some((m) => m.name === module)) throw new Error(`module "${module}" is not in the data`);
  return `${API_ROOT}${module}/`;
}

export function packageUrl(module, pkg, data = loadData()) {
  if (!data.modules.some((m) => m.name === module && m.packages.some((p) => p.name === pkg))) {
    throw new Error(`package "${pkg}" is not in module "${module}"`);
  }
  return `${API_ROOT}${module}/${pkg}/`;
}

// ---- rendering helpers ----

/**
 * The HTML of a fragment for `set:html`: the fragment is checked again, a `data-ref` becomes an `href`, a link outside
 * the site gets `rel="external"` and a link with no target is unwrapped, so every `a` on a page has an href.
 */
export function frag(html, data = loadData()) {
  checkFragment(html, 'fragment');
  const kept = [];
  return html.replace(/<(\/?)([A-Za-z0-9]+)([^>]*)>/g, (tag, slash, name, attributes) => {
    if (name.toLowerCase() !== 'a') return tag;
    if (slash) return kept.pop() ? tag : '';
    const ref = /\sdata-ref="([^"]*)"/.exec(attributes)?.[1];
    const href = /\shref="([^"]*)"/.exec(attributes)?.[1];
    kept.push(ref !== undefined || href !== undefined);
    if (ref !== undefined) return `<a href="${refUrl(ref, data)}">`;
    if (href === undefined) return '';
    return href.startsWith('#') ? tag : `<a href="${href}" rel="external">`;
  });
}

const XML_ENTITIES = { amp: '&', lt: '<', gt: '>', quot: '"', apos: "'" };

/** Plain text of a fragment for a title or a meta description: tags stripped, the five XML entities and numeric references decoded. */
export function plain(html) {
  return html
    .replace(/<[^>]*>/g, '')
    .replace(/&(amp|lt|gt|quot|apos|#\d+|#x[0-9a-f]+);/gi, (all, body) => {
      if (body[0] !== '#') return XML_ENTITIES[body.toLowerCase()];
      const code = body[1].toLowerCase() === 'x' ? Number.parseInt(body.slice(2), 16) : Number(body.slice(1));
      return code > 0 && code <= 0x10ffff ? String.fromCodePoint(code) : all;
    })
    .replace(/\s+/g, ' ')
    .trim();
}

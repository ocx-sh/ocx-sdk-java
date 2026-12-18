// The page model of the API routes: what each page lists and how a signature reads, as plain functions so a test can
// reach them. The Astro files only lay the result out. Every URL comes from data.mjs.
import { existsSync, readdirSync } from 'node:fs';
import { resolve } from 'node:path';
import { API_ROOT, loadData, plain, refUrl } from './data.mjs';

// ---- the data directory ----

let warned = false;

/**
 * The loaded data, or null when the data directory is absent or holds no module directory. A branch without generated
 * data still builds the guides then, and the landing page says why there is nothing to read. A directory with content
 * is loaded strictly: any problem in it throws.
 */
export function optionalData(dir = process.env.API_DATA_DIR || 'api-data') {
  const root = resolve(dir);
  const present = existsSync(root) && readdirSync(root, { withFileTypes: true }).some((e) => e.isDirectory());
  if (present) return loadData(root);
  if (!warned) {
    warned = true;
    console.warn(`api: ${root} is absent or empty, so no API pages are built; run \`ocx exec -- task api:generate\``);
  }
  return null;
}

// ---- names ----

const MODULE_LABELS = { library: 'Library', plugin: 'Gradle plugin' };
export const moduleLabel = (name) => MODULE_LABELS[name] ?? name;

const KIND_WORD = { CLASS: 'class', INTERFACE: 'interface', ENUM: 'enum', RECORD: 'record' };
export const kindWord = (kind) => KIND_WORD[kind];

/** Last segment of `Outer.Inner`, the name a constructor and a declaration carry. */
export const simpleName = (name) => name.slice(name.lastIndexOf('.') + 1);

/** The member groups of a type page, in page order. `compact` groups of constants and fields render as a table. */
export const GROUPS = [
  { key: 'constants', label: 'Constants', compactFrom: 20 },
  { key: 'fields', label: 'Fields', compactFrom: 20 },
  { key: 'constructors', label: 'Constructors' },
  { key: 'methods', label: 'Methods' },
];

/** Id of a group heading. The prefix keeps it apart from a member id, so a method named `methods` has its own anchor. */
export const sectionId = (key) => `section-${key}`;

/** The h2 sections of a type page and the headings its table of contents lists. */
export function typeSections(type) {
  const groups = GROUPS.filter((g) => type[g.key].length > 0).map((g) => ({
    ...g,
    id: sectionId(g.key),
    members: type[g.key],
    compact: g.compactFrom !== undefined && type[g.key].length > g.compactFrom,
  }));
  const inherited = type.inherited.length > 0 ? [{ key: 'inherited', label: 'Inherited methods', id: sectionId('inherited') }] : [];
  return [...groups, ...inherited];
}

/** The `headings` prop of StarlightPage: the h2 sections only. */
export const tocOf = (sections) => sections.map((s) => ({ depth: 2, slug: s.id, text: s.label }));

/** A meta description from a doc comment, or a plain sentence when the element has none. */
export const describe = (doc, fallback) => (doc?.summary && plain(doc.summary)) || fallback;

/** Frontmatter every API page shares: the previous and next links of Starlight follow the guides' sidebar order, which means nothing here. */
export const PAGE = { prev: false, next: false };

// ---- static paths ----

export function typePaths(data) {
  return data.modules.flatMap((m) =>
    m.packages.flatMap((p) => p.types.map((type) => ({ params: { module: m.name, pkg: p.name, name: type.name }, props: { type } }))),
  );
}

export const packagePaths = (data) =>
  data.modules.flatMap((m) => m.packages.map((p) => ({ params: { module: m.name, pkg: p.name }, props: { pkg: p } })));

export const modulePaths = (data) => data.modules.map((m) => ({ params: { module: m.name }, props: { module: m } }));

// ---- tokens and signatures ----

const PRIMITIVES = new Set('boolean byte char short int long float double void'.split(' '));
const KEYWORD_TEXT = new Set(['extends', 'super']);

/**
 * The parts of a tokens list: `{text}` with an optional `kind` (`k` keyword, `a` annotation, `n` declared name) and, for a link, `href`
 * and `external`. A `r` that names no page throws, so a stale reference fails the build rather than render as text.
 */
export function tokenParts(tokens, data) {
  return tokens.map((t) => {
    if (typeof t === 'string') {
      if (PRIMITIVES.has(t) || KEYWORD_TEXT.has(t.trim())) return { text: t, kind: 'k' };
      if (t.startsWith('@')) return { text: t, kind: 'a' };
      return { text: t };
    }
    if (t.r !== undefined) return { text: t.t, href: refUrl(t.r, data) };
    return { text: t.t, href: t.u, external: true };
  });
}

const text = (s, kind) => (kind ? { text: s, kind } : { text: s });

/** Joins several parts lists with a separator string. */
const joined = (lists, sep) => lists.flatMap((list, i) => (i === 0 ? list : [text(sep), ...list]));

/** Merges neighbouring plain parts, so a signature does not carry one element per comma. */
function merged(parts) {
  const out = [];
  for (const p of parts) {
    const last = out[out.length - 1];
    if (last && !p.kind && !p.href && !last.kind && !last.href) out[out.length - 1] = { text: last.text + p.text };
    else out.push(p);
  }
  return out;
}

export const flat = (parts) => parts.map((p) => p.text).join('');

/** `<T extends A & B, U>` as parts, or nothing for no type parameters. */
function typeParamParts(typeParams, data) {
  if (typeParams.length === 0) return [];
  const one = (p) => [text(p.name), ...(p.bounds.length ? [text(' '), text('extends', 'k'), text(' '), ...joined(p.bounds.map((b) => tokenParts(b, data)), ' & ')] : [])];
  return [text('<'), ...joined(typeParams.map(one), ', '), text('>')];
}

/** The tokens of a parameter; the last `[]` of a varargs parameter reads `...`. */
function paramParts(p, data) {
  const parts = tokenParts(p.type, data);
  if (p.varargs && parts.length > 0 && parts[parts.length - 1].text === '[]') parts[parts.length - 1] = text('...');
  return [...parts, text(' '), text(p.name)];
}

// A modifier the language implies for its kind is left out, as the source writes it.
const IMPLIED_ON_TYPE = { INTERFACE: ['abstract', 'static'], ENUM: ['final', 'static'], RECORD: ['final', 'static'] };

/** The parts of a type declaration: modifiers, kind, name, type parameters, record components, `extends`, `implements`. */
export function typeSignature(type, data) {
  const implied = IMPLIED_ON_TYPE[type.kind] ?? [];
  const mods = type.modifiers.filter((m) => !implied.includes(m));
  const parts = [...mods.flatMap((m) => [text(m, 'k'), text(' ')]), text(kindWord(type.kind), 'k'), text(' '), text(simpleName(type.name), 'n')];
  parts.push(...typeParamParts(type.typeParams, data));
  if (type.kind === 'RECORD') parts.push(text('('), ...joined(type.recordComponents.map((p) => paramParts(p, data)), ', '), text(')'));
  for (const [word, list] of [['extends', type.extends], ['implements', type.implements]]) {
    if (list.length > 0) parts.push(text('\n    '), text(word, 'k'), text(' '), ...joined(list.map((t) => tokenParts(t, data)), ', '));
  }
  return merged(parts);
}

/** A signature longer than this breaks its parameters, one per line. */
export const WRAP_AT = 80;

/**
 * The parts of a member declaration. A constant is its name; a field its modifiers, type and name; a method or a
 * constructor adds parameters and a `throws` clause, broken one parameter per line when the line would pass WRAP_AT.
 */
export function memberSignature(m, group, owner, data) {
  if (group === 'constants') return [text(m.name, 'n')];
  const implied = owner.kind === 'INTERFACE' && group === 'methods' ? ['abstract'] : [];
  const mods = m.modifiers.filter((x) => !implied.includes(x));
  const head = mods.flatMap((x) => [text(x, 'k'), text(' ')]);
  if (m.typeParams.length > 0) head.push(...typeParamParts(m.typeParams, data), text(' '));
  const result = m.returns ?? m.type;
  if (result) head.push(...tokenParts(result, data), text(' '));
  const name = text(group === 'constructors' ? simpleName(owner.name) : m.name, 'n');
  if (group === 'fields') return merged([...head, name]);

  const params = m.params.map((p) => paramParts(p, data));
  const throwsParts = m.throws.length ? [text('throws', 'k'), text(' '), ...joined(m.throws.map((t) => tokenParts(t, data)), ', ')] : [];
  const oneLine = [...head, name, text('('), ...joined(params, ', '), text(')'), ...(throwsParts.length ? [text(' '), ...throwsParts] : [])];
  if (flat(oneLine).length <= WRAP_AT || params.length + throwsParts.length === 0) return merged(oneLine);
  const broken = [...head, name, text('(')];
  if (params.length > 0) broken.push(text('\n    '), ...joined(params, ',\n    '));
  broken.push(text(')'));
  if (throwsParts.length > 0) broken.push(text('\n    '), ...throwsParts);
  return merged(broken);
}

// ---- member labels ----

/** A type as written without its annotations, `List<String>...` for a varargs parameter. */
function typeText(p) {
  const text = p.type.map((t) => (typeof t === 'string' ? t : t.t)).filter((t) => !t.startsWith('@')).join('').trim();
  return p.varargs && text.endsWith('[]') ? `${text.slice(0, -2)}...` : text;
}

/**
 * The heading of a member, `name(ParamType, ...)` for a method or a constructor, so two overloads read differently in
 * the page, the outline and a search result. A field or a constant is its name.
 */
export function memberLabel(m, group, owner) {
  if (group !== 'methods' && group !== 'constructors') return m.name;
  return `${group === 'constructors' ? simpleName(owner.name) : m.name}(${m.params.map(typeText).join(', ')})`;
}

/** A page with more members than this gets a list of them at its top, linking to each. */
export const OVERVIEW_FROM = 10;

/**
 * The member overview of a type page: one group per member group that renders as sections, each member as its heading
 * label and anchor. Empty for a page short enough to read, and a compact table is its own overview.
 */
export function memberOverview(type) {
  const groups = typeSections(type).filter((s) => s.members && !s.compact);
  const total = groups.reduce((n, g) => n + g.members.length, 0);
  if (total <= OVERVIEW_FROM) return [];
  return groups.map((g) => ({ label: g.label, items: g.members.map((m) => ({ id: m.id, label: memberLabel(m, g.key, type) })) }));
}

// ---- breadcrumbs ----

/**
 * The crumbs between the hub link and the title of an API page, from its path alone: the API landing, the module, the
 * package. Each is a link, so a guide-style trail reads as a path up to the page. Null for a path outside the API.
 */
export function apiTrail(pathname) {
  if (!pathname.startsWith(API_ROOT)) return null;
  const [module, pkg] = pathname.slice(API_ROOT.length).split('/').filter(Boolean);
  const crumbs = [{ label: 'API reference', href: API_ROOT }];
  if (module) crumbs.push({ label: moduleLabel(module), href: `${API_ROOT}${module}/` });
  if (module && pkg) crumbs.push({ label: pkg, href: `${API_ROOT}${module}/${pkg}/` });
  return crumbs;
}

const sidebarLinks = (entries, href) => entries.flatMap((e) => (e.type === 'group' ? sidebarLinks(e.entries, href) : e.href === href ? [e] : []));

/**
 * Rewrites the route data of an API page in place: the trail leads through the landing page, the module and the package,
 * and the module entry of the sidebar stands for a package or type page, which has no entry of its own. No-op outside the API.
 * `route` is the Starlight route data, with the theme's `ocxTrail`.
 */
export function applyApiRoute(route, pathname, title) {
  const crumbs = apiTrail(pathname);
  if (!crumbs) return;
  const path = crumbs.filter((c) => c.href !== pathname);
  route.ocxTrail = [...(route.ocxTrail ?? []).filter((c) => c.href), ...path, { label: title }];
  const module = crumbs[1];
  if (module && module.href !== pathname) for (const e of sidebarLinks(route.sidebar, module.href)) e.isCurrent = true;
}

// ---- doc details ----

const capitalised = (s) => s.charAt(0).toUpperCase() + s.slice(1);

/**
 * The labelled blocks under a doc comment, in reading order. Each block is `{label, kind, items}` with items shaped for
 * its kind: `named` is `{name, html}`, `typed` is `{type, html}` and `html` is a fragment.
 */
export function docDetails(doc, { paramNames } = {}) {
  if (!doc) return [];
  const typeParams = Object.entries(doc.params).filter(([k]) => k.startsWith('<'));
  const params = Object.entries(doc.params).filter(([k]) => !k.startsWith('<'));
  // A tag for a name the signature does not carry would only be noise; the doclet already warns about it.
  const known = (k) => paramNames === undefined || paramNames.includes(k);
  const blocks = [
    ['Type parameters', 'named', typeParams.map(([name, html]) => ({ name, html }))],
    ['Parameters', 'named', params.filter(([k]) => known(k)).map(([name, html]) => ({ name, html }))],
    ['Returns', 'html', doc.returns === undefined ? [] : [{ html: doc.returns }]],
    ['Throws', 'typed', doc.throws.map((t) => ({ type: t.type, html: t.doc }))],
    ['Since', 'html', doc.since === undefined ? [] : [{ html: doc.since }]],
    ['See also', 'html', doc.see.map((html) => ({ html }))],
    ...doc.tags.map((t) => [capitalised(t.name), 'html', [{ html: t.text }]]),
  ];
  return blocks.filter(([, , items]) => items.length > 0).map(([label, kind, items]) => ({ label, kind, items }));
}

// ---- overview rows ----

export const countTypes = (m) => m.packages.reduce((n, p) => n + p.types.length, 0);

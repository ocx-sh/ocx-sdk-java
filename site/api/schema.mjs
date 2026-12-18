// The shape of the API data under site/api-data (design section 3). The key order of every object below is the order
// the doclet writes; strict objects make a misspelled or unknown key fail the load instead of vanishing.
import { z } from 'astro/zod';

/** The only schema version this site reads; a change of meaning of any field raises it. */
export const SCHEMA = 1;

/**
 * Doc fragments are HTML, so the allow-list below is the only thing between a hand-edited data file and `set:html`.
 * The doclet writes only this subset and data.mjs refuses any other element or attribute (design section 8).
 */
export const ALLOWED = {
  elements: new Set(
    'p br ul ol li dl dt dd code pre em strong b i sup sub table thead tbody tr th td caption blockquote hr a kbd var samp'.split(' '),
  ),
  // Elements that have no end tag; the doclet writes them as `<br>` and `<hr>`.
  void: new Set(['br', 'hr']),
  // Per element, per attribute: the pattern the raw (still entity-encoded) value must match in full.
  attributes: {
    a: {
      href: /^(https?:\/\/|mailto:|#)[^\s"'<>]*$/,
      // A reference the doclet resolved; the site turns it into an href and fails the build when it names no page.
      'data-ref': /^[^\s#"'<>&]+(#[^\s#"'<>&]+)?$/,
    },
    td: { colspan: /^\d{1,2}$/, rowspan: /^\d{1,2}$/ },
    th: { colspan: /^\d{1,2}$/, rowspan: /^\d{1,2}$/ },
  },
};

/** A page reference: a type id, or `typeId#memberId`. */
export const REF = /^[^\s#"'<>&]+(#[^\s#"'<>&]+)?$/;

const text = z.string();
const fragment = z.string();
const id = z.string().min(1);
const ref = z.string().regex(REF);
const list = (item) => z.array(item).default([]);

/** An item of a signature: text as is, a link to a page of the site (`r`) or a link outside it (`u`, https only). */
const token = z.union([
  text,
  z.strictObject({ t: text, r: ref }),
  z.strictObject({ t: text, u: z.string().regex(/^https:\/\/[^\s"'<>]+$/) }),
]);
export const tokensSchema = z.array(token);

const typeParam = z.strictObject({ name: id, bounds: list(tokensSchema) });
const param = z.strictObject({ name: id, type: tokensSchema, varargs: z.boolean().optional() });

const throwsItem = z.strictObject({ type: tokensSchema, doc: fragment });
const tagItem = z.strictObject({ name: id, text: fragment });

export const docSchema = z.strictObject({
  summary: fragment,
  body: fragment,
  params: z.record(z.string(), fragment).default({}),
  returns: fragment.optional(),
  throws: list(throwsItem),
  see: list(fragment),
  since: fragment.optional(),
  deprecated: fragment.optional(),
  tags: list(tagItem),
});

export const memberSchema = z.strictObject({
  name: id,
  id,
  modifiers: list(text),
  typeParams: list(typeParam),
  returns: tokensSchema.optional(),
  type: tokensSchema.optional(),
  params: list(param),
  throws: list(tokensSchema),
  doc: docSchema.optional(),
});

const inherited = z.strictObject({ from: tokensSchema, names: z.array(id) });

const moduleName = z.string().regex(/^[a-z][a-z0-9-]*$/);
const schemaVersion = z.literal(SCHEMA);

export const typeSchema = z.strictObject({
  schema: schemaVersion,
  module: moduleName,
  package: id,
  id,
  name: id,
  // Any other kind (an annotation type) fails the doclet run, so it never reaches a file.
  kind: z.enum(['CLASS', 'INTERFACE', 'ENUM', 'RECORD']),
  modifiers: list(text),
  typeParams: list(typeParam),
  extends: list(tokensSchema),
  implements: list(tokensSchema),
  enclosing: id.optional(),
  recordComponents: list(param),
  doc: docSchema.optional(),
  subtypes: list(id),
  inherited: list(inherited),
  nested: list(id),
  constants: list(memberSchema),
  fields: list(memberSchema),
  constructors: list(memberSchema),
  methods: list(memberSchema),
});

export const indexSchema = z.strictObject({
  schema: schemaVersion,
  module: moduleName,
  packages: z.array(z.strictObject({ name: id, doc: docSchema.optional(), types: list(id) })),
});

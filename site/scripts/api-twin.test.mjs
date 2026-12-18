// The Markdown twins of the API pages: signatures from tokens, doc text from the allow-listed HTML only.
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { loadData } from '../api/data.mjs';
import { apiTwins, htmlToMarkdown } from './api-twin.mjs';

const data = loadData(fileURLToPath(new URL('../../tools/apidoc/fixture/golden/', import.meta.url)));
const twins = apiTwins(data);
const byPath = (path) => {
  const hit = twins.find((t) => t.path === path);
  assert.ok(hit, `no twin ${path}`);
  return hit.markdown;
};

/** The text with its fences and inline code spans cut out, so only prose is left. */
const prose = (md) => md.replace(/^```[\s\S]*?^```$/gm, '').replace(/(`+)[^`\n]*?\1/g, '');
const ELEMENT = /<\/?(?:p|br|ul|ol|li|dl|dt|dd|code|pre|em|strong|b|i|sup|sub|table|thead|tbody|tr|th|td|caption|blockquote|hr|a|kbd|var|samp|script|style|iframe|object|template|img)(?:[\s/>]|$)/i;

test('the twin of the hostile type holds no HTML tag and no unescaped angle bracket', () => {
  const md = byPath('api/fixture/fx/Hostile.md');
  assert.ok(!ELEMENT.test(md), md);
  assert.ok(!/\bon\w+\s*=|javascript:/i.test(md), md);
  // Text that the comment wrote as &lt;escaped&gt; stays text, escaped for Markdown; inside code it is literal.
  for (const line of prose(md).split('\n')) assert.ok(!/(?<!\\)</.test(line), line);
  assert.ok(md.includes('\\<escaped\\>'), md);
  assert.ok(md.includes('`List<String> & "quotes"`'), md);
});

test('the twin keeps the content of the hostile comment: links, bold, list items and the missing link as code', () => {
  const md = byPath('api/fixture/fx/Hostile.md');
  assert.ok(md.includes('[good link](https://example.org/a?b=1&c=2)'), md);
  assert.ok(md.includes('**bold**') && md.includes('`NoSuchThing`'), md);
  assert.ok(/^- item$/m.test(md) && /^- second$/m.test(md), md);
  assert.ok(md.includes('[`Hostile.Inner`](Hostile.Inner.md)'), 'a data-ref becomes a relative twin link');
  assert.ok(!md.includes('bad link]('), 'a link with no target is unwrapped');
});

test('the signature is a java fence built from tokens, with varargs and wildcards', () => {
  const md = byPath('api/fixture/fx/Hostile.md');
  assert.ok(md.includes('```java\npublic class Hostile<T extends Comparable<T>> implements Comparable<Hostile<T>>\n```'), md);
  assert.ok(md.includes('public static <E extends Comparable<? super E>> E pick(List<? extends E> items, E... more)'), md);
  assert.ok(!md.includes('E[]... '), md);
});

test('a record, an enum, a nested type and an exception read as their kind', () => {
  assert.ok(byPath('api/fixture/fx/Circle.md').includes('public record Circle(double radius, @Nullable String label) implements Shape'));
  assert.ok(byPath('api/fixture/fx/Mode.md').includes('public enum Mode'));
  const nested = byPath('api/fixture/fx/Hostile.Inner.md');
  assert.ok(nested.startsWith('# Hostile.Inner\n') && nested.includes('Class in [`fx`](../fx.md)') && nested.includes('Enclosing type: [`Hostile`](Hostile.md)'), nested);
  assert.ok(byPath('api/fixture/fx/BoxException.md').includes('extends RuntimeException'));
});

test('links between twins are relative and resolve to a twin that exists', () => {
  const paths = new Set(twins.map((t) => t.path));
  for (const t of twins) {
    for (const [, target] of t.markdown.matchAll(/\]\((?!https?:|mailto:)([^)\s]+)\)/g)) {
      const abs = new URL(target, `https://x/${t.path}`).pathname.slice(1);
      assert.ok(paths.has(abs), `${t.path} links ${target}`);
    }
  }
});

test('the landing, the module and the package twins list what is below them', () => {
  assert.equal(twins.length, 3 + 7);
  const landing = byPath('api.md');
  assert.ok(landing.startsWith('# API reference\n') && landing.includes('[fixture API](api/fixture.md)'), landing);
  assert.ok(byPath('api/fixture.md').includes('[`fx`](fixture/fx.md)'));
  assert.ok(byPath('api/fixture.md').startsWith('# fixture API\n'));
  const pkg = byPath('api/fixture/fx.md');
  assert.ok(pkg.includes('The fixture package of the API data tests.'));
  assert.ok(pkg.includes('| [`Box`](fx/Box.md) | class |'), pkg);
});

test('a group of more than 20 fields is a table of name and summary', () => {
  const field = (n) => ({ name: `F${n}`, id: `F${n}`, modifiers: ['public', 'static'], type: ['int'], typeParams: [], params: [], throws: [], doc: { summary: `Field <b>${n}</b>.`, body: '', params: {}, throws: [], see: [], tags: [] } });
  const modeTwin = (count) => {
    const mode = { ...data.types.get('fx.Mode'), fields: Array.from({ length: count }, (_, i) => field(i)) };
    const swap = (t) => (t.id === 'fx.Mode' ? mode : t);
    const patched = {
      ...data,
      types: new Map([...data.types, ['fx.Mode', mode]]),
      modules: data.modules.map((m) => ({ ...m, packages: m.packages.map((p) => ({ ...p, types: p.types.map(swap) })) })),
    };
    return apiTwins(patched).find((t) => t.path === 'api/fixture/fx/Mode.md').markdown;
  };
  const big = modeTwin(21);
  const few = modeTwin(20);
  assert.ok(big.includes('| `F0` | Field **0**. |') && !big.includes('public static int F0'), big);
  assert.ok(few.includes('public static int F0') && !few.includes('| `F0` |'), few);
});

test('htmlToMarkdown covers the elements of the allow-list and nothing else', () => {
  const md = (html) => htmlToMarkdown(html, 'api/x.md');
  assert.equal(md('<ul><li>a<li>b</ul>'), '- a\n- b');
  assert.equal(md('<ol><li>a<li>b</ol>'), '1. a\n2. b');
  assert.equal(md('<p>one</p><p>two</p>'), 'one\n\ntwo');
  assert.equal(md('lead<p>one'), 'lead\n\none');
  assert.equal(md('<em>e</em> <i>i</i> <strong>s</strong> <kbd>k</kbd> <sup>2</sup>'), '*e* *i* **s** `k` ^2');
  assert.equal(md('<pre>a &lt; b\n  c</pre>'), '```\na < b\n  c\n```');
  assert.equal(md('<blockquote><p>q</p></blockquote>'), '> q');
  assert.equal(md('<dl><dt>t<dd>d</dl>'), '- **t**: d');
  assert.equal(md('a<hr>b'), 'a\n\n---\n\nb');
  assert.equal(md('<table><tr><th>h<th>i<tr><td>1<td>2</table>'), '| h | i |\n| --- | --- |\n| 1 | 2 |');
  assert.equal(md('<code>a`b</code>'), '`` a`b ``');
  assert.equal(md('a &amp; b &#65; &copy; &unknown;'), 'a & b A © &unknown;');
  assert.equal(md('1 * 2 [x] \\ `t`'), '1 \\* 2 \\[x\\] \\\\ \\`t\\`');
});

test('a decoded link target cannot end the Markdown link early or open a second one', () => {
  const md = htmlToMarkdown('<a href="https://x.org/a&#41;[y](https://z&#32;w">t</a>', 'api/x.md');
  assert.equal(md, '[t](https://x.org/a%29[y]%28https://z%20w)');
  assert.equal((md.match(/\]\(/g) ?? []).length, 1, md);
});

test('htmlToMarkdown refuses an element the allow-list does not have', () => {
  for (const html of ['<script>x</script>', '<img src="a">', '<p onclick="x">a</p>', '<a href="javascript:x">a</a>']) {
    assert.throws(() => htmlToMarkdown(html, 'api/x.md'), /allow-list|not allowed/, html);
  }
});

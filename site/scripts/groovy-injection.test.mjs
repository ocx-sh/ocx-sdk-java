// Tokenizes real Groovy, Kotlin and Java fences of the plugin snippets with Shiki and the injection grammar.
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import { test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { groovyCalls } from '../src/groovy-injection.mjs';

const here = (p) => fileURLToPath(new URL(p, import.meta.url));
const snippet = (lang, file) => readFileSync(here(`../../ocx-gradle-plugin/src/functionalTest/snippets/${lang}/${file}`), 'utf8');
// shiki is no direct dependency of the site; pnpm hoists it into the virtual store, which the site build reads too.
const { createHighlighter } = await import(createRequire(here('../node_modules/.pnpm/node_modules/x.js')).resolve('shiki'));

const plain = await createHighlighter({ themes: ['github-dark'], langs: ['groovy', 'kotlin', 'java'] });
const injected = await createHighlighter({ themes: ['github-dark'], langs: ['groovy', 'kotlin', 'java', groovyCalls] });

/** [text, deepest scope] of every token, over all lines. */
function tokens(hl, lang, code) {
  const { tokens: lines } = hl.codeToTokens(code, { lang, theme: 'github-dark', includeExplanation: 'scopeName' });
  return lines.flat().map((t) => [t.content, t.explanation[0].scopes.at(-1).scopeName]);
}
const scope = (list, text, nth = 0) => list.filter(([t]) => t.trim() === text)[nth]?.[1];

const FUNCTION = 'entity.name.function.groovy';
const TYPE = 'entity.name.type.class.groovy';

test('a block name and a call name take the function scope', () => {
  const apply = tokens(injected, 'groovy', snippet('groovy', 'apply.gradle'));
  assert.equal(scope(apply, 'plugins'), FUNCTION);
  const exec = tokens(injected, 'groovy', snippet('groovy', 'exec-task.gradle'));
  for (const name of ['register', 'launcherFor', 'file', 'cacheIf']) assert.equal(scope(exec, name), FUNCTION, name);
});

test('a capitalised type name takes the type scope, in an argument, a field type and a generic', () => {
  const exec = tokens(injected, 'groovy', snippet('groovy', 'exec-task.gradle'));
  assert.equal(scope(exec, 'OcxExec'), TYPE);
  const task = tokens(injected, 'groovy', snippet('groovy', 'custom-task.gradle'));
  for (const name of ['Property', 'OcxLauncher', 'RegularFileProperty', 'PathSensitivity', 'DefaultTask']) assert.equal(scope(task, name), TYPE, name);
  assert.equal(scope(task, 'FormatJson'), 'entity.name.type.class.groovy');
});

test('a plain identifier, a constant, a keyword, a string and an annotation keep their own scope', () => {
  const exec = tokens(injected, 'groovy', snippet('groovy', 'exec-task.gradle'));
  for (const name of ['launcher', 'args', 'standardInputFile', 'outputs']) assert.equal(scope(exec, name), 'source.groovy', name);
  assert.equal(scope(exec, 'true'), 'constant.language.groovy');
  assert.match(scope(exec, "'-S'"), /^(?:punctuation\.definition\.)?string/);
  const task = tokens(injected, 'groovy', snippet('groovy', 'custom-task.gradle'));
  assert.equal(scope(task, 'RELATIVE'), 'constant.other.groovy');
  assert.equal(scope(task, '@Nested'), 'storage.type.annotation.groovy');
  assert.equal(scope(task, 'void'), 'storage.type.primitive.groovy');
  assert.equal(scope(task, 'getTool'), 'entity.name.function.java', 'a declaration keeps the grammar scope');
});

test('a method declaration stays the grammar own: the class body still closes', () => {
  const task = tokens(injected, 'groovy', snippet('groovy', 'custom-task.gradle'));
  const before = tokens(plain, 'groovy', snippet('groovy', 'custom-task.gradle'));
  const closes = (list) => list.filter(([t, s]) => t === '}' && s === 'punctuation.section.class.end.groovy').length;
  assert.equal(closes(task), closes(before));
  assert.ok(closes(task) >= 1);
});

test('the Kotlin and Java fences are tokenized as before', () => {
  for (const [lang, dir, files] of [
    ['kotlin', 'kotlin', ['project-mode.kts', 'exec-task.kts', 'custom-task.kts']],
    ['java', 'java', ['custom-task.java', 'worker.java']],
  ]) {
    for (const file of files) {
      const code = snippet(dir, file);
      assert.deepEqual(tokens(injected, lang, code), tokens(plain, lang, code), file);
    }
  }
});

test('the grammar names its heuristic in one shortcut line and the site config loads it', () => {
  const src = readFileSync(here('../src/groovy-injection.mjs'), 'utf8');
  assert.equal(src.split('\n').filter((l) => l.startsWith('// shortcut:')).length, 1);
  assert.match(readFileSync(here('../astro.config.mjs'), 'utf8'), /langs:\s*\[groovyCalls\]/);
});

test('a control keyword before a bracket is no call', () => {
  const list = tokens(injected, 'groovy', "if (ready) {\n    run()\n} else {\n    stop()\n}\ntry {\n    run()\n} finally {\n}\n");
  for (const word of ['if', 'else', 'try', 'finally']) assert.match(scope(list, word), /^keyword/, word);
  assert.equal(scope(list, 'run'), FUNCTION);
});

test('an ALL_CAPS constant and an import path are no type', () => {
  const list = tokens(injected, 'groovy', 'import sh.ocx.gradle.OcxExec\ndef x = LIMIT\n');
  assert.notEqual(scope(list, 'LIMIT'), TYPE);
  assert.ok(list.every(([, s]) => s !== TYPE), JSON.stringify(list.filter(([, s]) => s === TYPE)));
});

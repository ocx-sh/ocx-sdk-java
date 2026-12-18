// Injection grammar for Shiki's Groovy: Gradle build scripts keep most calls and class names unscoped.
// shortcut: two regex rules, not a parser; the theme should carry them next to its shell injections.
const STATEMENTS = 'if|else|for|while|do|switch|case|catch|try|finally|return|new|throw|assert|synchronized|super|this|default';

export const groovyCalls = {
  name: 'ocx-groovy-calls',
  scopeName: 'ocx.injection.groovy',
  injectTo: ['source.groovy'],
  injectionSelector: 'L:source.groovy -string -comment',
  patterns: [
    // A name before `(` or `{` is a call or a block: `plugins {`, `tasks.register(`, `ocx {`. A name after a type is a
    // declaration, which the grammar scopes itself: taking it over would leave its method rule open.
    { match: `(?<![\\w$@])(?<![\\w>\\]]\\s)(?!(?:${STATEMENTS})\\b)[a-z_$][\\w$]*(?=\\s*[({])`, name: 'entity.name.function.groovy' },
    // A capitalised word with a lower-case letter is a type; ALL_CAPS constants and `a.b.Type` paths are not.
    { match: '(?<![\\w$@.])[A-Z][\\w$]*[a-z][\\w$]*', name: 'entity.name.type.class.groovy' },
  ],
};

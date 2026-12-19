// The Java SDK section of ocx.sh, mounted at /integrations/java/ (a claim in the theme's nav.json, see patches/).
import starlight from '@astrojs/starlight';
import ocxTheme from '@ocx-sh/theme/starlight';
import { defineConfig } from 'astro/config';
import { apiSidebar } from './api/sidebar.mjs';
import { groovyCalls } from './src/groovy-injection.mjs';

const api = apiSidebar();

export default defineConfig({
  base: '/integrations/java/',
  // Starlight reads it before plugins run, so the theme checks it rather than sets it.
  trailingSlash: 'always',
  devToolbar: { enabled: false },
  integrations: [
    starlight({
      title: 'ocx-sdk-java',
      customCss: ['./src/styles/site.css'],
      routeMiddleware: './src/api-route.mjs',
      description: 'Java SDK for OCX and the sh.ocx Gradle plugin.',
      // shortcut: the theme header already links "GitHub" to the org, so this link needs its own name; remove when the theme names it.
      social: [{ icon: 'github', label: 'ocx-sdk-java on GitHub', href: 'https://github.com/ocx-sh/ocx-sdk-java' }],
      editLink: { baseUrl: 'https://github.com/ocx-sh/ocx-sdk-java/edit/main/docs/' },
      // The docs use ```java-run and ```java-no-run style fences (the example module runs them); Shiki has no such grammars.
      expressiveCode: {
        shiki: {
          langs: [groovyCalls],
          langAlias: {
            'java-run': 'java',
            'kotlin-run': 'kotlin',
            'groovy-run': 'groovy',
            'properties-run': 'properties',
            'java-no-run': 'java',
            'kotlin-no-run': 'kotlin',
            'groovy-no-run': 'groovy',
            'properties-no-run': 'properties',
            // A `text` fence has no grammar, so Expressive Code paints it with the dark default colour on a light page
            // (contrast 1.8). The `log` grammar has the same plain look and takes the theme's code colours.
            text: 'log',
          },
        },
      },
      plugins: [ocxTheme()],
      sidebar: [
        { label: 'ocx-sdk-java', link: '/' },
        { label: 'Start', items: ['start/library', 'start/plugin'] },
        {
          label: 'Library guides',
          items: ['library/provide-ocx', 'library/session', 'library/errors', 'library/retry', 'library/stream-and-cancel'],
        },
        {
          label: 'Plugin guides',
          items: ['plugin/tools', 'plugin/exec-task', 'plugin/custom-task', 'plugin/java-task', 'plugin/worker', 'plugin/configuration-time'],
        },
        { label: 'Integration', items: ['ci/reproducible-builds', 'ci/offline-and-mirrors'] },
        { label: 'Concepts', items: ['concepts/layers', 'concepts/plugin-cache'] },
        { label: 'Reference', items: ['reference/library', 'reference/plugin', 'reference/setup-inputs', 'reference/compatibility'] },
        // Beside Reference, not inside it: docs_inventory.py reads every quoted word of a literal items array as a page slug.
        ...(api.length > 0 ? [{ label: 'API', items: api }] : []),
        {
          label: 'Troubleshooting',
          items: [
            'troubleshooting',
            'troubleshooting/find-ocx',
            'troubleshooting/ocx-version',
            'troubleshooting/lock-and-offline',
            'troubleshooting/download',
            'troubleshooting/plugin-setup',
          ],
        },
      ],
    }),
  ],
});

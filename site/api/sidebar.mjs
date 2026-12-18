// The API group of the sidebar: one link per module and one per package, never one per type. Starlight prints the
// sidebar into every page, so a link per type would add its weight to every guide.
import { moduleLabel, optionalData } from './pages.mjs';

/** Sidebar items for `{ label: 'API', items: apiSidebar() }`; empty when no data is present. */
export function apiSidebar(data = optionalData()) {
  if (!data) return [];
  return data.modules.flatMap((m) => [
    { label: moduleLabel(m.name), link: `/api/${m.name}/` },
    ...m.packages.map((p) => ({ label: p.name, link: `/api/${m.name}/${p.name}/` })),
  ]);
}

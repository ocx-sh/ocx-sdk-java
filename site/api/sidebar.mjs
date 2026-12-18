// The API group of the sidebar: one link per module, never one per package or type. Starlight prints the sidebar into
// every page, so each link here is paid by every guide, and the guides sit near their HTML and DOM budgets. A module
// page lists its packages, and the breadcrumb of an API page leads back through the module to the landing page.
import { moduleLabel, optionalData } from './pages.mjs';

/** Sidebar items for `{ label: 'API', items: apiSidebar() }`; empty when no data is present. */
export function apiSidebar(data = optionalData()) {
  if (!data) return [];
  return data.modules.map((m) => ({ label: moduleLabel(m.name), link: `/api/${m.name}/` }));
}

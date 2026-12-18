// The API group of the sidebar: one link per module, never one per package or type. Starlight prints the sidebar into
// every page, so each link here is paid by every guide, and the guides sit near their HTML and DOM budgets. A module
// page lists its packages, and the breadcrumb of an API page leads back through the module to the landing page.
import { loadData } from './data.mjs';
import { moduleLabel } from './pages.mjs';

/** Sidebar items for `{ label: 'API', items: apiSidebar() }`. The data directory is required: a missing one throws. */
export function apiSidebar(data = loadData()) {
  return data.modules.map((m) => ({ label: moduleLabel(m.name), link: `/api/${m.name}/` }));
}

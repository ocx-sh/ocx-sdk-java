// Starlight route middleware for the API pages. The theme builds the breadcrumb trail from the sidebar group that holds
// the current page, and a type page is in no sidebar entry, so its trail would lose the path to it.
import { defineRouteMiddleware } from '@astrojs/starlight/route-data';
import { applyApiRoute } from '../api/pages.mjs';

export const onRequest = defineRouteMiddleware(async (context, next) => {
  // After the theme's own middleware has set `ocxTrail`, whichever way the two are ordered.
  await next();
  const route = context.locals.starlightRoute;
  applyApiRoute(route, context.url.pathname, route.entry.data.title);
});

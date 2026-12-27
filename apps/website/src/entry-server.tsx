import React from 'react';
import { renderToString } from 'react-dom/server';
import { createStaticHandler, createStaticRouter, StaticRouterProvider } from 'react-router';
import { routes } from './routes';
import { head, meta } from './seo';
import { locate, type Load } from './site';

export { sitemap } from './seo';
export { languages, sections } from './site';

export async function render(request: Request, load: Load, nonce: string) {
  const {query, dataRoutes} = createStaticHandler(routes(load));
  const context = await query(request);
  if (context instanceof Response) return context;
  const {pathname} = new URL(request.url);
  const {language} = locate(pathname);
  const {copy} = await load.common(language);
  return {
    html: renderToString(<StaticRouterProvider router={createStaticRouter(dataRoutes, context)} context={context} nonce={nonce}/>),
    head: head(meta(pathname, copy, context.statusCode)), language: pathname === '/privacy' ? 'en' : language, status: context.statusCode,
  };
}

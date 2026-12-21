import React from 'react';
import { renderToString } from 'react-dom/server';
import { createStaticHandler, createStaticRouter, StaticRouterProvider } from 'react-router';
import { routes, type Load } from './routes';

export async function render(request: Request, load: Load) {
  const { query, dataRoutes } = createStaticHandler(routes(load));
  const context = await query(request);
  if (context instanceof Response) return context;
  const router = createStaticRouter(dataRoutes, context);
  return { html: renderToString(<StaticRouterProvider router={router} context={context}/>), status: context.statusCode };
}

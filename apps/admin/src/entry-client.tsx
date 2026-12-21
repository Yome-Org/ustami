import React from 'react';
import { hydrateRoot } from 'react-dom/client';
import { createBrowserRouter, RouterProvider, redirect } from 'react-router';
import { routes } from './routes';

const router = createBrowserRouter(routes(async (search) => {
  const response = await fetch('/metrics' + search);
  if (response.status === 401) throw redirect('/login');
  if (!response.ok) throw new Response('Analytics is unavailable', {status: response.status});
  return response.json();
}));
hydrateRoot(document.getElementById('root')!, <RouterProvider router={router}/>);

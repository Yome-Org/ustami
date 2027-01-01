import React from 'react';
import { hydrateRoot } from 'react-dom/client';
import { createBrowserRouter, RouterProvider, redirect } from 'react-router';
import { routes } from './routes';

const get = async (path: string) => {
  const response = await fetch(path);
  if (response.status === 401) throw redirect('/login');
  if (!response.ok) throw new Response('Data is unavailable', {status: response.status});
  return response.json();
};
const router = createBrowserRouter(routes({summary: search => get('/metrics' + search), emails: () => get('/emails'), usage: search => get('/usage' + search)}));
hydrateRoot(document.getElementById('root')!, <RouterProvider router={router}/>);

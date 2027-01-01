import React from 'react';
import { hydrateRoot } from 'react-dom/client';
import { createBrowserRouter, RouterProvider } from 'react-router';
import { routes } from './routes';

const get = async (path: string) => {
  const response = await fetch(path);
  if (!response.ok) throw new Response('Not available', {status: response.status});
  return response.json();
};
const router = createBrowserRouter(routes({
  common: language => get(`/data/${language}`), sample: (language, section) => get(`/data/${language}/${section}`),
  practice: language => get(`/data/${language}/grammar`), privacy: () => get('/data/privacy'),
}));
hydrateRoot(document.getElementById('root')!, <RouterProvider router={router}/>);

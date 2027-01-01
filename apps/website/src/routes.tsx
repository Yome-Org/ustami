import React from 'react';
import type { RouteObject } from 'react-router';
import { Layout, Missing } from './layout';
import { DeleteProfile } from './pages/delete-profile';
import { ExamPage } from './pages/exam';
import { GrammarPage } from './pages/grammar';
import { Home } from './pages/home';
import { PhrasesPage } from './pages/phrases';
import { Privacy } from './pages/privacy';
import { SectionPage } from './pages/section';
import { Support } from './pages/support';
import { languages, path, sections, type Load } from './site';

const missing = () => { throw new Response('Not found', {status: 404}); };
export const routes = (load: Load): RouteObject[] => languages.map(language => ({
  id: language,
  path: path(language),
  loader: () => load.common(language),
  // The texts of a language do not change while the reader is on the site.
  shouldRevalidate: () => false,
  element: <Layout language={language}/>,
  errorElement: <Missing language={language}/>,
  children: [
    {index: true, element: <Home/>},
    {path: 'exam', element: <ExamPage/>},
    ...sections.map(section => ({path: section, loader: () => load.sample(language, section), element: <SectionPage key={section} section={section}/>})),
    {path: 'grammar', loader: () => load.practice(language), element: <GrammarPage/>},
    {path: 'phrases', element: <PhrasesPage/>},
    {path: 'support', element: <Support/>},
    {path: 'delete-profile', element: <DeleteProfile/>},
    ...(language === 'en' ? [{path: 'privacy', loader: () => load.privacy(), element: <Privacy/>}] : []),
    {path: '*', loader: missing, errorElement: <Missing language={language} inside/>, element: null},
  ],
}));

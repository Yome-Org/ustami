import React, { useEffect } from 'react';
import { Link, Outlet, ScrollRestoration, useLocation, useRouteLoaderData, useRouteError, isRouteErrorResponse } from 'react-router';
import './style.css';
import { head, meta, tags } from './seo';
import { languages, locate, pages, path, publisher, sectionName, sections, type Common, type Language, type Page } from './site';
import { Mark, Outside, To } from './ui';

const Site = React.createContext<Common & {language: Language}>(null!);
export const useSite = () => React.useContext(Site);

export function Layout({language}: {language: Language}) {
  const common = useRouteLoaderData(language) as Common;
  const {pathname} = useLocation();
  useEffect(() => {
    document.documentElement.lang = pathname === '/privacy' ? 'en' : language;
    const next = document.createElement('template');
    next.innerHTML = head(meta(pathname, common.copy));
    document.head.querySelectorAll(tags).forEach(tag => tag.remove());
    document.head.append(next.content);
  }, [pathname, common, language]);
  return <Site.Provider value={{...common, language}}>
    <a className="skip" href="#content">{common.copy.nav.skip}</a>
    <Header/>
    <main id="content" tabIndex={-1}><Outlet/></main>
    <Footer/>
    <ScrollRestoration/>
  </Site.Provider>;
}

const names: Record<Language, string> = {en: 'English', de: 'Deutsch', ru: '\u0420\u0443\u0441\u0441\u043a\u0438\u0439', uk: '\u0423\u043a\u0440\u0430\u0457\u043d\u0441\u044c\u043a\u0430'};
function Languages() {
  const {language, copy} = useSite();
  const {page} = locate(useLocation().pathname);
  const target = (pages as readonly string[]).includes(page) ? page : '';
  return <nav className="languages" aria-label={copy.nav.language}>{languages.map(code =>
    <Link key={code} to={path(code, target)} hrefLang={code} lang={code} aria-current={code === language ? 'true' : undefined}>{names[code]}</Link>)}</nav>;
}

/** The pages about what the app trains besides the exam. */
const practice = ['grammar', 'phrases'] as const;

function Header() {
  const {language, copy} = useSite();
  const {key} = useLocation();
  // The menu closes when the reader has chosen a page.
  return <header className="top">
    <To language={language} className="brand" aria-label={copy.nav.home}><Mark/><span>Ustami</span></To>
    <nav className="links" aria-label={copy.nav.menu}>
      <To language={language} page="exam">{copy.nav.exam}</To>
      {sections.map(section => <To key={section} language={language} page={section} lang="de">{sectionName[section]}</To>)}
      {practice.map(page => <To key={page} language={language} page={page}>{copy.nav[page]}</To>)}
    </nav>
    <details className="menu" key={key}>
      <summary><span className="code">{language.toUpperCase()}</span><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M4 9h16M4 15h16"/></svg><span className="hidden">{copy.nav.menu}</span></summary>
      <div className="sheet">
        <nav className="pages" aria-label={copy.nav.sections}>
          <To language={language} page="exam">{copy.nav.exam}</To>
          {sections.map(section => <To key={section} language={language} page={section} lang="de">{sectionName[section]}</To>)}
          {practice.map(page => <To key={page} language={language} page={page}>{copy.nav[page]}</To>)}
          <To language={language} page="support">{copy.nav.support}</To>
        </nav>
        <Languages/>
      </div>
    </details>
  </header>;
}

function Footer() {
  const {language, copy} = useSite();
  const groups: [string, [Page | 'privacy', string][]][] = [
    [copy.footer.sections, sections.map(section => [section, sectionName[section]])],
    [copy.footer.practice, practice.map(page => [page, copy.nav[page]])],
    [copy.footer.project, [['exam', copy.nav.exam], ['support', copy.nav.support], ['privacy', copy.nav.privacy]]],
  ];
  return <footer className="foot"><div className="wrap">
    <div className="about"><To language={language} className="brand" aria-label={copy.nav.home}><Mark/><span>Ustami</span></To><p>{copy.footer.disclaimer}</p>
      <address><b>{copy.footer.publisher}</b>{publisher.name}<br/>{publisher.address}<br/><a href={`mailto:${publisher.email}`}>{publisher.email}</a></address></div>
    {groups.map(([title, links]) => <nav key={title} aria-label={title}><h2>{title}</h2>{links.map(([page, label]) => <To key={page} language={language} page={page}>{label}</To>)}
      {title === copy.footer.project && <><a href={publisher.imprint} rel="noopener">{copy.footer.imprint}</a><Outside>GitHub</Outside></>}</nav>)}
    <div className="tail"><Languages/><p>{copy.footer.licences}</p></div>
  </div></footer>;
}

export function Missing({language, inside}: {language: Language; inside?: boolean}) {
  const error = useRouteError();
  const common = useRouteLoaderData(language) as Common | undefined;
  if (!isRouteErrorResponse(error)) console.error(error);
  const copy = common?.copy.missing;
  const content = <section className="lost"><h1>{copy?.title ?? 'Something went wrong'}</h1><p>{copy?.text ?? 'Try to load the page again.'}</p>
    <Link className="button" to={path(language)}>{copy?.home ?? 'Go to the home page'}</Link></section>;
  return inside ? content : <main>{content}</main>;
}

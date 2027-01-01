import { languages, locate, origin, pages, path, publisher, sectionName, sections, type Copy, type Language, type Section } from './site';

export type Meta = {language: Language; title: string; description: string; canonical: string | null; alternates: [string, string][]; data: object[]};

/** Everything a search engine reads outside the visible page. */
export function meta(pathname: string, copy: Copy, status = 200): Meta {
  const {language, page} = locate(pathname);
  const known = (pages as readonly string[]).includes(page) || pathname === '/privacy';
  if (status !== 200 || !known) return {language, title: `${copy.missing.title} · Ustami`, description: copy.missing.text, canonical: null, alternates: [], data: []};
  const url = (code: Language, name = page) => origin + path(code, name);
  if (page === 'privacy') return {language: 'en', title: 'Privacy policy · Ustami', description: 'What the Ustami app stores, what it sends to OpenAI and Google and how to delete it.', canonical: url('en'), alternates: [], data: []};
  const section = sections.find(name => name === page) as Section | undefined;
  const training = page === 'grammar' || page === 'phrases' ? page : undefined;
  const own = section ? copy.sections[section] : training ? copy[training] : page === 'exam' ? copy.exam : page === 'support' ? copy.support : page === 'delete-profile' ? copy.deletion : copy.home;
  const company = {'@type': 'Organization', name: publisher.name, address: publisher.address, email: publisher.email};
  const app = {'@type': 'SoftwareApplication', '@id': `${origin}/#app`, name: 'Ustami', url: url(language, ''), applicationCategory: 'EducationalApplication',
    operatingSystem: 'iOS, iPadOS, macOS, Android', inLanguage: [...languages], description: copy.home.description, isAccessibleForFree: true,
    image: `${origin}/icon-512.png`, publisher: company, offers: {'@type': 'Offer', price: '0', priceCurrency: 'EUR'}};
  const data: object[] = page === '' ? [
    {'@type': 'WebSite', '@id': `${origin}/#site`, name: 'Ustami', url: origin, inLanguage: language, publisher: company},
    app,
    {'@type': 'FAQPage', inLanguage: language, mainEntity: copy.home.faq.items.map(([question, answer]) => ({'@type': 'Question', name: question, acceptedAnswer: {'@type': 'Answer', text: answer}}))},
  ] : [
    {'@type': 'BreadcrumbList', itemListElement: [{'@type': 'ListItem', position: 1, name: 'Ustami', item: url(language, '')},
      {'@type': 'ListItem', position: 2, name: section ? sectionName[section] : training ? copy.nav[training] : page === 'exam' ? copy.exam.nav : page === 'delete-profile' ? copy.deletion.nav : copy.support.nav, item: url(language)}]},
    ...(section || training || page === 'exam' ? [{'@type': 'LearningResource', name: own.title, description: own.description, url: url(language), inLanguage: language, teaches: 'Deutsch als Fremdsprache',
      educationalLevel: training ? 'A1-C2' : 'B1', isAccessibleForFree: true, learningResourceType: section || training ? 'Practice problem' : 'Overview', isPartOf: {'@id': `${origin}/#app`}}] : []),
  ];
  return {language, title: own.title, description: own.description, canonical: url(language), data: [{'@context': 'https://schema.org', '@graph': data}],
    alternates: [...languages.map(code => [code, url(code)] as [string, string]), ['x-default', url('en')]]};
}

const escape = (text: string) => text.replace(/&/g, '&amp;').replace(/"/g, '&quot;').replace(/</g, '&lt;');
const locale: Record<Language, string> = {en: 'en_GB', de: 'de_DE', ru: 'ru_RU', uk: 'uk_UA'};
/** The tags of `head`, to replace them when the reader moves to another page without a reload. */
export const tags = 'title, meta[name=description], meta[name=robots], link[rel=canonical], link[rel=alternate], meta[property^="og:"], meta[name="twitter:card"], script[type="application/ld+json"]';
export const head = ({language, title, description, canonical, alternates, data}: Meta) => [
  `<title>${escape(title)}</title>`,
  `<meta name="description" content="${escape(description)}">`,
  canonical ? `<link rel="canonical" href="${canonical}">` : '<meta name="robots" content="noindex">',
  ...alternates.map(([code, href]) => `<link rel="alternate" hreflang="${code}" href="${href}">`),
  '<meta property="og:site_name" content="Ustami">', '<meta property="og:type" content="website">',
  `<meta property="og:title" content="${escape(title)}">`, `<meta property="og:description" content="${escape(description)}">`,
  ...(canonical ? [`<meta property="og:url" content="${canonical}">`] : []),
  `<meta property="og:locale" content="${locale[language]}">`,
  `<meta property="og:image" content="${origin}/share-${language}.jpg">`, '<meta property="og:image:width" content="1200">', '<meta property="og:image:height" content="630">',
  '<meta name="twitter:card" content="summary_large_image">',
  ...data.map(entry => `<script type="application/ld+json">${JSON.stringify(entry).replace(/</g, '\\u003c')}</script>`),
].join('\n');

export const sitemap = () => `<?xml version="1.0" encoding="UTF-8"?>
<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9" xmlns:xhtml="http://www.w3.org/1999/xhtml">
${pages.flatMap(page => languages.map(language => `<url><loc>${origin}${path(language, page)}</loc>${[...languages.map(code => [code, code]), ['x-default', 'en']]
    .map(([code, target]) => `<xhtml:link rel="alternate" hreflang="${code}" href="${origin}${path(target as Language, page)}"/>`).join('')}</url>`)).join('\n')}
<url><loc>${origin}/privacy</loc></url>
</urlset>
`;

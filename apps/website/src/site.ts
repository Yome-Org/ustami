import type en from './locales/en.json';

export type Copy = typeof en;
export const languages = ['en', 'de', 'ru', 'uk'] as const;
export type Language = typeof languages[number];
export const sections = ['lesen', 'sprachbausteine', 'hoeren', 'schreiben'] as const;
export type Section = typeof sections[number];
export const sectionName: Record<Section, string> = {lesen: 'Lesen', sprachbausteine: 'Sprachbausteine', hoeren: 'Hören', schreiben: 'Schreiben'};
/** Pages that exist in every language. The home page has an empty name. */
export const pages = ['', 'exam', ...sections, 'grammar', 'phrases', 'support', 'delete-profile'] as const;
export type Page = typeof pages[number];

export const origin = 'https://ustami.org';
export const repository = 'https://github.com/Yome-Org/ustami';
export const supportEmail = 'support@yome.network';
/** The operator of the service. The imprint of the company names its representative and register entry. */
export const publisher = {name: 'Yome Network UG (haftungsbeschränkt)', address: 'Kolonnenstraße 8, 10827 Berlin, Germany', email: 'info@yome.network', imprint: 'https://yome.network/legal/imprint'};
/** Addresses of the published apps. While one is null, its button says that the app is coming. */
export const stores: Record<'ios' | 'android', string | null> = {ios: null, android: null};

/** English lives at the root, the other languages in their own folder. */
export const path = (language: Language, page: Page | string = '') => {
  const parts = [language === 'en' ? '' : language, page].filter(Boolean);
  return `/${parts.join('/')}`;
};
export const locate = (pathname: string): {language: Language; page: string} => {
  const [first = '', ...rest] = pathname.split('/').filter(Boolean);
  const language = languages.find(code => code !== 'en' && code === first);
  return language ? {language, page: rest.join('/')} : {language: 'en', page: [first, ...rest].filter(Boolean).join('/')};
};

export type Part = {id: string; section: Section; label: string; items: number; points: number};
export type Exam = {parts: Part[]; minutes: Record<string, number>; total: number; pass: number; writing: number};
export type Item = {prompt: string | null; options: string[]; answer: number; explanation: string};
/** A task as the page shows it, answers included: it is practice and nothing is scored on the server. */
export type Sample = {passage: string | null; prompt: string | null; points: string[]; items: Item[]; audio: string | null; credit: string | null};
/** One question of short practice with its solution, which the page explains at once, like the app. */
export type Exercise = {skill: string; prompt: string; solution: string; context: string | null; hint: string | null; options: string[]; answer: number; explanation: string; note: string | null};
export type Practice = {amount: number; skills: {id: string; label: string}[]; levels: {level: string; exercises: Exercise[]}[]};
export type Common = {copy: Copy; exam: Exam};
export type Load = {
  common: (language: Language) => Promise<Common>;
  sample: (language: Language, section: Section) => Promise<Sample>;
  practice: (language: Language) => Promise<Practice>;
  privacy: () => Promise<{markdown: string}>;
};
export const fill = (text: string, values: Record<string, string | number>) => text.replace(/\{(\w+)\}/g, (_, name) => String(values[name] ?? ''));
export const number = (value: number, language: Language) => new Intl.NumberFormat(language === 'en' ? 'en-GB' : language).format(value);

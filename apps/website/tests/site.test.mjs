// Asks the built site for every page, like a search engine that runs no scripts. Needs `npm run build`.
import assert from 'node:assert/strict';
import { spawn } from 'node:child_process';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';

const port = 8193, base = `http://127.0.0.1:${port}`, origin = 'https://ustami.org';
const languages = ['en', 'de', 'ru', 'uk'], pages = ['', 'exam', 'lesen', 'sprachbausteine', 'hoeren', 'schreiben', 'grammar', 'phrases', 'support', 'delete-profile'];
const path = (language, page) => `/${[language === 'en' ? '' : language, page].filter(Boolean).join('/')}`;
const get = url => fetch(base + url, {redirect: 'manual'});
const all = (html, pattern) => [...html.matchAll(pattern)].map(match => match[1]);
let server;
before(async () => {
  server = spawn(process.execPath, ['server.ts'], {cwd: fileURLToPath(new URL('..', import.meta.url)), env: {...process.env, NODE_ENV: 'production', WEBSITE_PORT: port}, stdio: ['ignore', 'ignore', 'inherit']});
  for (let left = 50; left; left--) {
    if (await get('/health').then(response => response.ok, () => false)) return;
    await new Promise(resolve => setTimeout(resolve, 200));
  }
  throw new Error('The website did not start');
});
after(() => server.kill());

test('every page is complete in the first HTML, in its own language and with its translations', async () => {
  const titles = new Set(), files = new Set(), links = new Set();
  for (const language of languages) for (const page of pages) {
    const url = path(language, page), response = await get(url), html = await response.text();
    assert.equal(response.status, 200, url);
    assert.match(html, new RegExp(`<html lang="${language}">`), url);
    assert.equal(all(html, /<h1[ >]/g).length, 1, url);
    assert.deepEqual(all(html, /<link rel="canonical" href="([^"]+)"/g), [origin + url], url);
    assert.deepEqual(all(html, /rel="alternate" hreflang="[^"]+" href="([^"]+)"/g), [...languages.map(code => origin + path(code, page)), origin + path('en', page)], url);
    const description = html.match(/<meta name="description" content="([^"]+)"/)[1];
    assert.ok(description.length >= 70 && description.length <= 190, `${url}: description of ${description.length} characters`);
    assert.match(html, /<footer.*<a href="https:\/\/yome\.network\/legal\/imprint"/s, `${url}: every page leads to the imprint`);
    titles.add(html.match(/<title>([^<]+)<\/title>/)[1]);
    for (const data of all(html, /<script type="application\/ld\+json">(.+?)<\/script>/g)) JSON.parse(data);
    for (const image of html.match(/<img [^>]+>/g) ?? []) assert.match(image, / alt="/, url);
    // The nonce is random and may contain these letters itself.
    assert.doesNotMatch(html.replace(/ nonce="[^"]+"/g, ''), /\{\w+\}<|>undefined<|NaN/, url);
    all(html, /(?:src|srcSet|href)="(\/[^"]+\.\w+)"/g).concat(all(html, /property="og:image" content="https:\/\/ustami\.org([^"]+)"/g)).forEach(file => files.add(file));
    all(html, /<a [^>]*href="(\/[^".#]*)"/g).forEach(link => links.add(link));
  }
  assert.equal(titles.size, languages.length * pages.length, 'every page has its own title');
  // In groups: the system refuses connections when more than about a hundred arrive at once.
  const addresses = [...files, ...links], broken = [];
  while (addresses.length) await Promise.all(addresses.splice(0, 20).map(async url => {
    const response = await get(url);
    await response.arrayBuffer();
    if (response.status !== 200) broken.push([url, response.status]);
  }));
  assert.deepEqual(broken, []);
});

test('a profile can be deleted without the app: support and the policy lead to a request by email', async () => {
  for (const language of languages) {
    const url = path(language, 'delete-profile');
    assert.match(await (await get(url)).text(), /<a class="button" href="mailto:support@yome\.network\?subject=[^"]*Ustami[^"]*"/, url);
    assert.ok((await (await get(path(language, 'support'))).text()).includes(`href="${url}"`), url);
  }
  assert.match(await (await get('/privacy')).text(), /href="https:\/\/ustami\.org\/delete-profile"/);
});

test('the sitemap lists the pages, other addresses lead to them or answer 404', async () => {
  const sitemap = all(await (await get('/sitemap.xml')).text(), /<loc>([^<]+)<\/loc>/g);
  assert.deepEqual(sitemap.sort(), [...languages.flatMap(language => pages.map(page => origin + path(language, page))), `${origin}/privacy`].sort());
  assert.match(await (await get('/robots.txt')).text(), /Sitemap: https:\/\/ustami\.org\/sitemap\.xml/);
  assert.equal((await get('/privacy')).status, 200);
  for (const [from, to] of [['/de/', '/de'], ['/en', '/'], ['/en/lesen/?a=1', '/lesen?a=1'], ['//example.org/', '/example.org']]) {
    const response = await get(from);
    assert.deepEqual([response.status, response.headers.get('location')], [301, to], from);
  }
  for (const url of ['/nothing', '/ru/nothing', '/de/privacy']) {
    const response = await get(url);
    assert.equal(response.status, 404, url);
    assert.match(await response.text(), /<meta name="robots" content="noindex">/, url);
  }
  const {headers} = await get('/');
  assert.match(headers.get('content-security-policy'), /script-src 'self' 'nonce-/);
});

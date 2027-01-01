import { randomBytes } from 'node:crypto';
import { readFile } from 'node:fs/promises';
import express from 'express';
import { common, mediaOrigin, practice, privacy, sample } from './content.ts';

const app = express();
const production = process.env.NODE_ENV === 'production';
const port = Number(process.env.WEBSITE_PORT ?? 8093);
const load = {common, sample, practice, privacy};
app.disable('x-powered-by');
app.set('strict routing', true);
const vite = production ? undefined : await (await import('vite')).createServer({server: {middlewareMode: true}, appType: 'custom'});
const entry = async () => (production ? import(/* @vite-ignore */ new URL('dist/server/entry-server.js', import.meta.url).href) : vite!.ssrLoadModule('/src/entry-server.tsx')) as Promise<typeof import('./src/entry-server')>;

app.use((_, res, next) => {
  res.set({'X-Content-Type-Options': 'nosniff', 'Referrer-Policy': 'strict-origin-when-cross-origin', 'Permissions-Policy': 'camera=(), microphone=(), geolocation=()'});
  next();
});
app.get('/health', (_, res) => { res.json({status: 'ok'}); });
app.get('/sitemap.xml', async (_, res) => { res.type('application/xml').send((await entry()).sitemap()); });
// The browser asks for the same data when the reader moves to another page without a reload.
app.get('/data/:language{/:section}', async (req, res) => {
  const {languages, sections} = await entry();
  const language = languages.find(code => code === req.params.language), section = sections.find(name => name === req.params.section);
  res.set('Cache-Control', 'public, max-age=300');
  if (req.params.language === 'privacy' && !req.params.section) { res.json(await privacy()); return; }
  if (language && req.params.section === 'grammar') { res.json(await practice(language)); return; }
  if (!language || (req.params.section && !section)) { res.sendStatus(404); return; }
  res.json(section ? await sample(language, section) : await common(language));
});
if (vite) app.use(vite.middlewares);
else {
  app.use('/assets', express.static('dist/client/assets', {maxAge: '1y', immutable: true, fallthrough: false}));
  app.use(express.static('dist/client', {maxAge: '1d', index: false, redirect: false}));
}
app.get(/.*/, async (req, res) => {
  const url = new URL(`http://localhost:${port}${req.originalUrl}`);
  // One address for one page: /de/ and /en lead to /de and /.
  const tidy = url.pathname.replace(/\/{2,}/g, '/').replace(/^\/en(?=\/|$)/, '').replace(/(.)\/$/, '$1') || '/';
  if (tidy !== url.pathname) { res.redirect(301, tidy + url.search); return; }
  let template = await readFile(production ? 'dist/client/index.html' : 'index.html', 'utf8');
  if (vite) template = await vite.transformIndexHtml(req.originalUrl, template);
  const nonce = randomBytes(16).toString('base64');
  const result = await (await entry()).render(new Request(url), load, nonce);
  if (result instanceof Response) { res.redirect(result.status, result.headers.get('location') ?? '/'); return; }
  res.status(result.status).type('html').set('Cache-Control', result.status === 200 ? 'public, max-age=300' : 'no-store');
  if (production) res.set('Content-Security-Policy', ["default-src 'self'", `script-src 'self' 'nonce-${nonce}'`, "style-src 'self' 'unsafe-inline'", "img-src 'self' data:",
    `media-src 'self' ${mediaOrigin}`, "object-src 'none'", "base-uri 'none'", "form-action 'none'", "frame-ancestors 'none'"].join('; '));
  res.send(template.replace('<html lang="en">', `<html lang="${result.language}">`).replace('<!--head-->', () => result.head).replace('<!--app-->', () => result.html));
});
app.listen(port, process.env.WEBSITE_HOST ?? '127.0.0.1');

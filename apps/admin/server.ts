import { readFile } from 'node:fs/promises';
import { randomUUID, timingSafeEqual } from 'node:crypto';
import express from 'express';

const app = express();
const production = process.env.NODE_ENV === 'production';
const port = Number(process.env.ADMIN_PORT ?? 8092);
const api = process.env.USTAMI_API ?? 'http://127.0.0.1:8091';
const owner = process.env.USTAMI_OWNER_TOKEN;
if (!owner) throw new Error('Set USTAMI_OWNER_TOKEN before starting admin');
const sessions = new Map<string, number>();
const maxAge = 8 * 60 * 60 * 1000;
const cookie = { httpOnly: true, sameSite: 'strict' as const, secure: process.env.USTAMI_HTTPS === '1', path: '/' };
const sessionId = (request: express.Request) => request.headers.cookie?.match(/(?:^|; )ustami_session=([\w-]+)/)?.[1] ?? '';
const authorized = (request: express.Request) => (sessions.get(sessionId(request)) ?? 0) > Date.now();
const analytics = (report: 'summary' | 'usage') => async (search: string) => {
  const target = new URL(`/internal/analytics/v1/${report}`, api);
  const filters = new URLSearchParams(search);
  for (const key of ['from', 'to']) {
    const value = filters.get(key);
    if (value) target.searchParams.set(key, value);
  }
  const response = await fetch(target, {
    headers: {authorization: `Bearer ${owner}`}, signal: AbortSignal.timeout(5000),
  });
  if (!response.ok) throw new Response('Analytics unavailable', {status: response.status === 400 ? 400 : 502});
  return response.json();
};
const load = analytics('summary');
const loadUsage = analytics('usage');
const loadEmails = async () => {
  const response = await fetch(new URL('/internal/mail/v1/templates', api), {
    headers: {authorization: `Bearer ${owner}`}, signal: AbortSignal.timeout(5000),
  });
  if (!response.ok) throw new Response('Emails unavailable', {status: 502});
  return response.json();
};
app.disable('x-powered-by');
// Behind a proxy set its address or loopback, otherwise all sign-in attempts come from one address.
if (process.env.ADMIN_TRUST_PROXY) app.set('trust proxy', process.env.ADMIN_TRUST_PROXY);
const loginWindow = 15 * 60 * 1000;
const failures = new Map<string, {count: number; until: number}>();
app.use(express.urlencoded({extended: false, limit: '4kb'}));
app.use((_, res, next) => { res.set('Cache-Control', 'no-store'); next(); });
app.post('/login', (req, res) => {
  const now = Date.now();
  for (const [address, entry] of failures) if (entry.until <= now) failures.delete(address);
  const address = req.ip ?? '';
  const failed = failures.get(address);
  if (failed && failed.count >= 10) {
    res.status(429).set('Retry-After', String(Math.ceil((failed.until - now) / 1000))).type('text').send('Too many sign-in attempts. Try again later.');
    return;
  }
  const candidate = Buffer.from(typeof req.body.token === 'string' ? req.body.token : '');
  const expected = Buffer.from(owner);
  if (candidate.length !== expected.length || !timingSafeEqual(candidate, expected)) {
    failures.set(address, {count: (failed?.count ?? 0) + 1, until: failed?.until ?? now + loginWindow});
    res.status(401).type('text').send('Wrong owner key.');
    return;
  }
  failures.delete(address);
  for (const [id, expires] of sessions) if (expires <= Date.now()) sessions.delete(id);
  const id = randomUUID();
  sessions.set(id, Date.now() + maxAge);
  res.cookie('ustami_session', id, {...cookie, maxAge}).redirect(303, '/admin/analytics');
});
app.post('/logout', (req, res) => {
  sessions.delete(sessionId(req));
  res.clearCookie('ustami_session', cookie).redirect(303, '/login');
});
app.get('/', (req, res) => res.redirect(authorized(req) ? '/admin/analytics' : '/login'));
app.get('/metrics', async (req, res) => {
  if (!authorized(req)) { res.sendStatus(401); return; }
  try { res.json(await load(new URL(req.originalUrl, 'http://localhost').search)); }
  catch (error) { res.sendStatus(error instanceof Response ? error.status : 502); }
});
app.get('/usage', async (req, res) => {
  if (!authorized(req)) { res.sendStatus(401); return; }
  try { res.json(await loadUsage(new URL(req.originalUrl, 'http://localhost').search)); }
  catch (error) { res.sendStatus(error instanceof Response ? error.status : 502); }
});
app.get('/usage.csv', async (req, res) => {
  if (!authorized(req)) { res.sendStatus(401); return; }
  try {
    const {days} = await loadUsage(new URL(req.originalUrl, 'http://localhost').search) as {days: Record<string, string | number>[]};
    const rows = [Object.keys(days[0]), ...days.map((day) => Object.values(day))];
    res.attachment('ustami-usage.csv').type('text/csv').send(rows.map((row) => row.join(',')).join('\n') + '\n');
  } catch (error) { res.sendStatus(error instanceof Response ? error.status : 502); }
});
app.get('/emails', async (req, res) => {
  if (!authorized(req)) { res.sendStatus(401); return; }
  try { res.json(await loadEmails()); } catch { res.sendStatus(502); }
});
// The address or number of a profile is only in the body, never in the URL. Only a page of the admin panel itself may send it.
app.post('/profiles/:step', express.json({limit: '4kb'}), async (req, res) => {
  if (!authorized(req)) { res.sendStatus(401); return; }
  if (req.get('sec-fetch-site') !== 'same-origin') { res.sendStatus(403); return; }
  const step = req.params.step;
  if (step !== 'find' && step !== 'delete') { res.sendStatus(404); return; }
  try {
    const response = await fetch(new URL(`/internal/profiles/v1/${step}`, api), {
      method: 'POST', headers: {authorization: `Bearer ${owner}`, 'content-type': 'application/json'},
      body: JSON.stringify(step === 'find' && req.body?.id === undefined ? {email: String(req.body?.email ?? '')} : {id: String(req.body?.id ?? ''), ...(step === 'delete' && {version: String(req.body?.version ?? '')})}), signal: AbortSignal.timeout(30_000),
    });
    if (step === 'find' && response.ok) { res.set('cache-control', 'no-store').json(await response.json()); return; }
    res.sendStatus([204, 400, 404, 409].includes(response.status) ? response.status : 502);
  } catch { res.sendStatus(502); }
});
app.get('/export.csv', async (req, res) => {
  if (!authorized(req)) { res.sendStatus(401); return; }
  try {
    const rows = Object.entries(await load(new URL(req.originalUrl, 'http://localhost').search)).map(([key, value]) => `${key},${value}`);
    res.attachment('ustami.csv').type('text/csv').send(['metric,value', ...rows].join('\n') + '\n');
  } catch { res.sendStatus(502); }
});
const vite = production ? undefined : await (await import('vite')).createServer({
  server: { middlewareMode: true }, appType: 'custom',
});
if (vite) app.use(vite.middlewares);
else app.use('/assets', express.static('dist/client/assets', {maxAge: '1y', immutable: true}));
app.get(/.*/, async (req, res) => {
  if (req.path.startsWith('/admin/') && !authorized(req)) { res.redirect('/login'); return; }
  const url = new URL(req.originalUrl, `http://localhost:${port}`);
  let template = await readFile(production ? 'dist/client/index.html' : 'index.html', 'utf8');
  if (vite) template = await vite.transformIndexHtml(req.originalUrl, template);
  const entry = production ? await import('./dist/server/entry-server.js') : await vite!.ssrLoadModule('/src/entry-server.tsx');
  const result = await entry.render(new Request(url), {summary: load, emails: loadEmails, usage: loadUsage});
  if (result instanceof Response) {
    res.status(result.status);
    result.headers.forEach((value, name) => res.setHeader(name, value));
    res.send(await result.text());
    return;
  }
  res.status(result.status).type('html').send(template.replace('<!--app-->', () => result.html));
});
app.listen(port, process.env.ADMIN_HOST ?? '127.0.0.1');

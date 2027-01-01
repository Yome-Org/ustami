import { createServer } from 'node:http';
import { spawn } from 'node:child_process';

const preview = (language, heading) => ({language, subject: '482913 is your Ustami code', text: `${heading}\n\n482913`,
  html: `<body style="margin:0;padding:40px;background:#f2f5ee;font-family:sans-serif"><h1>${heading}</h1><p>482913</p></body>`});
const emails = {from: 'Ustami <login@example.org>', configured: true, daily_limit: 100, sent_today: 7, failed_today: 0,
  templates: [{id: 'login-code', title: 'Sign-in code', trigger: 'A learner asks for a code to sign in or to create a profile.',
    previews: [preview('en', 'Your sign-in code'), preview('de', 'Beispiel')]}]};

// One profile, which is gone once it has been deleted.
const profiles = new Set(['learner@example.org']);

const upstream = createServer(async (request, response) => {
  const url = new URL(request.url, 'http://localhost');
  if (url.pathname.startsWith('/internal/profiles/v1/')) {
    let body = '';
    for await (const chunk of request) body += chunk;
    const {email} = JSON.parse(body);
    const known = url.pathname.endsWith('/delete') ? profiles.delete(email) : profiles.has(email);
    response.writeHead(request.headers.authorization !== 'Bearer visual-fixture' ? 403 : email === 'broken@example.org' ? 500 : known ? 204 : 404).end();
    return;
  }
  if (url.pathname === '/internal/mail/v1/templates') {
    response.setHeader('content-type', 'application/json');
    response.end(JSON.stringify(emails));
    return;
  }
  const empty = url.searchParams.get('from') === '2030-01-01';
  response.setHeader('content-type', 'application/json');
  response.end(JSON.stringify({
    started: empty ? 0 : 42, submitted: empty ? 0 : 30, viewed: empty ? 0 : 28,
    practiced: empty ? 0 : 19, retested: empty ? 0 : 12, sections: empty ? 0 : 35,
    eligible_7d: empty ? 0 : 38, completed_7d: empty ? 0 : 12,
    feedback_calls: empty ? 0 : 24, feedback_failures: empty ? 0 : 2, feedback_p95_ms: empty ? 0 : 4400,
  }));
});
upstream.listen(18911, '127.0.0.1');
const admin = spawn(process.execPath, ['--import', 'tsx', 'server.ts'], {
  env: {...process.env, NODE_ENV:'production', USTAMI_OWNER_TOKEN:'visual-fixture',
    USTAMI_API:'http://127.0.0.1:18911', ADMIN_PORT:'18912'},
  stdio:'inherit',
});
const stop = () => { admin.kill(); upstream.close(); };
process.on('SIGTERM', stop);
process.on('SIGINT', stop);
admin.on('exit', (code) => { upstream.close(); process.exitCode = code ?? 0; });

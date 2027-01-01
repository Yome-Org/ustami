import { createServer } from 'node:http';
import { spawn } from 'node:child_process';

const preview = (language, heading) => ({language, subject: '482913 is your Ustami code', text: `${heading}\n\n482913`,
  html: `<body style="margin:0;padding:40px;background:#f2f5ee;font-family:sans-serif"><h1>${heading}</h1><p>482913</p></body>`});
const emails = {from: 'Ustami <login@example.org>', configured: true, daily_limit: 100, sent_today: 7, failed_today: 0,
  templates: [{id: 'login-code', title: 'Sign-in code', trigger: 'A learner asks for a code to sign in or to create a profile.',
    previews: [preview('en', 'Your sign-in code'), preview('de', 'Beispiel')]}]};

// Profiles by address. Many guests are part of the first one, and another guest joins before the first deletion.
// The first deletion of the second one works, but its answer is an error, and the address signs in again.
const number = digit => `${digit.repeat(8)}-0000-4000-8000-000000000000`;
const profiles = new Map([['learner@example.org', number('1')], ['returned@example.org', number('2')], ['guest', number('4')]]);
const joined = Array.from({length: 150}, (_, index) => `aaaaaaaa-0000-4000-8000-${String(index).padStart(12, '0')}`);
const version = () => `version ${joined.length}`;
function profile(step, {email, id, version: known}) {
  if (email === 'broken@example.org') return [500];
  const owner = [...profiles].find(entry => entry[0] === email || entry[1] === id)?.[0];
  if (step === 'find') return owner ? [200, {id: profiles.get(owner), created_at: owner === 'guest' ? null : '2029-12-24T10:30:00Z', joined: owner === 'learner@example.org' ? joined : [], version: version()}] : [404];
  if (!owner) return [404];
  if (owner === 'learner@example.org' && joined.length === 150) joined.push(number('b'));
  if (owner === 'learner@example.org' && known !== version()) return [409];
  profiles.delete(owner);
  if (owner !== 'returned@example.org' || id !== number('2')) return [204];
  profiles.set(owner, number('3'));
  return [500];
}

// A month with a growing use, a failure and a speech limit that is nearly reached. The period does not change the sample.
const days = Array.from({length: 30}, (_, index) => ({day: new Date(Date.UTC(2029, 11, 3 + index)).toISOString().slice(0, 10),
  ai_spent_micros: index * 4100 + index % 5 * 9000, ai_reserved_micros: 0, ai_refusals: index === 20 ? 2 : 0, ai_calls: index * 2, ai_failures: index === 12 ? 3 : 0,
  speech_characters: index < 8 ? 0 : index * 610 + index % 4 * 2400, speech_recordings: index < 8 ? 0 : index * 11, speech_failures: index === 25 ? 1 : 0, speech_refusals: 0}));
const budget = {spent_micros: 154_900, reserved_micros: 5_100, refusals: 2, paused: false};
const usage = {as_of: '2030-01-01T09:30:00Z', from: '2029-12-03', to: '2030-01-02', days,
  ai: {configured: true, model: 'sample-model', daily_limit_micros: 500_000, phrase_limit_micros: 200_000, today: budget, month: {...budget, spent_micros: 2_310_000}, phrases_today_micros: 48_000,
    operations: [{operation: 'writing_feedback', calls: 310, failures: 3, unknown: 1, input_tokens: 812_000, output_tokens: 402_000, cost_micros: 1_640_000, priced_calls: 305, estimated_micros: 5_000, p95_ms: 9400},
      {operation: 'phrase_cards', calls: 560, failures: 0, unknown: 0, input_tokens: 930_000, output_tokens: 311_000, cost_micros: 268_000, priced_calls: 560, estimated_micros: 0, p95_ms: 7100}],
    errors: [{operation: 'writing_feedback', error: 'invalid_result', calls: 3, last_day: '2029-12-15'}]},
  speech: {configured: true, monthly_limit: 500_000, month_characters: 421_500, counted_since: '2029-12-11'},
  alerts: {configured: false, pending: 1, recent: [{kind: 'ai_budget', day: '2029-12-23', body: 'The daily AI budget is used up.', sent: false}]}};

const upstream = createServer(async (request, response) => {
  const url = new URL(request.url, 'http://localhost');
  if (url.pathname.startsWith('/internal/profiles/v1/')) {
    let body = '';
    for await (const chunk of request) body += chunk;
    const [status, found] = request.headers.authorization === 'Bearer visual-fixture' ? profile(url.pathname.split('/').at(-1), JSON.parse(body)) : [403];
    response.writeHead(status, {'content-type': 'application/json'}).end(found && JSON.stringify(found));
    return;
  }
  if (url.pathname === '/internal/mail/v1/templates') {
    response.setHeader('content-type', 'application/json');
    response.end(JSON.stringify(emails));
    return;
  }
  if (url.pathname === '/internal/analytics/v1/usage') {
    response.setHeader('content-type', 'application/json');
    response.end(JSON.stringify(usage));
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

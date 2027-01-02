import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { randomUUID } from 'node:crypto';
import { readFile } from 'node:fs/promises';
import { test } from 'node:test';

const api = process.env.USTAMI_API ?? 'http://127.0.0.1:8091';
const admin = process.env.USTAMI_ADMIN ?? 'http://127.0.0.1:8092';
const owner = process.env.USTAMI_OWNER_TOKEN;
const agent = process.env.USTAMI_AGENT_TOKEN;
assert.ok(owner && agent, 'Set owner and agent tokens for the smoke test');

async function call(path, mode = 'GET', token, data) {
  const response = await fetch(new URL(path, api), {
    method: mode,
    headers: { ...(token ? { authorization: `Bearer ${token}` } : {}), 'content-type': 'application/json' },
    body: data && JSON.stringify(data),
  });
  assert.ok(response.ok, `${mode} ${path}: ${response.status} ${await response.clone().text()}`);
  const body = await response.text();
  return body ? JSON.parse(body) : undefined;
}

const fixture = process.env.USTAMI_EXPECT_FIXTURE === '1';

test('mock, review, drill and an open-ended chain of letters agree with owner reports', async () => {
  const {token} = await call('/api/sessions', 'POST');
  const before = await call('/internal/analytics/v1/summary', 'GET', agent);
  const start = (mode, extra = '') => call(`/api/attempts?mode=${mode}&id=${randomUUID()}${extra}`, 'POST', token);
  const submit = (attempt, body) => call(`/api/attempts/${attempt.id}/blocks/${attempt.step}`, 'PUT', token, body);
  const begin = attempt => call(`/api/attempts/${attempt.id}/blocks/${attempt.step}/begin`, 'POST', token);
  const {exams: [exam]} = await call('/api/catalog');

  const section = await start('sprachbausteine');
  const item = section.block.parts[0].items[0];
  assert.ok(!('answer' in item));
  assert.doesNotMatch(section.block.parts[0].passage, /\{\{/);
  const results = await Promise.all([1, 2].map(() => submit(section, {answers: {[item.id]: 1}})));
  assert.deepEqual(results[0].result, results[1].result);
  // The task comes from the pool, so the answer is compared with the key from the result.
  const [checked] = results[0].result.sections[0].answers;
  assert.equal(checked.selected, item.options[1]);
  assert.equal(results[0].result.sections[0].score, checked.selected === checked.correct ? 1 : 0);
  assert.deepEqual(section.block.repeated, []);

  let mock = await begin(await start('mock'));
  mock = await submit(mock, {});
  for (const path of [...mock.block.audio, exam.sound_check]) {
    const audio = await fetch(new URL(path, api));
    assert.equal(audio.headers.get('content-type'), 'audio/mp4');
    assert.ok((await audio.arrayBuffer()).byteLength > 0);
  }
  mock = await submit(await begin(mock), {});
  assert.equal(mock.block.ready, false);
  mock = await begin(mock);
  const photo = await readFile(new URL('./fixtures/writing-photo.jpg', import.meta.url));
  const ocr = body => fetch(new URL(`/api/attempts/${mock.id}/transcription`, api), {
    method: 'POST', headers: {authorization: `Bearer ${token}`, 'content-type': 'image/jpeg'}, body,
  });
  if (fixture) {
    assert.equal((await ocr('invalid')).status, 400);
    assert.deepEqual(await (await ocr(photo)).json(), {text: 'Liebe Nora, ich helfe dir am Nachmittag.'});
    assert.equal((await ocr(photo)).status, 200);
  }
  mock = await submit(mock, {writing: 'Liebe Nora, ich komme später, weil ich muss arbeiten.'});
  await call(`/api/attempts/${mock.id}/view`, 'POST', token);
  if (fixture) {
    const review = await call(`/api/attempts/${mock.id}/feedback`, 'POST', token);
    assert.equal(review.errors[0].skill, 'verb_order');
    assert.deepEqual(review.score.criteria.map(criterion => criterion.grade), ['D', 'B', 'B']);
    assert.deepEqual(await call(`/api/attempts/${mock.id}/feedback`, 'POST', token), review);
  }
  const drill = await start('drill', `&parent=${mock.id}`);
  if (fixture) assert.equal(drill.label, 'Word order');
  await submit(drill, {});
  let previous = mock.id;
  const topics = new Set();
  for (let index = 0; index < 4; index++) {
    const letter = await start('schreiben', `&parent=${previous}`);
    topics.add(letter.block.writing.prompt);
    await submit(letter, {writing: 'Lieber Paul, ich komme, weil ich muss arbeiten.'});
    if (fixture && index === 0) assert.equal((await call(`/api/attempts/${letter.id}/feedback`, 'POST', token)).focus.status, 'repeated');
    previous = letter.id;
  }
  assert.equal(topics.size, 4);
  const history = await call('/api/attempts', 'GET', token);
  assert.equal(history.attempts.length, 7);
  if (fixture) assert.equal(history.skills[0].last_check, 'repeated');

  const stats = await call('/internal/analytics/v1/summary', 'GET', agent);
  for (const key of ['started','submitted','viewed','practiced','retested']) assert.equal(stats[key], before[key] + 1, key);
  assert.equal(stats.sections, before.sections + 6);
  if (fixture) {
    assert.equal(stats.feedback_calls, before.feedback_calls + 2);
    assert.equal(stats.ocr_calls, before.ocr_calls + 1);
    assert.ok(stats.ai_spent_micros > before.ai_spent_micros);
    assert.equal(stats.ai_reserved_micros, before.ai_reserved_micros);
  }
  assert.equal((await fetch(new URL('/internal/analytics/v1/summary', api))).status, 403);
  const denied = await fetch(new URL(`/api/attempts/${mock.id}`, api), { headers: { authorization: `Bearer ${randomUUID()}` } });
  assert.equal(denied.status, 401);
  const cli = execFileSync(process.execPath, ['tools/analytics.mjs'], { encoding: 'utf8' });
  assert.deepEqual(JSON.parse(cli), stats);
  const catalog = await call('/internal/analytics/v1/catalog', 'GET', agent);
  assert.ok(catalog.metrics.some(metric => metric.id === 'first_mock_starts'));
  const cohort = await call('/internal/analytics/v1/query', 'POST', agent, {metric: 'first_mock_starts'});
  assert.equal(cohort.value, stats.started);

  const unauthorized = await fetch(new URL('/admin/analytics', admin), {redirect:'manual'});
  assert.equal(unauthorized.status, 302);
  const login = await fetch(new URL('/login', admin), {
    method:'POST', redirect:'manual', body: new URLSearchParams({token:owner}),
  });
  assert.equal(login.status, 303);
  const cookie = login.headers.get('set-cookie').split(';', 1)[0];
  const headers = {cookie};
  const page = await fetch(new URL('/admin/analytics', admin), {headers});
  assert.equal(page.status, 200);
  assert.equal(page.headers.get('cache-control'), 'no-store');
  assert.match(await page.text(), /Learner journey/);
  const csv = await fetch(new URL('/export.csv', admin), {headers});
  assert.match(await csv.text(), new RegExp(`^sections,${stats.sections}$`, 'm'));
  const attempts = [];
  for (let index = 0; index < 11; index++)
    attempts.push((await fetch(new URL('/login', admin), {method: 'POST', body: new URLSearchParams({token: 'wrong'})})).status);
  assert.deepEqual(attempts, [...Array(10).fill(401), 429]);
});

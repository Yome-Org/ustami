import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { randomUUID } from 'node:crypto';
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

test('section retry, full mock, feedback boundary, retest and owner reports agree', async () => {
  const {token} = await call('/api/sessions', 'POST');
  const before = await call('/internal/analytics/v1/summary', 'GET', agent);
  const practice = await call(`/api/attempts?mode=practice&id=${randomUUID()}`, 'POST', token);
  const item = practice.block.parts[0].items[0];
  assert.ok(!('answer' in item));
  const results = await Promise.all(Array.from({length: 2}, () =>
    call(`/api/attempts/${practice.id}/blocks/0`, 'PUT', token, {answers: {[item.id]: 1}})));
  assert.deepEqual(results[0].result, results[1].result);
  assert.equal(results[0].result.sections[0].score, 1);

  const mock = await call(`/api/attempts?mode=mock&id=${randomUUID()}`, 'POST', token);
  const listen = await call(`/api/attempts/${mock.id}/blocks/0`, 'PUT', token, {});
  const audio = await fetch(new URL('/api/audio/' + listen.block.parts[0].audio, api));
  assert.equal(audio.status, 200);
  assert.equal(audio.headers.get('content-type'), 'audio/mp4');
  assert.ok((await audio.arrayBuffer()).byteLength > 0);
  const write = await call(`/api/attempts/${mock.id}/blocks/1`, 'PUT', token, {});
  assert.ok(write.block.writing);
  const result = await call(`/api/attempts/${mock.id}/blocks/2`, 'PUT', token, {writing: 'Liebe Nora, ich helfe dir am Nachmittag.'});
  assert.equal(result.result.writingSubmitted, true);
  await call(`/api/attempts/${mock.id}/view`, 'POST', token);
  const feedback = await fetch(new URL(`/api/attempts/${mock.id}/feedback`, api), {method:'POST',headers:{authorization:`Bearer ${token}`}});
  if (process.env.USTAMI_EXPECT_FIXTURE === '1') {
    assert.equal(feedback.status, 200);
    const report = await feedback.json();
    assert.match(report.feedback, /weil/);
    assert.deepEqual(await call(`/api/attempts/${mock.id}/feedback`, 'POST', token), report);
  } else {
    assert.ok([200,503].includes(feedback.status));
  }
  const drill = await call(`/api/attempts?mode=practice&id=${randomUUID()}&parent=${mock.id}`, 'POST', token);
  if (process.env.USTAMI_EXPECT_FIXTURE === '1') assert.equal(drill.block.label, 'Порядок слов');
  await call(`/api/attempts/${drill.id}/blocks/0`, 'PUT', token, {});
  await call(`/api/attempts/${mock.id}/practice?completed=${drill.id}`, 'POST', token);
  await call(`/api/attempts/${mock.id}/retest`, 'PUT', token, {writing: 'Lieber Paul, ich bringe Saft mit.'});

  const stats = await call('/internal/analytics/v1/summary', 'GET', agent);
  for (const key of ['started','submitted','viewed','practiced','retested']) assert.equal(stats[key], before[key] + 1, key);
  assert.equal(stats.sections, before.sections + 2);
  if (process.env.USTAMI_EXPECT_FIXTURE === '1') assert.equal(stats.feedback_calls, before.feedback_calls + 1);
  assert.equal((await fetch(new URL('/internal/analytics/v1/summary', api))).status, 403);
  const denied = await fetch(new URL(`/api/attempts/${mock.id}`, api), { headers: { authorization: `Bearer ${randomUUID()}` } });
  assert.equal(denied.status, 404);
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
  assert.match(await page.text(), /Путь ученика/);
  const csv = await fetch(new URL('/export.csv', admin), {headers});
  assert.match(await csv.text(), new RegExp(`^sections,${stats.sections}$`, 'm'));
});

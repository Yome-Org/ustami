import assert from 'node:assert/strict';
import { createServer } from 'node:http';
import { cpSync, mkdirSync, mkdtempSync, readdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { test } from 'node:test';
import { validateAll, validateExam } from '../tools/validate-content.mjs';
import { checks, evidenceDigest, reviewPage } from '../tools/content-review.mjs';
import { fetchAll, missing, readManifest, sha256 } from '../tools/media.mjs';

const content = fileURLToPath(new URL('../content', import.meta.url));

const catalog = JSON.parse(readFileSync(new URL('../analytics/metrics.json', import.meta.url), 'utf8'));
test('analytics catalog has unique, versioned metrics and dimensions', () => {
  assert.ok(Number.isInteger(catalog.schema_version) && catalog.schema_version > 0);
  assert.ok(Array.isArray(catalog.metrics) && catalog.metrics.length > 0);

  const metricIds = new Set();
  for (const metric of catalog.metrics) {
    assert.match(metric.id, /^[a-z][a-z0-9_]*$/);
    assert.ok(!metricIds.has(metric.id), `Duplicate metric ${metric.id}`);
    metricIds.add(metric.id);
    assert.ok(Number.isInteger(metric.version) && metric.version > 0, metric.id);

    for (const field of ['label', 'definition', 'unit']) {
      assert.match(metric[field], /\S/, `${metric.id} needs ${field}`);
    }

    assert.ok(Array.isArray(metric.dimensions), `${metric.id} needs dimensions`);
    assert.equal(new Set(metric.dimensions).size, metric.dimensions.length, metric.id);
    for (const dimension of metric.dimensions) {
      assert.match(dimension, /^[a-z][a-z0-9_]*$/, metric.id);
    }
  }
});

test('analytics ratios document their denominators', () => {
  const ratioUnits = new Set(['share', 'learners_and_share', 'currency_per_feedback']);
  const ratios = catalog.metrics.filter((metric) => ratioUnits.has(metric.unit));
  assert.ok(ratios.length > 0, 'Expected ratios in the catalog');

  for (const metric of ratios) {
    assert.match(metric.denominator, /\S/, `${metric.id} needs a denominator`);
  }
});

test('every exam in content/ passes the validator that authors run', () => {
  assert.deepEqual(validateAll(content), []);
});

test('the validator names typical authoring mistakes', () => {
  const folder = join(mkdtempSync(join(tmpdir(), 'ustami-content-')), 'exam');
  cpSync(join(content, 'telc-b1'), folder, {recursive: true});
  const edit = (file, change) => {
    const data = JSON.parse(readFileSync(join(folder, file), 'utf8'));
    change(data);
    writeFileSync(join(folder, file), JSON.stringify(data));
  };
  edit('drills/kasus.json', drill => { drill.skill = 'unknown'; drill.parts[0].items[0].answer = 9; });
  edit('tasks/lesen-1/stadtnachrichten.json', task => { task.items.forEach((item, index) => { item.answer = index; }); task.topics = ['nope']; });
  edit('tasks/lesen-2/reparaturtreff.json', task => { task.items[0].explanation = 'Правильный вариант: x'; task.items.pop(); });
  edit('tasks/lesen-3/anzeigen.json', task => { task.items[0].answer = task.items[1].answer; });
  edit('tasks/sprachbausteine-1/kochkurs.json', task => { task.passage = 'Ohne {{2}}'; });
  edit('tasks/hoeren-1/musik.json', task => { task.audio = 'missing.m4a'; });
  for (const name of readdirSync(join(folder, 'tasks/hoeren-3'))) edit(`tasks/hoeren-3/${name}`, task => { task.status = 'retired'; });
  // Разговор, который прочитал один синтетический голос, в банк не попадает.
  edit('audio/media.json', ({files}) => {
    files['hoeren-2-kit-alltag.m4a'].speakers = [{name: 'Piper', kind: 'synthetic'}];
    Object.assign(files['hoeren-2-kit-verkehr.m4a'], {license: 'YouTube', source: 'Запись Ustami'});
    files['hoeren-1-reisen.m4a'].narrator = 'Другой голос';
  });
  const problems = validateExam(folder).join('\n');
  for (const expected of [/навык «unknown»/, /нет упражнения/, /answer должен быть/, /предсказуемому порядку/, /а не повторять/, /должны идти по порядку/, /missing\.m4a/,
    /списком тем/, /нужно вопросов: 5, сейчас 4/, /подходит к двум вопросам/, /нет ни одного задания для «Hören 3»/,
    /kit-alltag\.json: нужны живые голоса, минимум разных: 2/, /нужна лицензия/, /инструкции читает один диктор/, /"consent": "signed"/]) assert.match(problems, expected);
  rmSync(folder, {recursive: true});
});

test('telc B1 mock keeps the timing and size of the written exam', () => {
  const folder = join(content, 'telc-b1');
  const exam = JSON.parse(readFileSync(join(folder, 'exam.json'), 'utf8'));
  const types = new Map(exam.parts.map(type => [type.id, type]));
  assert.deepEqual(exam.mock.map(block => block.minutes), [90, 30, 30]);
  assert.deepEqual(exam.mock.flatMap(block => (block.parts ?? []).map(id => types.get(id).items)), [5, 5, 10, 10, 10, 5, 10, 5]);
  // Диктор называет номера вслух, поэтому у каждой части Hören они свои и идут подряд.
  assert.deepEqual(exam.mock[1].parts.map(id => types.get(id).first_number), [41, 46, 56]);
  // Все тексты Hören звучат живыми голосами, синтетический только диктор.
  assert.deepEqual(exam.mock[1].parts.map(id => types.get(id).listening), [{speakers: 3, human: true}, {speakers: 2, human: true}, {speakers: 3, human: true}]);
  assert.ok(!exam.mock.some(block => block.parts?.includes('hoeren-2-plus')));
  const published = path => readdirSync(join(folder, path)).filter(file => file.endsWith('.json'))
    .map(file => JSON.parse(readFileSync(join(folder, path, file), 'utf8')))
    .filter(task => ['validated', 'reviewed'].includes(task.status));
  // В публичном каталоге хватает каждого типа на 20 пробников, включая письма.
  for (const id of exam.mock.flatMap(block => block.parts ?? [])) {
    assert.ok(published(`tasks/${id}`).length >= 20, id);
  }
  const letters = published('writing');
  assert.ok(letters.length >= 20);
  assert.ok(letters.every(letter => letter.points.length === 4));
});

test('recordings come from the release only when they match the manifest', async () => {
  const root = mkdtempSync(join(tmpdir(), 'ustami-media-'));
  const good = Buffer.from('recording');
  const asked = [];
  const server = createServer((request, response) => { asked.push(request.url); response.end(request.url.includes(sha256(good)) ? good : 'something else'); });
  await new Promise(done => server.listen(0, '127.0.0.1', done));
  try {
    const audio = join(root, 'exam/audio');
    mkdirSync(audio, {recursive: true});
    const list = files => writeFileSync(join(audio, 'media.json'), JSON.stringify({files}));
    const base = `http://127.0.0.1:${server.address().port}`;
    list({'a.m4a': {release: 'media-1', sha256: sha256(good)}});
    assert.equal(await fetchAll(root, base), 1);
    assert.equal(await fetchAll(root, base), 0);
    assert.deepEqual(asked, [`/media-1/${sha256(good)}.m4a`]);
    assert.deepEqual(readFileSync(join(audio, 'a.m4a')), good);
    list({'b.m4a': {release: 'media-1', sha256: sha256('expected')}});
    await assert.rejects(fetchAll(root, base), /не совпадает/);
    assert.deepEqual(missing(root).map(entry => entry.name), ['b.m4a']);
    list({'../b.m4a': {release: 'media-1', sha256: sha256(good)}});
    assert.throws(() => missing(root), /Некорректная/);
    assert.ok(Object.keys(readManifest(join(content, 'telc-b1/audio')).files).length > 0);
  } finally { server.close(); rmSync(root, {recursive: true, force: true}); }
});

test('recordings of a private repository are downloaded in parallel', async () => {
  const root = mkdtempSync(join(tmpdir(), 'ustami-media-'));
  const {PATH} = process.env;
  const web = globalThis.fetch;
  try {
    const audio = join(root, 'content/exam/audio');
    mkdirSync(audio, {recursive: true});
    mkdirSync(join(root, 'started'));
    // Подставной gh отвечает, только когда рядом запущена вторая загрузка.
    writeFileSync(join(root, 'gh'), `#!/bin/sh
touch "${root}/started/$$"
for i in $(seq 50); do
  if [ $(ls "${root}/started" | wc -l) -ge 2 ]; then printf recording; exit 0; fi
  sleep 0.1
done
exit 1
`, {mode: 0o755});
    const entry = {release: 'media-1', sha256: sha256('recording')};
    writeFileSync(join(audio, 'media.json'), JSON.stringify({files: {'a.m4a': entry, 'b.m4a': entry}}));
    process.env.PATH = `${root}:${PATH}`;
    globalThis.fetch = async () => new Response(null, {status: 404});
    assert.equal(await fetchAll(join(root, 'content'), 'https://github.com/example/project/releases/download'), 2);
  } finally { process.env.PATH = PATH; globalThis.fetch = web; rmSync(root, {recursive: true, force: true}); }
});

test('a publication receipt is bound to the reviewed content and the sheet hides answer keys', () => {
  const tmp = mkdtempSync(join(tmpdir(), 'ustami-review-'));
  const folder = join(tmp, 'exam');
  try {
    cpSync(join(content, 'telc-b1'), folder, {recursive: true});
    const file = 'writing/besuch.json';
    const task = JSON.parse(readFileSync(join(folder, file), 'utf8'));
    task.review = {method: 'human', file, version: task.version, digest: evidenceDigest(folder, file, task),
      checks: Object.fromEntries(checks.map(check => [check, true])), findings: []};
    task.status = 'reviewed';
    writeFileSync(join(folder, file), JSON.stringify(task));
    assert.deepEqual(validateExam(folder), []);
    const sheet = reviewPage(folder);
    assert.match(sheet, /<details><summary>Ключ и пояснение/);
    assert.match(sheet, new RegExp(task.review.digest));
    task.prompt += ' <script>bad()</script>';
    writeFileSync(join(folder, file), JSON.stringify(task));
    assert.match(validateExam(folder).join('\n'), /актуальный протокол/);
    assert.ok(!reviewPage(folder).includes('<script>bad()'));
  } finally { rmSync(tmp, {recursive:true, force:true}); }
});

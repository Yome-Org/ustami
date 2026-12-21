import assert from 'node:assert/strict';
import { cpSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { test } from 'node:test';
import { validateAll, validateExam } from '../tools/validate-content.mjs';
import { checks, evidenceDigest, reviewPage } from '../tools/content-review.mjs';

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
  edit('sets/modelltest-1.json', set => {
    set.blocks[0].parts[0].items.forEach((item, index) => { item.answer = index; });
    set.blocks[0].parts[1].items[0].explanation = 'Правильный вариант: x';
    set.blocks[0].parts[3].passage = 'Ohne {{2}}';
    set.blocks[1].parts[0].audio = 'missing.m4a';
    set.blocks[1].parts.pop();
  });
  const problems = validateExam(folder).join('\n');
  for (const expected of [/навык «unknown»/, /нет упражнения/, /answer должен быть/, /предсказуемому порядку/, /а не повторять/, /должны идти по порядку/, /missing\.m4a/, /нет части «hoeren-3»/])
    assert.match(problems, expected);
  rmSync(folder, {recursive: true});
});

test('telc B1 mock keeps the timing and size of the written exam', () => {
  const mock = JSON.parse(readFileSync(join(content, 'telc-b1/sets/modelltest-1.json'), 'utf8'));
  assert.deepEqual(mock.blocks.map(block => block.minutes), [90, 30, 30]);
  assert.deepEqual(mock.blocks.flatMap(block => block.parts.map(part => part.items.length)), [5, 5, 10, 10, 10, 5, 10, 5]);
  const hearing = mock.blocks.find(block => block.label === 'Hören');
  assert.deepEqual(hearing.parts.flatMap(part => part.items.map(item => +item.prompt.split('.')[0])),
    Array.from({length: 20}, (_, index) => 41 + index));
  assert.ok(hearing.parts.every(part => part.audio.endsWith('-narrated.m4a')));
  // Живое интервью сложнее B1, поэтому оно остаётся тренировкой и не влияет на результат пробника.
  const live = JSON.parse(readFileSync(join(content, 'telc-b1/sets/hoeren-2-kit-verkehr.json'), 'utf8'));
  assert.equal(live.practice_only, true);
  assert.ok(!hearing.parts.some(part => part.audio === live.blocks[0].parts[0].audio));

  const audio = join(content, 'telc-b1/audio');
  const voices = JSON.parse(readFileSync(join(audio, 'voices.json'), 'utf8'));
  const scene = JSON.parse(readFileSync(join(audio, 'hoeren-2.scene.json'), 'utf8'));
  assert.equal(scene.plays, 2);
  const cast = new Set(scene.turns.map(([role]) => {
    const voice = scene.cast[role];
    assert.ok(Object.hasOwn(voices, voice), `Missing voice for ${role}`);
    return voice;
  }));
  assert.equal(cast.size, 2);
  const transcript = readFileSync(join(audio, 'hoeren-2.txt'), 'utf8').trim();
  assert.equal(scene.turns.map(([, text]) => text).join(' '), transcript);
});

test('a publication receipt is bound to the reviewed content and the sheet hides answer keys', () => {
  const tmp = mkdtempSync(join(tmpdir(), 'ustami-review-'));
  const folder = join(tmp, 'exam');
  try {
    cpSync(join(content, 'telc-b1'), folder, {recursive: true});
    const file = 'writing/besuch.json';
    const task = JSON.parse(readFileSync(join(folder, file), 'utf8'));
    task.review = {method: 'human', file, version: task.version, digest: evidenceDigest(folder, task),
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

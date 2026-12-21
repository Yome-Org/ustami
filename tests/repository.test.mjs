import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';

const catalog = JSON.parse(readFileSync(new URL('../analytics/metrics.json', import.meta.url), 'utf8'));
const exercise = JSON.parse(readFileSync(
  new URL('../content/telc-b1/sprachbausteine-pilot.json', import.meta.url),
  'utf8',
));
const mockUrl = new URL('../content/telc-b1/modelltest-v1.json', import.meta.url);
const mock = JSON.parse(readFileSync(mockUrl, 'utf8'));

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

test('Sprachbausteine pilot text has one ordered placeholder for each of its ten gaps', () => {
  const expectedGaps = Array.from({ length: 10 }, (_, index) => index + 1);
  const placeholders = [...exercise.paragraphs.join('\n').matchAll(/\{\{(\d+)\}\}/g)];

  assert.deepEqual(placeholders.map(([, number]) => Number(number)), expectedGaps);
  assert.deepEqual(exercise.items.map(({ gap }) => gap), expectedGaps);
});

test('each Sprachbausteine gap has three distinct options, a valid key and an explanation', () => {
  for (const item of exercise.items) {
    const label = `Gap ${item.gap}`;
    assert.deepEqual(Object.keys(item.options).sort(), ['a', 'b', 'c'], label);
    const choices = Object.values(item.options).map((text) => text.trim());

    assert.ok(choices.every(Boolean), `${label} has an empty option`);
    assert.equal(new Set(choices).size, 3, `${label} has duplicate options`);
    assert.ok(Object.hasOwn(item.options, item.correctOption), `${label} has an invalid key`);
    assert.match(item.explanation, /\S/, `${label} needs an explanation`);
  }
});

test('written mock has the required parts, item counts, audio and valid answer keys', () => {
  assert.deepEqual(mock.blocks.map(block => block.minutes), [90, 30, 30]);
  assert.deepEqual(mock.blocks.flatMap(block => block.parts.map(part => part.items.length)), [5, 5, 10, 10, 10, 5, 10, 5]);
  assert.match(mock.blocks[2].writing, /\S/);
  assert.match(mock.retest, /\S/);
  const ids = new Set();
  for (const block of mock.blocks) {
    for (const part of block.parts) {
      if (part.audio) {
        const mp4 = readFileSync(new URL(`audio/${part.audio}`, mockUrl));
        assert.equal(mp4.toString('ascii', 4, 8), 'ftyp');
      }
      for (const item of part.items) {
        assert.ok(!ids.has(item.id), `Duplicate item ${item.id}`);
        ids.add(item.id);
        assert.ok(Number.isInteger(item.answer) && item.options[item.answer], item.id);
        assert.equal(new Set(item.options).size, item.options.length, item.id);
      }
    }
  }
  assert.ok(mock.blocks[1].parts.every(part => part.audio));
});

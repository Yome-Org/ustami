// What the pages take from the content folder, and which device the screenshots may touch.
import assert from 'node:assert/strict';
import { execFileSync, spawnSync } from 'node:child_process';
import { cpSync, mkdtempSync, readFileSync, renameSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { after, test } from 'node:test';
import { fileURLToPath } from 'node:url';

const website = fileURLToPath(new URL('..', import.meta.url)), content = join(website, '../../content/telc-b1');
const temporary = mkdtempSync(join(tmpdir(), 'ustami-website-'));
after(() => rmSync(temporary, {recursive: true}));

test('a retired, draft or renamed task gives its place to a published one, an outdated translation to English', () => {
  const copy = join(temporary, 'content/telc-b1');
  cpSync(content, copy, {recursive: true, filter: source => !/\.(m4a|cut\.json)$/.test(source)});
  const change = (file, values) => writeFileSync(join(copy, file), JSON.stringify({...JSON.parse(readFileSync(join(copy, file), 'utf8')), ...values}));
  change('writing/gartenfest.json', {status: 'retired'});
  change('tasks/hoeren-1/reisen.json', {status: 'draft'});
  change('tasks/lesen-2/nachtzug.json', {version: 999});
  change('exercises/verb_order/b1.json', {status: 'draft'});
  renameSync(join(copy, 'tasks/sprachbausteine-1/neue-stelle.json'), join(copy, 'tasks/sprachbausteine-1/renamed.json'));
  const script = `const {practice, sample} = await import('./content.ts'); console.log(JSON.stringify([await practice('de'), await sample('en', 'schreiben'), await sample('en', 'hoeren'), await sample('de', 'lesen'), await sample('en', 'sprachbausteine')]))`;
  const [bank, letter, listening, reading, gaps] = JSON.parse(execFileSync(process.execPath, ['--input-type=module', '-e', script], {cwd: website, env: {...process.env, USTAMI_ROOT: temporary}}));
  assert.deepEqual(bank.levels.map(({level, exercises}) => [level, exercises.length]), [['A1', 6], ['A2', 6], ['B1', 5], ['B2', 6], ['C1', 6], ['C2', 6]]);
  for (const {exercises} of bank.levels) for (const {prompt, options, answer, solution, explanation} of exercises) {
    assert.ok(prompt.includes('…') && options.length === 3 && explanation, solution);
    assert.ok(solution.startsWith(prompt.replace('…', options[answer])), solution);
  }
  const original = file => JSON.parse(readFileSync(join(content, file), 'utf8'));
  assert.ok(letter.prompt && letter.prompt !== original('writing/gartenfest.json').prompt);
  assert.ok(listening.audio && listening.items.length);
  assert.notEqual(listening.items[0].prompt, original('tasks/hoeren-1/reisen.json').items[0].prompt);
  assert.ok(gaps.passage && gaps.items.length);
  assert.equal(reading.items[0].explanation, original('tasks/lesen-2/nachtzug.json').items[0].explanation);
});

test('the Android screenshots refuse a real phone before they change anything on it', () => {
  const adb = join(temporary, 'adb'), log = join(temporary, 'adb.log');
  writeFileSync(adb, `#!/bin/sh\necho "$@" >> "${log}"\n[ "$1" = devices ] && printf 'List of devices attached\\nPHONE\\tdevice\\n\\n'\nexit 0\n`, {mode: 0o755});
  for (const wanted of [undefined, 'PHONE']) {
    writeFileSync(log, '');
    const {status, stderr} = spawnSync(process.execPath, ['screens/android.mjs', join(temporary, 'out')], {cwd: website, env: {...process.env, ADB: adb, ANDROID_SERIAL: wanted ?? ''}, encoding: 'utf8'});
    assert.equal(status, 1);
    assert.match(stderr, /Running emulators: none/);
    assert.deepEqual(readFileSync(log, 'utf8').trim().split('\n'), ['devices', '-s PHONE shell getprop ro.boot.qemu']);
  }
});

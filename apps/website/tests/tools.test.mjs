// What the pages take from the content folder, which device the screenshots may touch and what their server answers.
import assert from 'node:assert/strict';
import { execFileSync, spawn, spawnSync } from 'node:child_process';
import { cpSync, mkdtempSync, readFileSync, renameSync, rmSync, writeFileSync } from 'node:fs';
import { createServer } from 'node:net';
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
  // Other connectors would fit the first sentences of these levels as well.
  const connectors = at => bank.levels[at].exercises.find(({skill}) => skill === 'connectors').solution;
  assert.deepEqual([connectors(0), connectors(2)], ['Das ist nicht mein Auto, sondern das Auto von meinem Vater.', 'Sie hat den Bus verpasst, trotzdem ist sie pünktlich.']);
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

test('the server of the screenshots starts every mode of its catalog and opens it again', async () => {
  const probe = createServer().listen(0, '127.0.0.1');
  await new Promise(done => probe.once('listening', done));
  const {port} = probe.address();
  await new Promise(done => probe.close(done));
  const server = spawn(process.execPath, ['screens/server.mjs'], {cwd: website, env: {...process.env, SCREENS_PORT: port}, stdio: 'ignore'});
  after(() => server.kill());
  const api = async (path, method = 'GET') => {
    const response = await fetch(`http://127.0.0.1:${port}/api/${path}`, {method});
    assert.equal(response.status, 200, `${method} ${path}`);
    return response.json();
  };
  for (let wait = 0; wait < 100 && !await fetch(`http://127.0.0.1:${port}/health`).catch(() => null); wait++) await new Promise(done => setTimeout(done, 50));
  const {exams: [{modes}]} = await api('catalog');
  for (const {id, label} of modes.flatMap(mode => [mode, ...mode.parts ?? []])) {
    const started = await api(`attempts?mode=${id}`, 'POST'), reopened = await api(`attempts/${started.id}`);
    assert.notEqual(started.id, id);
    for (const attempt of [started, reopened]) assert.deepEqual([attempt.id, attempt.mode, attempt.label], [started.id, id, label]);
    assert.deepEqual(reopened.block.parts, started.block.parts);
    if (/-\d$/.test(id)) assert.deepEqual(started.block.parts.map(part => part.label), [label]);
  }
});

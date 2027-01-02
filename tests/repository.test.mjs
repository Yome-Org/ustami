import assert from 'node:assert/strict';
import { createServer } from 'node:http';
import { cpSync, existsSync, globSync, mkdirSync, mkdtempSync, readdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { execFileSync, spawnSync } from 'node:child_process';
import { test } from 'node:test';
import { validateAll, validateExam } from '../tools/validate-content.mjs';
import { checks, evidenceDigest, reviewPage } from '../tools/content-review.mjs';
import { fetchAll, missing, readManifest, sha256 } from '../tools/media.mjs';
import { advance, choose, damages, phraseKey, problems, readReview, tidy } from '../tools/phrase-sets.mjs';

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
  edit('tasks/lesen-2/reparaturtreff.json', task => { task.items[0].explanation = 'Correct answer: x'; task.items.pop(); });
  edit('tasks/lesen-3/anzeigen.json', task => { task.items[0].answer = task.items[1].answer; });
  edit('tasks/sprachbausteine-1/kochkurs.json', task => { task.passage = 'Ohne {{2}}'; });
  edit('tasks/hoeren-1/musik.json', task => { task.audio = 'missing.m4a'; });
  for (const name of readdirSync(join(folder, 'tasks/hoeren-3'))) edit(`tasks/hoeren-3/${name}`, task => { task.status = 'retired'; });
  // A conversation read by one synthetic voice does not get into the pool.
  edit('audio/media.json', ({files}) => {
    files['hoeren-2-kit-alltag.m4a'].speakers = [{name: 'Piper', kind: 'synthetic'}];
    Object.assign(files['hoeren-2-kit-verkehr.m4a'], {license: 'YouTube', source: 'Ustami recording'});
    files['hoeren-1-reisen.m4a'].narrator = 'Another voice';
  });
  edit('audio/hoeren-1-sport.cut.json', ({texts}) => { texts[0].transcript = ' '; });
  // The same hash in two recipes, a list inside the list and an object instead of it.
  const hash = 'a'.repeat(64);
  for (const [name, earlier] of [['essen', [hash]], ['musik', [hash]], ['kultur', [['b'.repeat(64)]]], ['kurse', {hash}]])
    edit(`audio/hoeren-1-${name}.cut.json`, recipe => { recipe.earlier_recordings = earlier; });
  edit('locales/ru.json', ({explanations}) => { explanations['drills/kasus'].version = 1; delete explanations['tasks/lesen-3/anzeigen']; });
  edit('exam.json', exam => { delete exam.written.max_points['hoeren-3']; exam.level = 'B'; });
  edit('exercises/cases/a1.json', ({items}) => { items[0].rule = 'nope'; items[1].wrong[0] = items[1].text.match(/{(.+)}/)[1].toUpperCase(); items[2].id = items[3].id; });
  edit('exercises/verb_order/b1.json', ({items}) => { items[0].orders = ['123']; items[1].text = 'Ich | trinke | am Morgen | Kaffee.';
    items.find(item => item.id === 'verb_order-b1-7').orders = ['132', '213', '231', '312', '321']; });
  const problems = validateExam(folder).join('\n');
  for (const expected of [/skill "unknown"/, /has no drill/, /answer must be/, /predictable order/, /not repeat it/, /must be in order/, /missing\.m4a/,
    /list of topics/, /5 items required, found 4/, /fits two items/, /no tasks for "Hören 3"/,
    /kit-alltag\.json: at least 2 different human voices/, /licence must allow/, /one narrator reads/, /the recipe of hoeren-1-sport\.m4a has no transcript/, /musik\.cut\.json: earlier_recordings needs/,
    /kultur\.cut\.json: earlier_recordings needs/, /kurse\.cut\.json: earlier_recordings must be a list/, /"consent": "signed"/,
    /"drills\/kasus" translates version 1/, /"tasks\/lesen-3\/anzeigen" is published without a translation/, /"tasks\/lesen-2\/reparaturtreff" needs 4 explanations/,
    /the mock part "hoeren-3" needs a weight/, /level must be one of/, /rule "nope" is not in/, /must differ by more than case/, /the item id must be "cases-a1-3"/,
    /"123" is not another order of the 3 parts/, /the sentence is the same as in verb_order-/, /verb_order-b1-7: every order of the parts is accepted/]) assert.match(problems, expected);
  assert.doesNotMatch(problems, /essen\.cut\.json/);
  rmSync(folder, {recursive: true});
});

test('telc B1 mock keeps the timing and size of the written exam', () => {
  const folder = join(content, 'telc-b1');
  const exam = JSON.parse(readFileSync(join(folder, 'exam.json'), 'utf8'));
  const types = new Map(exam.parts.map(type => [type.id, type]));
  assert.deepEqual(exam.mock.map(block => block.minutes), [90, 30, 30]);
  assert.deepEqual(exam.mock.flatMap(block => (block.parts ?? []).map(id => types.get(id).items)), [5, 5, 10, 10, 10, 5, 10, 5]);
  // The narrator says the numbers aloud, so every Hören part has its own consecutive ones.
  assert.deepEqual(exam.mock[1].parts.map(id => types.get(id).first_number), [41, 46, 56]);
  // People speak all Hören texts, only the narrator is synthetic.
  assert.deepEqual(exam.mock[1].parts.map(id => types.get(id).listening), [{speakers: 3, human: true}, {speakers: 2, human: true}, {speakers: 3, human: true}]);
  // The interview above B1 stays in reserve: neither the mock nor practice offers it.
  assert.deepEqual(exam.sections.map(section => section.id), ['lesen', 'sprachbausteine', 'hoeren']);
  assert.ok(![...exam.mock, ...exam.sections].some(block => block.parts?.includes('hoeren-2-plus')));
  // Points follow "Punkte und Gewichtung" of the official Übungstest, part by part: equal sums could hide a weight moved between parts.
  assert.deepEqual(exam.written, {
    pass_percent: 60, writing_max_points: 45, subtests: ['lesen', 'sprachbausteine', 'hoeren'],
    max_points: {'lesen-1': 25, 'lesen-2': 25, 'lesen-3': 25, 'sprachbausteine-1': 15, 'sprachbausteine-2': 15, 'hoeren-1': 25, 'hoeren-2': 25, 'hoeren-3': 25},
  });
  const published = path => readdirSync(join(folder, path)).filter(file => file.endsWith('.json'))
    .map(file => JSON.parse(readFileSync(join(folder, path, file), 'utf8')))
    .filter(task => ['validated', 'reviewed'].includes(task.status));
  // The public catalog has enough of every type for 20 mocks, letters included.
  for (const id of exam.mock.flatMap(block => block.parts ?? [])) {
    assert.ok(published(`tasks/${id}`).length >= 20, id);
  }
  const noAdCounts = [0, 0, 0];
  for (const task of published('tasks/lesen-3')) {
    const noAd = task.options.indexOf('Keine Anzeige');
    assert.ok(noAd >= 0, `${task.id} needs a Keine Anzeige option`);
    const count = task.items.filter(item => item.answer === noAd).length;
    assert.ok(count <= 2, `${task.id} has ${count} situations without a matching ad`);
    noAdCounts[count]++;
  }
  const [zero, one, two] = noAdCounts;
  assert.ok(one > zero && zero > two && two > 0,
    `Expected one no-match answer to be most common, then zero, then two. Counts for zero, one and two: ${noAdCounts.join(', ')}`);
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
    await assert.rejects(fetchAll(root, base), /does not match/);
    assert.deepEqual(missing(root).map(entry => entry.name), ['b.m4a']);
    list({'../b.m4a': {release: 'media-1', sha256: sha256(good)}});
    assert.throws(() => missing(root), /Invalid manifest entry/);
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
    // The fake gh answers only while a second download is running.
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
    assert.match(sheet, /<details><summary>Key and explanation/);
    assert.match(sheet, new RegExp(task.review.digest));

    const recipePath = join(folder, 'audio/hoeren-1-arbeit.cut.json');
    const originalRecipe = readFileSync(recipePath, 'utf8');
    const recipe = JSON.parse(originalRecipe);
    recipe.texts[0].transcript = 'Das ist ein Prüftext.';
    writeFileSync(recipePath, JSON.stringify(recipe));
    assert.match(validateExam(folder).join('\n'), /hoeren-1-arbeit\.m4a differs from the reviewed transcript/);
    writeFileSync(recipePath, originalRecipe);

    task.prompt += ' <script>bad()</script>';
    writeFileSync(join(folder, file), JSON.stringify(task));
    assert.match(validateExam(folder).join('\n'), /current review receipt/);
    assert.ok(!reviewPage(folder).includes('<script>bad()'));
  } finally { rmSync(tmp, {recursive:true, force:true}); }
});

const root = fileURLToPath(new URL('..', import.meta.url));

test('ready phrase sets keep new phrases of their level, refuse weak cards and distrust a careless review', () => {
  const at = (phrase, level = 'B1') => ({phrase, level});
  assert.deepEqual(choose([at('sich um etwas kümmern'), at('sich kümmern um'), at('Kein Problem.', 'A2'), at('eine Frist einhalten'), at('eine Frist versäumen'),
    at('eine Frist setzen'), at('Echt jetzt?'), at('auf etwas achten')], 'B1', new Set([phraseKey('achten auf')])).map(entry => entry.phrase),
  ['sich um etwas kümmern', 'eine Frist einhalten', 'eine Frist versäumen', 'Echt jetzt?']);

  const examples = [{text: 'Der Preis hängt von der Größe ab.', translation: '-'}, {text: 'Das hängt vom Wetter ab.', translation: '-'}];
  const card = {phrase: 'von etwas abhängen', pattern: 'von + Dat.', meaning: 'depend on', examples, gap: {answer: 'von', options: ['an', 'auf', 'von']},
    forms: {present: 'hängt ab', past: 'hing ab', perfect: 'hat abgehangen'}, mistake: {wrong: 'Das hängt an dir ab.', right: 'Das hängt von dir ab.', why: '-'}};
  assert.deepEqual(problems(card), []);
  assert.match(problems({...card, gap: {answer: 'hängt'}})[0], /instead of "von"/);
  assert.match(problems({...card, phrase: 'Das wäre mir lieber.', pattern: 'jemandem + Dat.', examples: [{text: 'Können wir telefonieren? Das wäre mir lieber.'}, examples[1]], gap: {answer: 'mir'}})[0], /says nothing/);
  assert.match(problems({...card, phrase: 'Ich bin dabei.', pattern: null, examples: [{text: 'Ich bin dabei.'}, examples[1]], gap: {answer: 'Ich bin dabei.'}})[0], /too little/);
  assert.match(problems({...card, gap: null, examples: examples.slice(1)}).join(), /no gap.*second example/);
  assert.match(problems({...card, forms: {...card.forms, present: null}})[0], /present form/);
  assert.match(problems({...card, phrase: 'sich ummelden', pattern: null, forms: {present: 'meldet um', past: 'meldete um', perfect: 'hat umgemeldet'}})[0], /lost "sich"/);
  // The writer may leave the pattern out, and only a preposition of the verb belongs there.
  assert.match(problems({...card, phrase: 'auf etwas warten', pattern: null, gap: {answer: 'hängt'}}).join(), /does not name "auf".*instead of "auf"/);
  assert.match(problems({...card, phrase: 'warten auf', pattern: null})[0], /does not name "auf"/);
  assert.deepEqual(problems({...card, phrase: 'in Urlaub fahren', pattern: null, gap: {answer: 'Größe'}}), []);
  // A whole sentence hides its key part, whatever preposition it contains.
  assert.deepEqual(problems({...card, phrase: 'Das klingt nach einem guten Plan.', pattern: 'nach + Dat.', gap: {answer: 'klingt'}}), []);
  assert.equal(tidy({...card, phrase: 'einen Antrag stellen', pattern: 'etwas + Akk.'}).pattern, null);
  assert.equal(tidy({...card, phrase: 'mit etwas rechnen', pattern: 'mit + Dat., rechnen + Dat.'}).pattern, 'mit + Dat.');
  assert.equal(tidy({...card, meaning: 'ant\u00ADworten'}).meaning, 'antworten');

  assert.match(problems({...card, pattern: 'von + Akk.'})[0], /"von" does not take Akk/);
  assert.match(problems({...card, examples: [{text: 'Das hängt von dem Wetter ab.'}, examples[1]]})[0], /"von dem" is unnatural/);

  assert.equal(damages.case(card), false);
  assert.equal(damages.case({...card, pattern: 'jemanden + Akk., vor + Dat.'}).pattern, 'jemanden + Akk., vor + Akk.');
  assert.equal(damages.rule(card).mistake.right, 'Das hängt an dir ab.');
  const gap = {answer: 'von', options: ['an', 'auf', 'von']};
  const key = {1: {phrase: 'a', gap}, 2: {phrase: 'b', gap, damage: 'case'}, 3: {phrase: 'c', gap, damage: 'rule'}, 4: {phrase: 'd', gap, damage: 'meaning'}};
  const answers = [1, 2, 3, 4].map(id => ({id, answer: 'von', other_answers: []})), issues = [{field: 'meaning', problem: 'wrong'}];
  const result = [{id: 1, verdict: 'ok'}, ...[2, 3, 4].map(id => ({id, verdict: 'error', issues}))];
  const first = (verdict, answer, open = key) => readReview(open, result.with(0, {id: 1, ...verdict}), answers.with(0, {id: 1, ...answer}));
  assert.equal(readReview(key, result, answers).get('1').verdict, 'ok');
  assert.throws(() => readReview(key, result.with(1, {id: 2, verdict: 'minor', issues}), answers), /missed the damaged card 2/);
  assert.throws(() => readReview(key, result.slice(1), answers), /no verdict for card 1/);
  assert.throws(() => readReview(key, [...result, result[0]], answers), /two entries/);
  assert.throws(() => readReview(key, result, answers.slice(1)), /no answer to the question 1/);
  assert.throws(() => readReview({1: key[1]}, result, answers), /fewer than 3 damaged/);
  assert.throws(() => first({verdict: 'minor', issues: 'clumsy'}, {answer: 'von'}), /issues of card 1 are not a list/);
  assert.throws(() => first({verdict: 'error'}, {answer: 'von'}), /without a reason/);
  assert.throws(() => first({verdict: 'ok', issues}, {answer: 'von'}), /verdict ok and an issue: wrong/);
  // The reviewer answers before seeing the card, so the answers say whether the question is fair.
  for (const [answer, word] of [[{answer: 'auf'}, 'auf'], [{answer: 'von', other_answers: ['auf']}, 'auf'], [{answer: 'Banane'}, 'banane']]) {
    const {verdict, issues: [{field, problem}]} = first({verdict: 'ok'}, answer).get('1');
    assert.deepEqual([verdict, field], ['error', 'gap']);
    assert.ok(problem.includes(`answered "${word}"`));
  }
  assert.equal(first({verdict: 'ok'}, {answer: 'Von ', other_answers: ['durch']}).get('1').verdict, 'ok');
  assert.equal(first({verdict: 'ok'}, {answer: 'bereite'}, {...key, 1: {phrase: 'a', gap: {answer: 'mache'}}}).get('1').verdict, 'ok', 'without options other answers are possible');
});

test('a single phrase set is completed with controlled reviews, new phrases and the last usable card', async t => {
  const log = t.mock.method(console, 'log', () => {});
  const base = mkdtempSync(join(tmpdir(), 'ustami-sets-')), folder = join(base, 'B1');
  t.after(() => rmSync(base, {recursive: true}));
  const json = file => JSON.parse(readFileSync(join(folder, file), 'utf8'));
  const phrase = number => `auf etwas verb${number}`;
  const lists = [[1, 30], [1, 40]], taken = [], refused = new Set();
  const suggest = async (_, used) => {
    taken.push(used);
    const [from, to] = lists.shift();
    return Array.from({length: to - from + 1}, (_, index) => ({phrase: phrase(from + index), level: 'B1'}));
  };
  const write = async entries => new Map(entries.map(({phrase}) => [phrase, refused.has(phrase) ? null : {phrase, pattern: 'auf + Akk.', meaning: phrase,
    examples: [{text: 'Ich muss hier auf den Bus warten.', translation: '-'}, {text: '-', translation: '-'}], gap: {answer: 'auf', options: ['an', 'auf', 'um']},
    mistake: {wrong: 'a', right: 'b', why: '-'}}]));
  const run = async () => { await advance(base, 'B1', 'en', ['verbs'], suggest, write); return json('verbs.json').phrases; };
  const review = (verdicts = {}, answer = 'auf', issues = [{field: 'usage', problem: 'clumsy'}]) => readdirSync(join(folder, 'keys')).forEach(name => {
    const key = Object.entries(json(`keys/${name}`)), pack = join(folder, 'review', name.replace('.json', ''));
    if (answer) writeFileSync(join(pack, 'answers.json'), JSON.stringify(key.map(([id]) => ({id, answer}))));
    writeFileSync(join(pack, 'result.json'), JSON.stringify(key.map(([id, card]) => {
      const verdict = card.damage ? 'error' : verdicts[card.phrase] ?? 'ok';
      return {id, verdict, issues: verdict === 'ok' ? [] : issues};
    })));
  });
  const checked = phrases => phrases.filter(entry => entry.status === 'checked').length;

  await run();
  const packs = readdirSync(join(folder, 'keys')).map(name => Object.values(json(`keys/${name}`)));
  assert.deepEqual(packs.map(pack => pack.filter(card => card.damage).length), [3, 3]);
  for (const pack of packs) assert.equal(new Set(pack.map(card => card.phrase)).size, pack.length);

  review({}, null);
  assert.equal(checked(await run()), 0, 'a review without answers to the questions does not count');
  const waiting = phrases => phrases.filter(entry => entry.status === 'waiting').map(entry => entry.pack);
  const isOpen = id => existsSync(join(folder, 'keys', `${id}.json`));
  review({}, 'auf', 'clumsy');
  const again = waiting(await run());
  assert.equal(again.length, 30);
  assert.ok(again.every(isOpen), 'after a malformed review the cards are in new packs');
  rmSync(join(folder, 'keys'), {recursive: true});
  assert.ok(waiting(await run()).every(isOpen), 'cards of a pack without its key are in new packs');

  // The first card has a remark and the second an error, and no other version of them passes.
  review({[phrase(1)]: 'minor', [phrase(2)]: 'error'});
  refused.add(phrase(1)).add(phrase(2));
  const phrases = await run();
  const {status, verdict, card, kept} = phrases[0];
  assert.deepEqual([status, verdict, card.phrase, kept], ['checked', 'minor', phrase(1), undefined]);
  assert.equal(phrases[1].status, 'left out');
  assert.equal(taken.length, 2, 'the set asks for more phrases when the spare ones are used up');
  assert.equal(taken[1].length, 30);
  review();
  assert.equal(checked(await run()), 30);
  assert.match(log.mock.calls.at(-1).arguments[0], /30 of 30 checked/);
});

test('migrations are numbered without gaps', () => {
  // A gap is filled by another branch later, and Flyway refuses a migration older than the last one it applied.
  const versions = readdirSync(join(root, 'apps/api/src/main/resources/db/migration')).map(name => Number(name.match(/^V(\d+)__/)[1])).sort((a, b) => a - b);
  assert.deepEqual(versions, versions.map((_, index) => index + 1));
});

test('each Gradle cache key covers the build inputs of its own app', () => {
  const workflow = readFileSync(join(root, '.github/workflows/quality.yml'), 'utf8');
  const jobs = workflow.split(/^(?=  [\w-]+:$)/m);
  const tracked = execFileSync('git', ['ls-files', '-z', 'apps/api', 'apps/android'], {cwd: root, encoding: 'utf8'}).split('\0');

  for (const [jobName, app] of [['integration', 'api'], ['android', 'android']]) {
    const appPath = `apps/${app}/`;
    const job = jobs.find(block => block.startsWith(`  ${jobName}:\n`));
    assert.ok(job, jobName);
    assert.doesNotMatch(job, /^ +cache: gradle$/m, 'setup-java would restore the shared wrapper cache');
    const cacheSteps = job.split(/^ {6}- /m).filter(step => /^ +uses: actions\/cache@/m.test(step));
    const wrapper = `${appPath}gradle/wrapper/gradle-wrapper.properties`;
    const buildScripts = tracked.filter(file => file.startsWith(appPath) && file.endsWith('.gradle.kts'));

    for (const [kind, path, required] of [
      ['distribution', '~/.gradle/wrapper/dists', [wrapper]],
      ['dependencies', '~/.gradle/caches', [...buildScripts, `${appPath}gradle.properties`, wrapper]],
    ]) {
      const step = cacheSteps.find(block => block.match(/^ +path: (.+)$/m)?.[1] === path);
      const key = step?.match(/^ +key: (.+)$/m)?.[1];
      assert.ok(key?.startsWith(`gradle-${app}-${kind}-`), `${jobName} needs its own ${kind} key`);
      const args = key.match(/hashFiles\(([^)]+)\)/)?.[1] ?? '';
      const patterns = [...args.matchAll(/'([^']+)'/g)].map(match => match[1]);
      assert.ok(patterns.length, `${kind} key must hash inputs`);
      const matched = new Set(patterns.flatMap(pattern => {
        const files = globSync(pattern, {cwd: root});
        assert.ok(files.length, `no files match ${pattern}`);
        return files;
      }));
      assert.ok([...matched].every(file => file.startsWith(appPath)), `${kind} key includes a file outside ${appPath}`);
      for (const file of required) assert.ok(matched.has(file), `${kind} key misses ${file}`);
      if (kind === 'distribution') assert.equal(matched.size, 1, 'only wrapper properties should rotate the distribution key');
    }
  }
});

test('the quality gate requires every check and images wait for the server checks only', () => {
  const workflow = readFileSync(join(root, '.github/workflows/quality.yml'), 'utf8');
  const jobs = new Map(workflow.slice(workflow.indexOf('\njobs:\n')).split(/^(?=  [\w-]+:$)/m).slice(1)
    .map(block => [block.match(/^  ([\w-]+):/)[1], block]));
  const needs = name => jobs.get(name).match(/^    needs: \[(.+)\]$/m)[1].split(', ');

  const checks = [...jobs.keys()].filter(name => !['gate', 'images', 'latest'].includes(name));
  assert.deepEqual(needs('gate').sort(), checks.sort());
  assert.ok(jobs.get('gate').includes(`test "$RESULTS" = '${checks.map(() => 'success').join(' ')}'`));

  assert.deepEqual(needs('images').sort(), ['admin-visual', 'integration', 'quality']);
  // always() or !cancelled() would publish an image after a failed check.
  assert.match(jobs.get('images'), /^    if: github\.event_name == 'push' && github\.ref == 'refs\/heads\/master'$/m);
});

test('latest promotion retries registry errors and defers only a confirmed missing newer manifest', () => {
  const script = join(root, 'tools/promote-image.sh');
  const fixture = `
    docker() {
      if [ "$1" = login ]; then cat >/dev/null; return; fi
      [ "$EXPECTED" = recover ] && [ "$current_head" = fresh ]
    }
    gh() { printf '%s\\n' "$current_head"; }
    sleep() { echo "retry: $1"; current_head=fresh; }
    curl() {
      case " $* " in
        *" --get "*) printf '{"token":"fixture"}' ;;
        *) if [ "$HTTP" = network ]; then return 28; fi
           printf '{"errors":[{"code":"%s"}]}\\n%s' "$REGISTRY_CODE" "$HTTP" ;;
      esac
    }
    source "$1"
  `;
  for (const [http, registryCode, head, expected, delays] of [
    ['404', 'MANIFEST_UNKNOWN', 'new', 'defer', []],
    ['404', 'MANIFEST_UNKNOWN', 'old', 'recover', ['20']],
    ['404', 'NAME_UNKNOWN', 'new', 'recover', ['20']],
    ['403', 'DENIED', 'new', 'fail', ['20', '40', '60']],
    ['429', 'TOOMANYREQUESTS', 'new', 'recover', ['20']],
    ['503', 'UNAVAILABLE', 'new', 'recover', ['20']],
    ['network', '', 'new', 'fail', ['20', '40', '60']],
  ]) {
    const result = spawnSync('bash', ['-c', fixture, 'fixture', script], {
      encoding: 'utf8',
      env: {
        ...process.env, GITHUB_REPOSITORY: 'example/project', GITHUB_SHA: 'old', GITHUB_ACTOR: 'fixture',
        NAME: 'api', TOKEN: 'fixture', current_head: head, HTTP: http, REGISTRY_CODE: registryCode, EXPECTED: expected,
      },
    });
    const context = `${http} ${head}: ${result.stdout} ${result.stderr}`;
    assert.equal(result.status, expected === 'fail' ? 1 : 0, context);
    assert.deepEqual([...result.stdout.matchAll(/^retry: (\d+)$/gm)].map(match => match[1]), delays, context);
    if (expected === 'recover') assert.match(result.stdout, /^latest is .*:fresh$/m, context);
    if (expected === 'defer') assert.match(result.stdout, /not published yet/, context);
  }
});

test('the repository is in English, other interface languages live only in localization files', () => {
  const localized = /\.xcstrings$|\/res\/values-[a-z]{2}\/|^content\/[^/]+\/locales\/|^apps\/api\/src\/main\/resources\/mail\/locales\/|^apps\/website\/(src|screens)\/locales\/|^apps\/ios\/listing\/[a-z]{2}\//;
  const files = execFileSync('git', ['ls-files', '-z', '--cached', '--others', '--exclude-standard'], {cwd: root}).toString().split('\0');
  const wrong = files.filter(name => name && !localized.test(name) && existsSync(join(root, name))).filter(name => {
    const body = readFileSync(join(root, name));
    return /\p{Script=Cyrillic}/u.test(name) || !body.subarray(0, 8000).includes(0) && /\p{Script=Cyrillic}/u.test(body);
  });
  assert.deepEqual(wrong, []);
});

test('mobile translations cover every string and keep its placeholders', () => {
  const placeholders = value => (value.match(/%(\d+\$)?(@|lld|s|d)/g) ?? []).sort();
  const res = 'apps/android/app/src/main/res';
  const languages = readdirSync(join(content, 'telc-b1/locales')).map(file => file.replace(/\.json$/, '')).sort();
  // A language missing in one place would mix with English: the interface, explanations and feedback have to agree.
  // Gradle lists the locale of any resource folder, whatever its files are called. The locale comes first, after
  // an optional mcc and mnc. Night mode, screen size or API level are not locales, and "car" is a UI mode.
  const locales = globSync('apps/android/app/src/*/res/*-*', {cwd: root}).flatMap(folder =>
    folder.split('/').at(-1).match(/^[a-z]+-(?:mcc\d+-)?(?:mnc\d+-)?(?!car(?:-|$))(b\+[a-z\d+]+|[a-z]{2,3}(?:-r[a-z]{2})?)(?:-|$)/i)?.[1] ?? []);
  assert.deepEqual([...new Set(locales)].sort(), languages);
  assert.deepEqual(readFileSync(join(root, 'apps/ios/project.yml'), 'utf8').match(/CFBundleLocalizations: \[(.*)\]/)[1].split(', ').sort(), ['en', ...languages].sort());
  for (const file of ['Localizable', 'InfoPlist']) {
    const {strings} = JSON.parse(readFileSync(join(root, `apps/ios/Ustami/${file}.xcstrings`), 'utf8'));
    for (const [key, {localizations}] of Object.entries(strings)) {
      // One extra translation is enough for Xcode to build an .lproj and for iOS to choose that language.
      assert.deepEqual(Object.keys(localizations ?? {}).filter(language => language !== 'en' && !languages.includes(language)), [], key);
      // A string with a number may have plural forms. Then every language, English included, needs all of its own.
      const counted = Object.values(localizations ?? {}).some(({variations}) => variations?.plural);
      for (const language of counted ? ['en', ...languages] : languages) {
        const {stringUnit, variations} = localizations?.[language] ?? {};
        if (counted) assert.deepEqual(Object.keys(variations?.plural ?? {}).sort(), new Intl.PluralRules(language).resolvedOptions().pluralCategories.sort(), `${language}: ${key}`);
        for (const unit of counted ? Object.values(variations.plural).map(form => form.stringUnit) : [stringUnit]) {
          assert.equal(unit?.state, 'translated', `${language}: ${key}`);
          if (file === 'Localizable') assert.deepEqual(placeholders(unit.value), placeholders(key), `${language}: ${key}`);
        }
      }
    }
  }
  const android = folder => new Map([...readFileSync(join(root, res, folder, 'strings.xml'), 'utf8')
    .matchAll(/<string name="(\w+)">(.*?)<\/string>/gs)].map(match => [match[1], placeholders(match[2])]));
  for (const language of languages) {
    assert.deepEqual(android(`values-${language}`), android('values'), language);
    assert.match(readFileSync(join(root, res, `values-${language}`, 'strings.xml'), 'utf8'), new RegExp(`name="language_code">${language}<`));
  }
});

test('emails and the website are translated into every language of the content and keep their placeholders', () => {
  const shape = (folder, file) => {
    const flat = (value, path = '') => typeof value === 'string' ? [[path, (value.match(/\{\w+\}/g) ?? []).sort()]]
      : Object.entries(value).flatMap(([key, inner]) => flat(inner, `${path}/${key}`));
    return Object.fromEntries(flat(JSON.parse(readFileSync(join(folder, file), 'utf8'))));
  };
  const languages = globSync('*/locales/*.json', {cwd: content}).map(path => path.split('/').at(-1));
  assert.ok(languages.length);
  for (const folder of ['apps/api/src/main/resources/mail/locales', 'apps/website/src/locales'].map(path => join(root, path)))
    for (const file of new Set([...languages, ...readdirSync(folder)])) assert.deepEqual(shape(folder, file), shape(folder, 'en.json'), `${folder}/${file}`);
});

test('the App Store listing has every language, the same lines in each and fits the limits', () => {
  const folder = join(root, 'apps/ios/listing');
  const limits = {'subtitle.txt': 30, 'promotional_text.txt': 170, 'keywords.txt': 100, 'description.txt': 4000};
  const languages = ['en', ...readdirSync(join(content, 'telc-b1/locales')).map(file => file.replace(/\.json$/, ''))].sort();
  assert.deepEqual(readdirSync(folder).sort(), languages);
  const text = (language, file) => readFileSync(join(folder, language, file), 'utf8').trimEnd();
  // Headings, paragraphs and list items stand on the same lines in every language.
  const lines = value => value.split('\n').map(line => line === '' ? 'empty' : line.startsWith('• ') ? 'item' : 'text');
  for (const language of languages) {
    assert.deepEqual(readdirSync(join(folder, language)).sort(), Object.keys(limits).sort(), language);
    for (const [file, limit] of Object.entries(limits)) {
      const value = text(language, file);
      assert.ok(value.length > 0 && value.length <= limit, `${language}/${file}: ${value.length} of ${limit}`);
      assert.deepEqual(lines(value), lines(text('en', file)), `${language}/${file}`);
    }
  }
});

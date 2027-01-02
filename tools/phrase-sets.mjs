// Ready sets of phrase cards (ADR 0026): chooses phrases, writes cards with the prompt of the server and prepares them
// for a review by another model. Run the same command again after every review until all sets are complete.
// node tools/phrase-sets.mjs <level> <language> <topic>...
import { spawn } from 'node:child_process';
import { createHash, randomBytes } from 'node:crypto';
import { existsSync, mkdirSync, mkdtempSync, readFileSync, readdirSync, rmSync, writeFileSync } from 'node:fs';
import { createServer } from 'node:http';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

const root = fileURLToPath(new URL('..', import.meta.url));
const own = join(root, 'tools/phrase-sets');
export const VERSION = 'phrase-sets-v1';
const MODEL = process.env.USTAMI_AI_MODEL ?? 'gpt-6-luna';
const SIZE = 30, CANDIDATES = 70, TRIES = 3, PACK = 30, PARALLEL = 6;
const PREPOSITIONS = new Set('an auf aus bei durch für gegen in mit nach ohne seit über um unter von vor wegen zu zwischen'.split(' '));
/** Prepositions with one case. The others, such as an and auf, depend on the phrase. */
const CASE = {aus: 'Dat.', bei: 'Dat.', mit: 'Dat.', nach: 'Dat.', seit: 'Dat.', von: 'Dat.', zu: 'Dat.', jemandem: 'Dat.',
  durch: 'Akk.', für: 'Akk.', gegen: 'Akk.', ohne: 'Akk.', um: 'Akk.', jemanden: 'Akk.'};
const SMALL = new Set('der die das den dem des ein eine einen einem einer ich du er sie es wir ihr mich dich sich uns euch mir dir ihm ihn ihnen was so zu nicht'.split(' '));
const SENTENCE = /[.?!…]$/;
const words = text => text.toLowerCase().match(/[\p{L}\p{N}]+/gu) ?? [];

// MARK: Checks without a model

/** The same phrase in another notation: "sich um etwas kümmern" and "sich kümmern um". */
export const phraseKey = phrase => words(phrase).filter(word => !/^(sich|etwas|jemand(en|em)?|der|die|das|ein|eine|einen)$/.test(word)).sort().join(' ');

/** Keeps phrases of the level that are new. A noun such as Frist may appear in two phrases of a set. */
export function choose(candidates, level, used = new Set()) {
  const known = new Set(used), nouns = new Map();
  return candidates.filter(({phrase, level: own}) => {
    const key = phraseKey(phrase);
    const found = SENTENCE.test(phrase) ? [] : phrase.match(/(?<!\p{L})\p{Lu}\p{Ll}{2,}/gu) ?? [];
    if (own !== level || !key || known.has(key) || found.some(noun => nouns.get(noun) >= 2)) return false;
    known.add(key);
    found.forEach(noun => nouns.set(noun, (nouns.get(noun) ?? 0) + 1));
    return true;
  });
}

/** Removes invisible characters and constructions that say nothing about the phrase, such as "etwas + Akk." for "einen Antrag stellen". */
export function tidy(card) {
  const clean = JSON.parse(JSON.stringify(card).replace(/[\u00AD\u200B-\u200D\u2060\uFEFF]/g, ''));
  const phrase = words(clean.phrase);
  const pattern = (clean.pattern ?? '').split(', ').filter(entry => {
    const word = entry.split(' + ')[0].toLowerCase();
    return PREPOSITIONS.has(word) || word === 'sich' || /^jemand/.test(word) || word === 'etwas' && phrase.includes('etwas');
  });
  return {...clean, pattern: pattern.join(', ') || null};
}

/** What the server accepts but a ready set does not. */
export function problems(card) {
  const found = [];
  if (!card.gap) found.push('there is no gap');
  if ((card.examples ?? []).length < 2) found.push('the second example is missing');
  const phrase = words(card.phrase);
  const prepositions = (card.pattern ?? '').split(', ').map(entry => entry.split(' + ')[0]).filter(word => PREPOSITIONS.has(word) && phrase.includes(word));
  if (card.gap && prepositions.length && !SENTENCE.test(card.phrase)) {
    if (!prepositions.includes(card.gap.answer.toLowerCase())) found.push(`the gap is "${card.gap.answer}" instead of "${prepositions.join('" or "')}"`);
    else if (!card.gap.options) found.push('the preposition has no options');
  } else if (card.gap && SMALL.has(card.gap.answer.toLowerCase())) found.push(`the gap "${card.gap.answer}" says nothing about the phrase`);
  if (card.gap && words(blank(card)).length < 3) found.push('the gap leaves too little of the sentence');
  for (const [word, kind] of (card.pattern ?? '').split(', ').map(entry => entry.split(' + ')))
    if (CASE[word] && CASE[word] !== kind) found.push(`"${word}" does not take ${kind}`);
  // Germans say "vom Wetter", so a sentence with "von dem Wetter" only exists for the gap.
  if (['an', 'bei', 'in', 'von', 'zu'].includes(card.gap?.answer) && new RegExp(`(?<!\\p{L})${card.gap.answer} dem(?!\\p{L})`, 'u').test(card.examples[0].text))
    found.push(`"${card.gap.answer} dem" is unnatural`);
  // "holte nach" splits, so the learner needs "holt nach" as well.
  const past = (card.forms?.past ?? '').split(' ').filter(word => word !== 'sich');
  if (past.length === 2 && !card.forms.present) found.push('the present form is missing');
  if (phrase.includes('sich') && card.forms && !words(card.forms.perfect).includes('sich')) found.push('the forms have lost "sich"');
  return found;
}

/** Damaged cards among the real ones show whether the reviewer looks closely. */
export const damages = {
  rule: card => card.mistake && {...card, mistake: {...card.mistake, wrong: card.mistake.right, right: card.mistake.wrong}},
  // Only where the code above cannot notice it.
  case: card => /(?<!\p{L})(an|auf|in|über|unter|vor) \+ (Akk|Dat)/u.test(card.pattern ?? '') &&
    {...card, pattern: card.pattern.replace(/(?<!\p{L})(an|auf|in|über|unter|vor) \+ (Akk|Dat)/u, (_, word, kind) => `${word} + ${kind === 'Akk' ? 'Dat' : 'Akk'}`)},
  meaning: (card, other) => other && {...card, meaning: other.meaning},
};

/** The verdicts by id, or an error if the review is incomplete or missed a damaged card. */
export function readReview(key, result) {
  const verdicts = new Map(result.map(entry => [String(entry.id), entry]));
  for (const id of Object.keys(key)) if (!['ok', 'minor', 'error'].includes(verdicts.get(id)?.verdict)) throw new Error(`no verdict for card ${id}`);
  const missed = Object.entries(key).filter(([id, card]) => card.damage && verdicts.get(id).verdict !== 'error');
  if (missed.length) throw new Error(`the reviewer missed damaged cards: ${missed.map(([id, card]) => `${id} (${card.damage})`).join(', ')}`);
  return verdicts;
}

// MARK: The model

/** Codex answers with the model of the server and the account it is signed in with, so no API key is needed. */
async function ask(instructions, schema, effort) {
  const folder = mkdtempSync(join(tmpdir(), 'ustami-phrases-'));
  try {
    mkdirSync(join(folder, 'empty'));
    writeFileSync(join(folder, 'schema.json'), JSON.stringify(schema));
    await run('codex', ['exec', '--ephemeral', '--skip-git-repo-check', '-s', 'read-only', '-C', join(folder, 'empty'), '-m', MODEL,
      '-c', `model_reasoning_effort=${effort}`, '--output-schema', join(folder, 'schema.json'), '-o', join(folder, 'answer.json'), '-'], {input: instructions});
    return readFileSync(join(folder, 'answer.json'), 'utf8');
  } finally { rmSync(folder, {recursive: true, force: true}); }
}

function run(command, args, {input = '', show = false, ...options} = {}) {
  return new Promise((done, fail) => {
    const child = spawn(command, args, {stdio: ['pipe', show ? 'inherit' : 'ignore', 'pipe'], ...options});
    let errors = '';
    child.stderr.on('data', data => { errors = (errors + data).slice(-600); });
    child.on('error', fail);
    child.on('close', code => code === 0 ? done() : fail(new Error(`${command} ended with ${code}: ${errors}`)));
    child.stdin.end(input);
  });
}

async function candidates(topic, level) {
  const {name, about} = topic;
  const phrase = {type: 'object', additionalProperties: false, required: ['phrase', 'main_word', 'level'],
    properties: {phrase: {type: 'string'}, main_word: {type: 'string'}, level: {type: 'string', enum: ['A1', 'A2', 'B1', 'B2', 'C1', 'C2']}}};
  const answer = await ask(readFileSync(join(own, 'choose.md'), 'utf8').replaceAll('{level}', level).replaceAll('{count}', CANDIDATES).replaceAll('{name}', name).replaceAll('{about}', about),
    {type: 'object', additionalProperties: false, required: ['phrases'], properties: {phrases: {type: 'array', minItems: CANDIDATES, maxItems: CANDIDATES, items: phrase}}}, 'high');
  return JSON.parse(answer).phrases;
}

/** Runs the generator of the server. Its requests come here instead of to OpenAI and get the rules for ready sets and the reasons of earlier refusals. */
async function write(entries, language, folder) {
  const phrases = entries.map(entry => entry.phrase), token = randomBytes(16).toString('hex');
  let free = PARALLEL;
  const waiting = [];
  const server = createServer(async (request, response) => {
    const reply = body => response.writeHead(200, {'Content-Type': 'application/json'}).end(JSON.stringify(body));
    if (request.headers.authorization !== `Bearer ${token}`) return response.writeHead(401).end();
    const body = JSON.parse(Buffer.concat(await request.toArray()));
    if (request.url.endsWith('/input_tokens')) return reply({input_tokens: 1});
    if (free) free--; else await new Promise(next => waiting.push(next));
    try {
      const notes = entries.filter(entry => entry.refused && JSON.parse(body.input).phrases.includes(entry.phrase))
        .map(entry => `- ${entry.phrase}: ${entry.refused.at(-1).reasons.join('; ')}`);
      const text = await ask([body.instructions, readFileSync(join(own, 'rules.md'), 'utf8'),
        ...notes.length ? [`Earlier versions of these cards were refused. Avoid the same problem:\n${notes.join('\n')}`] : [], `Input:\n${body.input}`].join('\n\n'), body.text.format.schema, body.reasoning?.effort ?? 'medium');
      reply({status: 'completed', output: [{type: 'message', content: [{type: 'output_text', text}]}]});
    } catch (error) {
      console.error(error.message);
      reply({status: 'incomplete', incomplete_details: {reason: 'codex failed'}});
    } finally { if (waiting.length) waiting.shift()(); else free++; }
  });
  await new Promise(ready => server.listen(0, '127.0.0.1', ready));
  const source = join(folder, 'phrases.txt'), target = join(folder, 'answer.json');
  rmSync(target, {force: true});
  writeFileSync(source, phrases.join('\n') + '\n');
  try {
    await run('./gradlew', ['-q', 'phraseCards', `--args=${source} ${language} ${target}`], {cwd: join(root, 'apps/api'), show: true,
      env: {...process.env, OPENAI_API_KEY: token, USTAMI_AI_MODEL: MODEL, USTAMI_AI_ENDPOINT: `http://127.0.0.1:${server.address().port}/v1/responses`}})
      // A failed pack does not spoil the others, its phrases are written again.
      .catch(error => { if (!existsSync(target)) throw error; });
  } finally { server.close(); }
  return new Map(JSON.parse(readFileSync(target, 'utf8')).cards.map(({phrase, card}) => [phrase, card]));
}

// MARK: The command

const read = file => JSON.parse(readFileSync(file, 'utf8'));
const save = (file, value) => writeFileSync(file, JSON.stringify(value, null, 1) + '\n');
const live = set => set.phrases.filter(entry => ['waiting', 'checked'].includes(entry.status));

/** Takes over finished reviews. A card with an error is written once more and then left out. */
function collect(sets, folder) {
  for (const id of existsSync(join(folder, 'keys')) ? readdirSync(join(folder, 'keys')).map(name => name.replace('.json', '')) : []) {
    const pack = join(folder, 'review', id), key = read(join(folder, 'keys', `${id}.json`));
    if (!existsSync(join(pack, 'result.json'))) { console.log(`Waiting for the review of ${pack}`); continue; }
    const missing = Object.values(key).filter(card => !card.damage && !sets.has(card.topic)).map(card => card.topic);
    if (missing.length) { console.log(`The review ${id} also needs the topics ${[...new Set(missing)].join(', ')}`); continue; }
    let verdicts;
    try { verdicts = readReview(key, read(join(pack, 'result.json'))); } catch (error) { console.log(`The review ${id} does not count: ${error.message}`); }
    for (const [number, {topic, phrase, damage}] of Object.entries(key)) {
      const entry = !damage && sets.get(topic)?.phrases.find(entry => entry.phrase === phrase && entry.pack === id);
      if (!entry) continue;
      delete entry.pack;
      if (!verdicts) continue;
      const {verdict, issues = []} = verdicts.get(number);
      if (verdict === 'error') refuse(entry, issues.map(issue => `${issue.field}: ${issue.problem}`)); else Object.assign(entry, {status: 'checked', verdict, issues});
    }
    rmSync(join(folder, 'keys', `${id}.json`));
  }
}

function refuse(entry, reasons) {
  (entry.refused ??= []).push({reasons, card: entry.card});
  for (const field of ['card', 'verdict', 'issues']) delete entry[field];
  entry.status = entry.refused.length < TRIES ? 'new' : 'left out';
}

function prepareReview(sets, folder, level, language) {
  const name = new Intl.DisplayNames('en', {type: 'language'}).of(language);
  const cards = [...sets].flatMap(([topic, set]) => set.phrases.filter(entry => entry.status === 'waiting' && !entry.pack).map(entry => ({topic, entry})));
  const all = [...sets].flatMap(([topic, set]) => live(set).map(entry => ({topic, entry})));
  for (let from = 0; from < cards.length; from += PACK) {
    const pack = cards.slice(from, from + PACK), own = new Set(pack.map(({entry}) => entry));
    const id = randomBytes(4).toString('hex'), target = join(folder, 'review', id), taken = new Set();
    // Damaged copies come from cards outside the pack, so the reviewer never sees the original next to them.
    const others = all.filter(({entry}) => !own.has(entry));
    const controls = Object.entries(damages).flatMap(([damage, change]) => {
      for (const {topic, entry} of shuffle(others, id + damage)) {
        const card = !taken.has(entry) && change(entry.card, others.find(other => other.entry !== entry && other.topic !== topic)?.entry.card ?? others.find(other => other.entry !== entry)?.entry.card);
        if (card) { taken.add(entry); return [{topic, entry: {...entry, card}, damage}]; }
      }
      return [];
    });
    if (controls.length < Object.keys(damages).length) console.log(`Review ${id} has only ${controls.length} damaged cards`);
    const mixed = shuffle([...pack, ...controls], id);
    mkdirSync(target, {recursive: true}); mkdirSync(join(folder, 'keys'), {recursive: true});
    save(join(folder, 'keys', `${id}.json`), Object.fromEntries(mixed.map(({topic, entry, damage}, index) => [index + 1, {topic, phrase: entry.phrase, damage}])));
    save(join(target, 'cards.json'), mixed.map(({entry}, index) => ({id: index + 1, ...Object.fromEntries(Object.entries(entry.card).filter(([, value]) => value !== null && value?.length !== 0))})));
    save(join(target, 'questions.json'), mixed.map(({entry: {card}}, index) => ({id: index + 1, question: blank(card), translation: card.examples[0].translation, options: card.gap.options ?? undefined})));
    writeFileSync(join(target, 'instructions.md'), readFileSync(join(root, 'tools/phrase-sets/review.md'), 'utf8').replaceAll('{level}', level).replaceAll('{language}', name));
    pack.forEach(({entry}) => { entry.pack = id; });
    console.log(`Ready for review, ${pack.length} cards: ${target}/instructions.md`);
  }
}

const blank = card => card.examples[0].text.replace(new RegExp(`(?<![\\p{L}\\p{N}])${card.gap.answer.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}(?![\\p{L}\\p{N}])`, 'u'), '____');
/** Mixed the same way for the same seed. */
const shuffle = (list, seed) => list.map((value, index) => [createHash('sha256').update(`${seed}:${index}`).digest('hex'), value]).sort(([a], [b]) => a < b ? -1 : 1).map(([, value]) => value);

async function main([level, language, ...names]) {
  const topics = read(join(own, 'topics.json'));
  level = level?.toUpperCase();
  const unknown = names.filter(name => !topics[name]);
  if (!['A2', 'B1', 'B2'].includes(level) || !['en', 'ru', 'uk'].includes(language) || !names.length || unknown.length) {
    console.error(`node tools/phrase-sets.mjs a2|b1|b2 en|ru|uk <topic>...\nTopics: ${Object.keys(topics).join(', ')}${unknown.length ? `\nUnknown: ${unknown.join(', ')}` : ''}`);
    process.exit(2);
  }
  const base = join(root, 'build/phrase-sets', language), folder = join(base, level);
  mkdirSync(folder, {recursive: true});
  const file = topic => join(folder, `${topic}.json`);
  const sets = new Map(names.map(topic => [topic, existsSync(file(topic)) ? read(file(topic)) : {version: VERSION, model: MODEL, level, language, topic, phrases: []}]));
  const store = () => sets.forEach((set, topic) => save(file(topic), set));

  const found = await Promise.all([...sets].filter(([, set]) => !set.phrases.length).map(async ([topic, set]) => [set, await candidates(topics[topic], level)]));
  // A phrase belongs to one set, whatever its level.
  const used = new Set(['A2', 'B1', 'B2'].flatMap(other => existsSync(join(base, other)) ? readdirSync(join(base, other)).filter(name => topics[name.replace('.json', '')])
    .flatMap(name => read(join(base, other, name)).phrases.map(entry => phraseKey(entry.phrase))) : []));
  for (const [set, list] of found) {
    set.phrases = choose(list, level, used).map(({phrase}) => ({phrase, status: 'new'}));
    set.phrases.forEach(({phrase}) => used.add(phraseKey(phrase)));
    console.log(`${set.topic}: ${set.phrases.length} of ${list.length} phrases fit`);
  }
  store();
  collect(sets, folder);
  for (const entry of [...sets.values()].flatMap(live)) {
    // The checks may have become stricter since the card was written. A clumsy card is written again too, but its last attempt stays.
    const reasons = entry.pack ? [] : problems(entry.card);
    if (entry.verdict === 'minor' && !entry.pack && (entry.refused ?? []).length < TRIES - 1)
      reasons.push(...entry.issues.filter(issue => !issue.field.startsWith('gap')).map(issue => `${issue.field}: ${issue.problem}`));
    if (reasons.length) { console.log(`${entry.phrase}: ${reasons.join(', ')}`); refuse(entry, reasons); }
  }
  store();

  for (let round = 0; round < 4; round++) {
    const wanted = [...sets.values()].flatMap(set => set.phrases.filter(entry => entry.status === 'new').slice(0, SIZE - live(set).length));
    if (!wanted.length) break;
    const cards = await write(wanted, language, folder);
    for (const entry of wanted) {
      if (!cards.has(entry.phrase)) continue;
      const card = cards.get(entry.phrase);
      entry.card = card && tidy(card);
      const reasons = card ? problems(entry.card) : ['the server refused the card'];
      if (reasons.length) { console.log(`${entry.phrase}: ${reasons.join(', ')}`); refuse(entry, reasons); } else entry.status = 'waiting';
    }
    store();
  }
  prepareReview(sets, folder, level, language);
  store();
  for (const [topic, set] of sets) {
    const count = status => set.phrases.filter(entry => entry.status === status).length;
    console.log(`${topic}: ${count('checked')} of ${SIZE} checked, ${count('waiting')} waiting, ${count('left out')} left out, ${count('new')} spare phrases`);
  }
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) await main(process.argv.slice(2));

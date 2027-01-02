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
export const VERSION = 'phrase-sets-v2';
const MODEL = process.env.USTAMI_AI_MODEL ?? 'gpt-6-luna';
const SIZE = 30, CANDIDATES = 70, TRIES = 3, PACK = 30, CONTROLS = 3, PARALLEL = 6;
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

/** Keeps phrases of the level that are new. A noun such as Frist may appear in two phrases of a set, counting those it already [has]. */
export function choose(candidates, level, used = new Set(), has = []) {
  const known = new Set(used), nouns = new Map();
  const nounsOf = phrase => SENTENCE.test(phrase) ? [] : phrase.match(/(?<!\p{L})\p{Lu}\p{Ll}{2,}/gu) ?? [];
  const add = phrase => { known.add(phraseKey(phrase)); nounsOf(phrase).forEach(noun => nouns.set(noun, (nouns.get(noun) ?? 0) + 1)); };
  has.forEach(add);
  return candidates.filter(({phrase, level: own}) => {
    const key = phraseKey(phrase);
    if (own !== level || !key || known.has(key) || nounsOf(phrase).some(noun => nouns.get(noun) >= 2)) return false;
    add(phrase);
    return true;
  });
}

/** The prepositions that a phrase teaches: "auf etwas warten" and "warten auf", but not "in Urlaub fahren". */
const governed = phrase => SENTENCE.test(phrase) ? [] : words(phrase).filter((word, index, all) => PREPOSITIONS.has(word) && (index === all.length - 1 || /^(etwas|jemand(en|em)?)$/.test(all[index + 1])));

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
  const named = (card.pattern ?? '').split(', ').map(entry => entry.split(' + ')[0].toLowerCase());
  const required = governed(card.phrase), absent = required.filter(word => !named.includes(word));
  if (absent.length) found.push(`the pattern does not name "${absent.join('" and "')}" with its case`);
  const prepositions = [...new Set([...required, ...named.filter(word => PREPOSITIONS.has(word) && phrase.includes(word))])];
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

/**
 * The verdicts by id. Throws if the review is malformed, contradictory or incomplete, skipped the questions, or missed a damaged card, and
 * changes nothing itself. Where the reviewer did not choose the option of the key, or called another one correct as well, the card has an error whatever the verdict says.
 */
export function readReview(key, result, answers) {
  const byId = (list, name) => {
    if (!Array.isArray(list) || list.some(entry => entry?.id == null)) throw new Error(`${name} is not a list of entries with an id`);
    const found = new Map(list.map(entry => [String(entry.id), entry]));
    if (found.size < list.length) throw new Error(`${name} has two entries for one card`);
    return found;
  };
  const replies = byId(answers, 'answers.json'), verdicts = byId(result, 'result.json');
  const text = value => typeof value === 'string' && value.trim() !== '', plain = value => value.trim().toLowerCase();
  if (Object.values(key).filter(card => card.damage).length < CONTROLS) throw new Error(`the pack has fewer than ${CONTROLS} damaged cards`);
  const reviewed = new Map(Object.entries(key).map(([id, card]) => {
    const {answer, other_answers: others = []} = replies.get(id) ?? {};
    if (!text(answer)) throw new Error(`no answer to the question ${id}`);
    if (!Array.isArray(others) || !others.every(text)) throw new Error(`the other answers to the question ${id} are not a list of texts`);
    const {verdict, issues = []} = verdicts.get(id) ?? {};
    if (!['ok', 'minor', 'error'].includes(verdict)) throw new Error(`no verdict for card ${id}`);
    if (!Array.isArray(issues) || !issues.every(issue => text(issue?.field) && text(issue.problem))) throw new Error(`the issues of card ${id} are not a list with field and problem`);
    if (verdict !== 'ok' && !issues.length) throw new Error(`card ${id} has the verdict ${verdict} without a reason`);
    if (verdict === 'ok' && issues.length) throw new Error(`card ${id} has the verdict ok and an issue: ${issues[0].problem}`);
    if (card.damage && verdict !== 'error') throw new Error(`the reviewer missed the damaged card ${id} (${card.damage})`);
    const options = card.gap.options?.map(plain);
    if (!options) return [id, {verdict, issues}];
    const wrong = [plain(answer), ...others.map(plain).filter(option => options.includes(option))].filter(option => option !== plain(card.gap.answer));
    return [id, wrong.length ? {verdict: 'error', issues: [...issues, {field: 'gap', problem: `the reviewer answered "${wrong.join('" and "')}", so the sentence does not lead to "${card.gap.answer}" alone`}]} : {verdict, issues}];
  }));
  return reviewed;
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

/** [taken] are the phrases that the set has or has given up. */
async function suggest({name, about}, level, taken) {
  const phrase = {type: 'object', additionalProperties: false, required: ['phrase', 'main_word', 'level'],
    properties: {phrase: {type: 'string'}, main_word: {type: 'string'}, level: {type: 'string', enum: ['A1', 'A2', 'B1', 'B2', 'C1', 'C2']}}};
  const answer = await ask(readFileSync(join(own, 'choose.md'), 'utf8').replaceAll('{level}', level).replaceAll('{count}', CANDIDATES).replaceAll('{name}', name).replaceAll('{about}', about)
    + (taken.length ? `\nThese phrases have been used already. Return others, also none that differ only in form:\n${taken.map(phrase => `- ${phrase}`).join('\n')}\n` : ''),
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

/** Takes over finished reviews and returns their keys, which may only go once the sets are saved. */
function collect(sets, folder) {
  const finished = [];
  for (const id of existsSync(join(folder, 'keys')) ? readdirSync(join(folder, 'keys')).map(name => name.replace('.json', '')) : []) {
    const pack = join(folder, 'review', id), key = read(join(folder, 'keys', `${id}.json`));
    const entries = [...sets.values()].flatMap(set => set.phrases.filter(entry => entry.pack === id));
    const missing = Object.values(key).filter(card => !card.damage && !sets.has(card.topic)).map(card => card.topic);
    // The sets were saved, but the last run ended before it removed the key.
    if (!entries.length && !missing.length) { finished.push(join(folder, 'keys', `${id}.json`)); continue; }
    if (!existsSync(join(pack, 'result.json'))) { console.log(`Waiting for the review of ${pack}`); continue; }
    if (missing.length) { console.log(`The review ${id} also needs the topics ${[...new Set(missing)].join(', ')}`); continue; }
    let verdicts;
    try { verdicts = readReview(key, read(join(pack, 'result.json')), read(join(pack, 'answers.json'))); } catch (error) { console.log(`The review ${id} does not count: ${error.message}`); }
    for (const [number, {topic, phrase, damage}] of Object.entries(key)) {
      const entry = !damage && sets.get(topic)?.phrases.find(entry => entry.phrase === phrase && entry.pack === id);
      if (!entry) continue;
      delete entry.pack;
      if (!verdicts) continue;
      const {verdict, issues} = verdicts.get(number);
      if (verdict === 'error') refuse(entry, issues.map(issue => `${issue.field}: ${issue.problem}`));
      else { Object.assign(entry, {status: 'checked', verdict, issues}); delete entry.kept; }
    }
    finished.push(join(folder, 'keys', `${id}.json`));
  }
  // Without its key a pack cannot be collected any more, so its cards go into a new one.
  for (const entry of [...sets.values()].flatMap(set => set.phrases)) if (entry.pack && !existsSync(join(folder, 'keys', `${entry.pack}.json`))) delete entry.pack;
  return finished;
}

/** The phrase gets another card until its attempts are used up. A [usable] card comes back if none of the later ones passes. */
function refuse(entry, reasons, usable = false) {
  const {card, verdict, issues} = entry;
  (entry.refused ??= []).push({reasons, card});
  if (usable) entry.kept = {card, verdict, issues};
  for (const field of ['card', 'verdict', 'issues']) delete entry[field];
  if (entry.refused.length < TRIES) entry.status = 'new';
  else if (entry.kept) { Object.assign(entry, entry.kept, {status: 'checked'}); delete entry.kept; }
  else entry.status = 'left out';
}

function prepareReview(sets, folder, level, language) {
  const name = new Intl.DisplayNames('en', {type: 'language'}).of(language);
  const cards = [...sets].flatMap(([topic, set]) => set.phrases.filter(entry => entry.status === 'waiting' && !entry.pack).map(entry => ({topic, entry})));
  const all = [...sets].flatMap(([topic, set]) => live(set).map(entry => ({topic, entry})));
  // Damaged copies come from cards outside the pack, so the cards of a first and only set go into two packs.
  const packs = Math.max(Math.ceil(cards.length / PACK), all.length - cards.length > CONTROLS ? 1 : 2), size = Math.ceil(cards.length / packs);
  for (let from = 0; from < cards.length; from += size) {
    const pack = cards.slice(from, from + size), own = new Set(pack.map(({entry}) => entry));
    const id = randomBytes(4).toString('hex'), target = join(folder, 'review', id), taken = new Set();
    // The reviewer never sees the original next to a damaged copy.
    const others = all.filter(({entry}) => !own.has(entry)), controls = [];
    const damaged = damage => {
      for (const {topic, entry} of shuffle(others, id + damage)) {
        if (taken.has(entry)) continue;
        const strangers = others.filter(other => other.entry.card.meaning !== entry.card.meaning);
        const card = damages[damage](entry.card, (strangers.find(other => other.topic !== topic) ?? strangers[0])?.entry.card);
        if (card) { taken.add(entry); controls.push({topic, entry: {...entry, card}, damage}); return; }
      }
    };
    Object.keys(damages).forEach(damaged);
    // Some topics have no typical mistakes or cases to damage, a wrong meaning is always possible.
    for (let more = controls.length; more < CONTROLS; more++) damaged('meaning');
    if (controls.length < CONTROLS) { console.log(`${pack.length} cards wait: there are too few other cards for the damaged ones of a review`); continue; }
    const mixed = shuffle([...pack, ...controls], id);
    mkdirSync(target, {recursive: true}); mkdirSync(join(folder, 'keys'), {recursive: true});
    save(join(folder, 'keys', `${id}.json`), Object.fromEntries(mixed.map(({topic, entry, damage}, index) => [index + 1, {topic, phrase: entry.phrase, gap: entry.card.gap, damage}])));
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
  await advance(join(root, 'build/phrase-sets', language), level, language, names, (topic, taken) => suggest(topics[topic], level, taken), write);
}

/** One run of the command. [suggest] and [write] ask the model. */
export async function advance(base, level, language, names, suggest, write) {
  const folder = join(base, level);
  mkdirSync(folder, {recursive: true});
  const file = topic => join(folder, `${topic}.json`);
  const sets = new Map(names.map(topic => [topic, existsSync(file(topic)) ? read(file(topic)) : {version: VERSION, model: MODEL, level, language, topic, phrases: []}]));
  const store = () => sets.forEach((set, topic) => save(file(topic), set));

  const finished = collect(sets, folder);
  for (const entry of [...sets.values()].flatMap(live)) {
    // The checks may have become stricter since the card was written. A clumsy card is written again too, but it is kept for the case that no other one passes.
    const reasons = entry.pack ? [] : problems(entry.card), usable = !reasons.length;
    if (entry.verdict === 'minor' && !entry.pack && (entry.refused ?? []).length < TRIES - 1)
      reasons.push(...entry.issues.filter(issue => !issue.field.startsWith('gap')).map(issue => `${issue.field}: ${issue.problem}`));
    if (reasons.length) { console.log(`${entry.phrase}: ${reasons.join(', ')}`); refuse(entry, reasons, usable); }
  }
  store();
  finished.forEach(name => rmSync(name));

  // A phrase belongs to one set, whatever its level.
  const used = new Set(['A2', 'B1', 'B2'].flatMap(other => existsSync(join(base, other)) ? readdirSync(join(base, other)).filter(name => name.endsWith('.json'))
    .flatMap(name => (read(join(base, other, name)).phrases ?? []).map(entry => phraseKey(entry.phrase))) : []));
  const asked = new Set();
  for (let round = 0; round < 4; round++) {
    const fresh = set => set.phrases.filter(entry => entry.status === 'new');
    // A new set has no phrases yet, and refusals may use up the spare ones. One list for each run is enough.
    const short = [...sets.values()].filter(set => live(set).length + fresh(set).length < SIZE && !asked.has(set));
    const lists = await Promise.all(short.map(set => suggest(set.topic, set.phrases.map(entry => entry.phrase))));
    short.forEach((set, index) => {
      asked.add(set);
      const added = choose(lists[index], level, used, set.phrases.filter(entry => entry.status !== 'left out').map(entry => entry.phrase));
      added.forEach(({phrase}) => { used.add(phraseKey(phrase)); set.phrases.push({phrase, status: 'new'}); });
      console.log(`${set.topic}: ${added.length} of ${lists[index].length} phrases fit`);
    });
    store();
    const wanted = [...sets.values()].flatMap(set => fresh(set).slice(0, Math.max(0, SIZE - live(set).length)));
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

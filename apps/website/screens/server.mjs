// Fixed answers of the Ustami API for the screenshots of the website: real tasks from content/, an invented learner.
// It keeps nothing and calls no model. Run: node apps/website/screens/server.mjs
import { createServer } from 'node:http';
import { createReadStream, existsSync, readFileSync, statSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';

const port = Number(process.env.SCREENS_PORT ?? 8095);
const content = fileURLToPath(new URL('../../../content/telc-b1', import.meta.url));
// Recordings are not in Git: node tools/media.mjs fetch, or the audio folder of another checkout.
const audio = process.env.SCREENS_AUDIO ?? join(content, 'audio');
const read = path => JSON.parse(readFileSync(path, 'utf8'));
const exam = read(join(content, 'exam.json'));
const media = read(join(content, 'audio/media.json')).files;
const languages = ['en', 'de', 'ru', 'uk'];
const story = Object.fromEntries(languages.map(language => [language, read(new URL(`locales/${language}.json`, import.meta.url))]));
const translations = Object.fromEntries(languages.slice(1).map(language => [language, read(join(content, `locales/${language}.json`))]));

/** One task of every part, chosen for the pictures. */
const chosen = {
  'lesen-1': 'stadtnachrichten-mai', 'lesen-2': 'nachtzug', 'lesen-3': 'anzeigen-fruehling',
  'sprachbausteine-1': 'neue-stelle', 'sprachbausteine-2': 'wandergruppe',
  'hoeren-1': 'reisen', 'hoeren-2': 'repair-cafe', 'hoeren-3': 'museum',
};
const audioPath = name => `/api/audio/${media[name].sha256}.m4a`;
const skill = (id, language) => ({id, label: translations[language]?.skills[id] ?? exam.skills.find(entry => entry.id === id).label});

function part(id, language) {
  const type = exam.parts.find(entry => entry.id === id);
  const path = `tasks/${id}/${chosen[id]}`;
  const task = read(join(content, `${path}.json`));
  const texts = translations[language]?.explanations[path]?.texts;
  return {
    id, label: type.label, instruction: type.instruction, credit: task.credit ?? null,
    passage: task.passage?.replace(/\{\{(\d+)\}\}/g, '[$1] ____') ?? null,
    audio: task.audio ? audioPath(task.audio) : null,
    items: task.items.map((item, index) => ({
      id: `${id}-${index + 1}`,
      prompt: (type.first_number ? `${type.first_number + index}. ` : '') + (item.prompt ?? `${index + 1}`),
      options: item.options ?? task.options, answer: item.answer, explanation: texts?.[index] ?? item.explanation,
    })),
  };
}
const open = ({id, ...rest}) => ({...rest, items: rest.items.map(({id: item, prompt, options}) => ({id: item, prompt, options}))});

const writing = read(join(content, 'writing/gartenfest.json'));
/** A section or, as in the API, one of its parts on its own. */
const section = (mode, language) => {
  const single = exam.parts.find(entry => entry.id === mode);
  const {label, parts: ids} = single ? {label: single.label, parts: [mode]} : exam.sections.find(entry => entry.id === mode) ?? {label: 'Schreiben', parts: []};
  const parts = ids.map(id => part(id, language));
  return {
    id: mode, exam: exam.id, mode, label,
    step: 0, parent: null, deadline: null, result: null,
    block: {label, minutes: 0, ready: true, audio_once: false, repeated: [], audio: parts.flatMap(entry => entry.audio ?? []),
      writing: mode === 'schreiben' ? {prompt: writing.prompt, points: writing.points} : null, parts: parts.map(open)},
  };
};
const mockStart = language => {
  const parts = exam.mock[0].parts.map(id => part(id, language));
  return {
    id: 'mock', exam: exam.id, mode: 'mock', label: 'Modelltest', step: 0, parent: null, result: null,
    deadline: new Date(Date.now() + 71.6 * 60_000).toISOString().replace(/\.\d+/, ''),
    block: {label: exam.mock[0].label, minutes: 90, ready: true, audio_once: true, repeated: [], audio: [], writing: null, parts: parts.map(open)},
  };
};
/** Which answers the invented learner got wrong, by part. */
const wrong = {'lesen-1': [3], 'lesen-2': [1, 3], 'lesen-3': [2, 7], 'sprachbausteine-1': [3], 'sprachbausteine-2': [1], 'hoeren-1': [2, 4], 'hoeren-2': [2, 6, 7], 'hoeren-3': [1, 3]};
/** The parts of the finished attempts in the history, [mode, day, right answers by part]. The newest is the mock of `mockResult`. */
const results = [
  ['result', 'mock', '2026-12-18', {'lesen-1': 4, 'lesen-2': 3, 'lesen-3': 8, 'sprachbausteine-1': 9, 'sprachbausteine-2': 9, 'hoeren-1': 3, 'hoeren-2': 7, 'hoeren-3': 3}],
  ['h1', 'hoeren', '2026-12-14', {'hoeren-1': 4, 'hoeren-2': 8, 'hoeren-3': 4}],
  ['m2', 'mock', '2026-12-11', {'lesen-1': 4, 'lesen-2': 3, 'lesen-3': 7, 'sprachbausteine-1': 8, 'sprachbausteine-2': 7, 'hoeren-1': 3, 'hoeren-2': 6, 'hoeren-3': 3}],
  ['m1', 'mock', '2026-12-02', {'lesen-1': 3, 'lesen-2': 3, 'lesen-3': 6, 'sprachbausteine-1': 7, 'sprachbausteine-2': 6, 'hoeren-1': 2, 'hoeren-2': 5, 'hoeren-3': 3}],
];
const sum = (values, field) => values.reduce((total, entry) => total + field(entry), 0);
const score = id => sum(Object.values(results.find(([attempt]) => attempt === id)[3]), value => value);
/** The bars by the rules of Progress.kt: the last three results of a part, a mock counts twice, steps of five percent. */
const progress = language => {
  const {max_points: max, writing_max_points, pass_percent} = exam.written;
  const share = {}, weight = result => result.mock ? 2 : 1, percent = value => Math.round(value * 20) * 5;
  const sections = exam.sections.map(({id: section, label, parts: ids}) => {
    const parts = ids.map(id => {
      const total = part(id, language).items.length;
      const latest = results.filter(entry => id in entry[3]).slice(0, 3)
        .map(([attempt, mode, day, right]) => ({attempt, submitted_at: `${day}T19:30:00Z`, mock: mode === 'mock', score: right[id], total}));
      share[id] = sum(latest, entry => weight(entry) * entry.score) / sum(latest, entry => weight(entry) * entry.total);
      return {id, label: exam.parts.find(entry => entry.id === id).label, percent: percent(share[id]), estimate: false, results: latest};
    });
    return {id: section, label, percent: percent(sum(ids, id => share[id] * max[id]) / sum(ids, id => max[id])), estimate: false, parts};
  });
  const ids = Object.keys(max), written = sum(ids, id => max[id]);
  const points = Math.floor(sum(ids, id => share[id] * max[id]) + 1e-9), pass = Math.ceil((written + writing_max_points) * pass_percent / 100);
  const bar = (id, level, right, percent) => ({...skill(id, language), level, percent, estimate: false, right, answers: 10});
  return [{exam: exam.id, sections, points: {points, max_points: written, writing_max_points, pass_points: pass, writing_needed: Math.max(0, pass - points), estimate: false},
    skills: [bar('verb_order', 'A2', 6, 50), bar('register', 'B1', 7, 85), bar('cases', 'A2', 7, 55), bar('prepositions', 'B1', 6, 90), bar('tenses', 'B1', 5, 85), bar('connectors', 'B1', 4, 75)]}];
};
const mockResult = language => {
  const sections = exam.mock.flatMap(block => block.parts ?? []).map(id => {
    const {items, ...entry} = part(id, language);
    const max = exam.written.max_points[id], missed = wrong[id];
    const score = items.length - missed.length;
    return {label: entry.label, passage: entry.passage, credit: entry.credit, recording: entry.audio, score, total: items.length,
      points: max * score / items.length, max_points: max,
      answers: items.map((item, index) => ({prompt: item.prompt, passed: !missed.includes(index), correct: item.options[item.answer],
        selected: item.options[missed.includes(index) ? (item.answer + 1) % item.options.length : item.answer], explanation: item.explanation}))};
  });
  const subtests = exam.written.subtests.map(id => {
    const own = sections.filter((_, index) => Object.keys(wrong)[index].startsWith(id));
    return {label: exam.sections.find(entry => entry.id === id).label, points: sum(own, entry => entry.points), max_points: sum(own, entry => entry.max_points)};
  });
  const points = subtests.reduce((sum, entry) => sum + entry.points, 0);
  const max = subtests.reduce((sum, entry) => sum + entry.max_points, 0) + exam.written.writing_max_points;
  const pass = max * exam.written.pass_percent / 100;
  return {sections, overdue: false, written: {subtests, points, max_points: max, writing_max_points: exam.written.writing_max_points,
    pass_points: pass, writing_needed: Math.max(0, pass - points)}};
};

const letter = language => {
  const {review} = story[language];
  return {
    id: 'letter', exam: exam.id, mode: 'schreiben', label: 'Schreiben', step: 0, parent: null, deadline: null, block: null,
    result: {sections: [], overdue: false}, writing: {prompt: writing.prompt, points: writing.points, letter: story.en.letter},
    review: {
      summary: review.summary,
      points: writing.points.map(point => ({point, covered: true, status: 'covered', quote: null})),
      errors: story.en.mistakes.map((mistake, index) => ({...mistake, label: skill(mistake.skill, language).label, explanation: review.explanations[index]})),
      focus: {label: skill('prepositions', language).label, status: 'correct', quote: 'Ich freue mich auf Samstag!', comment: review.focus},
    },
    skill: skill('verb_order', language),
  };
};

const history = language => {
  const entry = (id, mode, day, minutes, more = {}) => ({
    id, exam: exam.id, mode, label: mode === 'mock' ? 'Modelltest' : mode === 'drill' ? skill(more.drill, language).label : section(mode, language).label,
    started_at: `${day}T17:00:00Z`, submitted_at: new Date(Date.parse(`${day}T17:00:00Z`) + minutes * 60_000).toISOString(),
    score: 0, total: 0, reviewed: false, skill: null, sections: [], outcomes: [], ...more,
  });
  const outcome = (kind, id, quote, correction = null) => ({kind, skill: id, label: skill(id, language).label, count: kind === 'found' ? 1 : 0, examples: quote ? [{quote, correction}] : []});
  const [verb, cases] = story.en.mistakes;
  return {
    profile: {email: 'mira@example.org'},
    attempts: [
      {...entry('lesen', 'lesen', '2026-12-20', 0), submitted_at: null},
      entry('letter', 'schreiben', '2026-12-19', 24, {reviewed: true, outcomes: [outcome('fixed', 'prepositions', 'Ich freue mich auf Samstag!'), outcome('found', 'verb_order', verb.quote, verb.correction), outcome('found', 'cases', cases.quote, cases.correction)]}),
      entry('result', 'mock', '2026-12-18', 141, {score: score('result'), total: 60}),
      entry('d2', 'drill', '2026-12-16', 6, {drill: 'prepositions', score: 6, total: 6, outcomes: [outcome('practised', 'prepositions')]}),
      entry('h1', 'hoeren', '2026-12-14', 28, {score: score('h1'), total: 20}),
      entry('m2', 'mock', '2026-12-11', 146, {score: score('m2'), total: 60, reviewed: true, outcomes: [outcome('found', 'prepositions', 'Ich warte für den Bus', 'Ich warte auf den Bus')]}),
      entry('l1', 'schreiben', '2026-12-08', 27, {reviewed: true, outcomes: [outcome('fixed', 'tenses', 'Ich bin nach Hause gefahren')]}),
      entry('m1', 'mock', '2026-12-02', 149, {score: score('m1'), total: 60, reviewed: true, outcomes: [outcome('found', 'tenses', 'Ich habe nach Hause gefahren', 'Ich bin nach Hause gefahren')]}),
    ],
    skills: [
      {id: 'verb_order', errors: 2, letters: 2, last_check: null, state: 'open', since: '2026-12-19T17:24:00Z'},
      {id: 'cases', errors: 1, letters: 1, last_check: null, state: 'open', since: '2026-12-19T17:24:00Z'},
      {id: 'prepositions', errors: 1, letters: 2, last_check: 'correct', state: 'fixed', since: '2026-12-19T17:24:00Z'},
      {id: 'tenses', errors: 1, letters: 2, last_check: 'correct', state: 'fixed', since: '2026-12-08T17:27:00Z'},
    ].map(state => ({exam: exam.id, ...state, ...skill(state.id, language)})),
    mistakes: [{exam: exam.id, count: 9}], progress: progress(language),
    levels: progress(language)[0].skills.map(({id, level}) => ({exam: exam.id, skill: id, level})),
  };
};
/** Decks of the Phrases tab and one card to study. */
const decks = [
  {id: 'deck-1', parent: null, name: 'Verben mit Präposition', new_per_day: 20, reviews_per_day: 200, counts: {new: 4, learning: 0, review: 11, total: 46}},
  {id: 'deck-2', parent: null, name: 'Für Briefe', new_per_day: 20, reviews_per_day: 200, counts: {new: 0, learning: 0, review: 6, total: 31}},
];
const card = language => {
  // The server explains cards only in these languages. A learner with the app in German chooses one of them.
  const text = (story[language].card ? story[language] : story.en).card;
  const content = {
    phrase: 'sich freuen auf', pattern: 'auf + Akk.', meaning: text.meaning, usage: text.usage, level: 'B1',
    examples: [{text: 'Ich freue mich auf das Gartenfest am Samstag.', translation: text.question}, {text: 'Die Kinder freuen sich schon auf die Ferien.', translation: text.second}],
    gap: {answer: 'auf', options: ['an', 'auf', 'für']}, forms: {present: null, past: 'freute sich', perfect: 'hat sich gefreut'}, related: [],
    mistake: {wrong: 'Ich freue mich auf dem Besuch.', right: 'Ich freue mich auf den Besuch.', why: text.why}, colloquial: null,
  };
  // With a recording and without the consent for it the app stays silent after the answer.
  const audio = [content.phrase, ...content.examples.map(entry => entry.text)].map((text, index) => ({text, path: `/api/notes/note-1/audio/${index}.mp3`}));
  return {id: 'card-1', deck: 'deck-1', note: {id: 'note-1', kind: 'phrase', content, tags: [], language, generated: true, audio}, page: null,
    state: 'review', due: null, reps: 3, lapses: 0, suspended: false,
    answers: [{rating: 1, minutes: 10, days: null}, {rating: 2, minutes: null, days: 6}, {rating: 3, minutes: null, days: 14}, {rating: 4, minutes: null, days: 27}]};
};
/** A round of short practice with real sentences of the bank, each as a choice. The third one trains the rule of the letter. */
const round = ['prepositions-a1-1', 'register-a1-2', 'verb_order-a2-6', 'cases-a2-1', 'tenses-b1-3', 'connectors-b1-1', 'prepositions-b1-1', 'cases-b1-3', 'register-b1-1', 'verb_order-b1-14'];
const rules = read(join(content, 'exercises/rules.json'));
const training = language => {
  const label = translations[language]?.labels.mixed ?? 'Mixed practice';
  const exercises = round.map(id => {
    const [name, level] = id.split('-');
    const item = read(join(content, `exercises/${name}/${level}.json`)).items.find(entry => entry.id === id);
    const text = item.text.replaceAll(' | ', ' '), right = text.match(/\{(.+)\}/)[1];
    return {id, format: 'choice', section: skill(name, language).label, level: level.toUpperCase(), prompt: text.replace(/\{.+\}/, '…').replace(/…\.$/, '…'), ending: null, context: item.context ?? null, hint: item.hint ?? null,
      options: [item.wrong[0], right, ...item.wrong.slice(1)], accept: [right], solution: text.replace(/[{}]/g, ''), explanation: translations[language]?.rules[item.rule] ?? rules[item.rule], note: item.note ?? null};
  });
  return {id: 'drill', exam: exam.id, mode: 'drill', label, step: 0, parent: null, deadline: null, result: null, practice: 'mixed', level: null,
    block: {label, minutes: 0, ready: true, audio_once: false, repeated: [], audio: [], writing: null, parts: [], exercises}};
};
const catalog = language => ({exams: [{id: exam.id, title: exam.title, level: exam.level, levels: ['A1', 'A2', 'B1', 'B2', 'C1', 'C2'], sound_check: audioPath(exam.sound_check),
  modes: [{id: 'mock', label: 'Modelltest'}, ...exam.sections.map(({id, label, parts}) => ({id, label, parts: parts.map(part => ({id: part, label: exam.parts.find(entry => entry.id === part).label}))})), {id: 'schreiben', label: 'Schreiben'}],
  skills: exam.skills.map(({id}) => skill(id, language))}]});

createServer((request, response) => {
  const {pathname, searchParams} = new URL(request.url, 'http://localhost');
  const language = languages.find(code => request.headers['accept-language']?.startsWith(code)) ?? 'en';
  const send = value => { response.writeHead(value === undefined ? 204 : 200, {'content-type': 'application/json'}).end(value === undefined ? '' : JSON.stringify(value)); };
  request.resume();
  if (pathname.startsWith('/api/audio/')) {
    const name = Object.keys(media).find(file => pathname.includes(media[file].sha256));
    const file = name && join(audio, name);
    if (!file || !existsSync(file)) { response.writeHead(404).end(); return; }
    response.writeHead(200, {'content-type': 'audio/mp4', 'content-length': statSync(file).size});
    createReadStream(file).pipe(response);
    return;
  }
  if (pathname === '/health') return send({status: 'ok'});
  if (pathname === '/api/sessions') return send({token: 'screens'});
  if (pathname === '/api/catalog') return send(catalog(language));
  if (request.method === 'DELETE' || pathname.endsWith('/view')) return send();
  if (pathname === '/api/decks') return send({decks, package_bytes: 100_000_000});
  if (pathname.startsWith('/api/decks/') && pathname.endsWith('/queue')) return send({counts: decks[0].counts, cards: [card(language)]});
  if (pathname.startsWith('/api/decks/') && pathname.endsWith('/cards')) return send({cards: [card(language)], next_offset: null});
  if (pathname === '/api/attempts' && request.method === 'GET') return send(history(language));
  // A started attempt gets its own number, otherwise the app would continue the draft of an earlier run.
  // It keeps this id when it is opened again, because the app ties the draft to it.
  const number = pathname.split('/')[3], id = number ? number.replace(/-\d{13}$/, '') : searchParams.get('mode');
  const started = {id: number ?? `${id}-${Date.now()}`};
  if (id === 'mock') return send({...mockStart(language), ...started});
  if (id === 'letter') return send(letter(language));
  if (id === 'result') return send({...mockStart(language), id: 'result', deadline: null, block: null, result: mockResult(language), writing: null, review: null, skill: null});
  if (id === 'drill') return send({...training(language), ...started});
  if (id in chosen || ['lesen', 'sprachbausteine', 'hoeren', 'schreiben'].includes(id)) return send({...section(id, language), ...started});
  response.writeHead(404, {'content-type': 'application/json'}).end('{"code":"not_found"}');
}).listen(port, process.env.SCREENS_HOST ?? '127.0.0.1');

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
const section = (mode, language) => {
  const parts = exam.sections.find(entry => entry.id === mode)?.parts.map(id => part(id, language)) ?? [];
  return {
    id: mode, exam: exam.id, mode, label: mode === 'schreiben' ? 'Schreiben' : exam.sections.find(entry => entry.id === mode).label,
    step: 0, parent: null, deadline: null, result: null,
    block: {label: mode === 'schreiben' ? 'Schreiben' : exam.sections.find(entry => entry.id === mode).label, minutes: 0, ready: true, audio_once: false, repeated: [], audio: parts.flatMap(entry => entry.audio ?? []),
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
    const sum = field => own.reduce((total, entry) => total + entry[field], 0);
    return {label: exam.sections.find(entry => entry.id === id).label, points: sum('points'), max_points: sum('max_points')};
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
      entry('result', 'mock', '2026-12-18', 141, {score: 46, total: 60}),
      entry('d2', 'drill', '2026-12-16', 6, {drill: 'prepositions', score: 6, total: 6, outcomes: [outcome('practised', 'prepositions')]}),
      entry('h1', 'hoeren', '2026-12-14', 28, {score: 16, total: 20}),
      entry('m2', 'mock', '2026-12-11', 146, {score: 41, total: 60, reviewed: true, outcomes: [outcome('found', 'prepositions', 'Ich warte für den Bus', 'Ich warte auf den Bus')]}),
      entry('l1', 'schreiben', '2026-12-08', 27, {reviewed: true, outcomes: [outcome('fixed', 'tenses', 'Ich bin nach Hause gefahren')]}),
      entry('m1', 'mock', '2026-12-02', 149, {score: 35, total: 60, reviewed: true, outcomes: [outcome('found', 'tenses', 'Ich habe nach Hause gefahren', 'Ich bin nach Hause gefahren')]}),
    ],
    skills: [
      {id: 'verb_order', errors: 2, letters: 2, last_check: null, state: 'open', since: '2026-12-19T17:24:00Z'},
      {id: 'cases', errors: 1, letters: 1, last_check: null, state: 'open', since: '2026-12-19T17:24:00Z'},
      {id: 'prepositions', errors: 1, letters: 2, last_check: 'correct', state: 'fixed', since: '2026-12-19T17:24:00Z'},
      {id: 'tenses', errors: 1, letters: 2, last_check: 'correct', state: 'fixed', since: '2026-12-08T17:27:00Z'},
    ].map(state => ({exam: exam.id, ...state, ...skill(state.id, language)})),
  };
};
const catalog = language => ({exams: [{id: exam.id, title: exam.title, sound_check: audioPath(exam.sound_check),
  modes: [{id: 'mock', label: 'Modelltest'}, ...exam.sections.map(({id, label}) => ({id, label})), {id: 'schreiben', label: 'Schreiben'}],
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
  if (pathname === '/api/attempts' && request.method === 'GET') return send(history(language));
  // A started attempt gets its own number, otherwise the app would continue the draft of an earlier run.
  const id = pathname === '/api/attempts' ? searchParams.get('mode') : pathname.split('/')[3]?.split('-')[0];
  const started = pathname === '/api/attempts' ? {id: `${id}-${Date.now()}`} : {};
  if (id === 'mock') return send({...mockStart(language), ...started});
  if (id === 'letter') return send(letter(language));
  if (id === 'result') return send({...mockStart(language), id: 'result', deadline: null, block: null, result: mockResult(language), writing: null, review: null, skill: null});
  if (['lesen', 'sprachbausteine', 'hoeren', 'schreiben'].includes(id)) return send({...section(id, language), ...started});
  response.writeHead(404, {'content-type': 'application/json'}).end('{"code":"not_found"}');
}).listen(port, process.env.SCREENS_HOST ?? '127.0.0.1');

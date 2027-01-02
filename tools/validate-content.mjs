// Checks every exam in content/ and prints one line per problem. Usage: node tools/validate-content.mjs [folder]
import { existsSync, readdirSync, readFileSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { answerOf, chunks, contentFiles, normalize, part as expand, sentence } from './content-format.mjs';
import { checks, evidenceDigest } from './content-review.mjs';
import { narrator, readManifest } from './media.mjs';

const text = value => typeof value === 'string' && value.trim() !== '';
const levels = ['A1', 'A2', 'B1', 'B2', 'C1', 'C2'];
const statuses = ['draft', 'validated', 'reviewed', 'retired'];
// Licences that allow a recording to be distributed with the tasks (ADR 0022).
const licenses = /^(CC0|Public Domain|CC BY(-SA)? \d\.\d)/;

export function validateExam(folder) {
  const problems = [];
  const fail = (where, message) => problems.push(`${where}: ${message}`);
  const read = path => {
    try { return JSON.parse(readFileSync(join(folder, path), 'utf8')); }
    catch (error) { fail(path, `not valid JSON (${error.message})`); return null; }
  };
  const list = name => existsSync(join(folder, name)) ? readdirSync(join(folder, name)).filter(file => !file.startsWith('.')).sort() : [];
  const exam = read('exam.json');
  if (!exam) return problems;
  for (const field of ['id', 'title', 'language', 'explanation_language']) if (!text(exam[field])) fail('exam.json', `${field} is required`);
  if (!levels.includes(exam.level)) fail('exam.json', `level must be one of: ${levels.join(', ')}`);
  const skills = new Set((exam.skills ?? []).map(skill => skill.id));
  const topics = new Set(exam.topics ?? []);
  const recordings = readManifest(join(folder, 'audio')).files;
  if (exam.sound_check && !recordings[exam.sound_check]) fail('exam.json', `recording ${exam.sound_check} is not in audio/media.json`);
  for (const [name, recording] of Object.entries(recordings)) {
    const where = `audio/media.json → ${name}`;
    const speakers = Array.isArray(recording.speakers) ? recording.speakers : [];
    if (!licenses.test(recording.license)) fail(where, 'the licence must allow distribution: CC0, CC BY or CC BY-SA');
    if (!text(recording.source)) fail(where, 'source is required: a link to the original or the origin of the recording');
    if (recording.narrator !== narrator) fail(where, `one narrator reads all instructions: "narrator": "${narrator}"`);
    if (name !== exam.sound_check && (!speakers.length || !speakers.every(speaker => text(speaker.name) && ['human', 'synthetic'].includes(speaker.kind)))) fail(where, 'speakers need name and kind: human or synthetic');
    if (speakers.some(speaker => speaker.kind === 'human') && !/^https:\/\//.test(recording.source) && recording.consent !== 'signed')
      fail(where, 'your own recording of people needs their consent: "consent": "signed"');
  }

  // The server shows the transcript of a recipe with results that played one of its earlier recordings, so a hash belongs to one recipe.
  const known = new Set(Object.values(recordings).map(recording => recording.sha256));
  for (const file of list('audio').filter(name => name.endsWith('.cut.json'))) {
    const {earlier_recordings: earlier = []} = read(`audio/${file}`) ?? {};
    if (!Array.isArray(earlier)) { fail(`audio/${file}`, 'earlier_recordings must be a list'); continue; }
    for (const hash of earlier) {
      if (typeof hash !== 'string' || !/^[a-f0-9]{64}$/.test(hash) || known.has(hash)) fail(`audio/${file}`, 'earlier_recordings needs SHA-256 hashes of replaced files, each listed once');
      known.add(hash);
    }
  }

  const checkHeader = (where, data, id) => {
    if (data.id !== id) fail(where, `id must be "${id}", the same as the file name`);
    if (!Number.isInteger(data.version) || data.version < 1) fail(where, 'version must be an integer from 1');
    if (!statuses.includes(data.status)) fail(where, `status must be one of: ${statuses.join(', ')}`);
    if (!['validated', 'reviewed'].includes(data.status)) return;
    const receipt = data.review;
    const method = data.status === 'reviewed' ? 'human' : 'automated';
    try {
      if (receipt?.method !== method || receipt.file !== where || receipt.version !== data.version
        || receipt.digest !== evidenceDigest(folder, where, data) || !checks.every(check => receipt.checks?.[check] === true)
        || !Array.isArray(receipt.findings) || receipt.findings.length !== 0
        || (method === 'automated' && !text(receipt.reviewer_profile))) {
        fail(where, 'publication needs a current review receipt without findings');
      }
    } catch (error) { fail(where, `the receipt could not be verified (${error.message})`); }
  };
  const checkTranscript = (where, recording) => {
    const stem = recording.replace(/\.m4a$/, '');
    const recipe = `audio/${stem}.cut.json`;
    const transcript = join(folder, 'audio', `${stem}.txt`);
    const hasTranscript = existsSync(transcript);
    if (!hasTranscript) fail(where, `no transcript for the recording ${recording}`);
    const texts = existsSync(join(folder, recipe)) ? read(recipe)?.texts : null;
    if (!Array.isArray(texts) || texts.length === 0 || !texts.every(item => text(item?.transcript))) {
      fail(where, `the recipe of ${recording} has no transcript to show after the attempt`);
      return;
    }
    if (!hasTranscript) return;
    // The full transcript includes narrator turns and repeat markers. Compare each excerpt to the one served by the API.
    const reviewed = readFileSync(transcript, 'utf8').split(/(?:^|\n\n)Sprecher: [^\n]*/)
      .map(excerpt => excerpt.trim()).filter(excerpt => excerpt && excerpt !== '[Wiederholung]');
    if (reviewed.length !== texts.length || texts.some((item, index) => item.transcript !== reviewed[index]))
      fail(where, `the recipe of ${recording} differs from the reviewed transcript in ${stem}.txt`);
  };
  const checkPart = (where, part, itemIds) => {
    const name = `${where} → ${part.id ?? part.label}`;
    if (!text(part.id) || !text(part.label)) fail(name, 'id and label are required');
    if (part.audio) {
      if (recordings[part.audio]) checkTranscript(name, part.audio);
      else fail(name, `recording ${part.audio} is not in audio/media.json`);
    }
    if (!Array.isArray(part.items) || part.items.length === 0) { fail(name, 'at least one item is required'); return; }
    const gaps = [...(part.passage ?? '').matchAll(/\{\{(\d+)\}\}/g)].map(match => Number(match[1]));
    if (gaps.length && gaps.join() !== part.items.map((_, index) => index + 1).join())
      fail(name, 'gaps {{1}}, {{2}}… must be in order and match the number of items');
    for (const item of part.items) {
      const label = `${name} → ${item.id}`;
      if (!text(item.id) || itemIds.has(item.id)) fail(label, 'the item id must be non-empty and unique');
      itemIds.add(item.id);
      if (!text(item.prompt)) fail(label, 'prompt is required');
      if (!Array.isArray(item.options) || item.options.length < 2 || !item.options.every(text)
        || new Set(item.options.map(option => option.trim())).size !== item.options.length) { fail(label, 'at least two different non-empty options are required'); continue; }
      if (!Number.isInteger(item.answer) || !item.options[item.answer]) fail(label, 'answer must be an option index starting at 0');
      if (!text(item.explanation)) fail(label, 'explanation is required');
      else if (/^((the )?(correct|right) (answer|option)|richtige antwort)\b/i.test(item.explanation)) fail(label, 'the explanation must explain the answer, not repeat it');
    }
    const keys = part.items.map(item => item.answer);
    const step = keys[1] - keys[0];
    if (keys.length >= 5 && part.items[0].options.length > 2 && keys.every((key, index) => index === 0 || key - keys[index - 1] === step))
      fail(name, 'the answers follow a predictable order, shuffle the options');
    if (keys.length >= 5 && part.items[0].options.length === 2 && keys.every((key, index) => index === 0 || key !== keys[index - 1]))
      fail(name, 'the answers strictly alternate, change the statements');
  };

  const checkTopics = (where, data) => {
    if (!Array.isArray(data.topics) || !data.topics.every(topic => topics.has(topic))) fail(where, 'topics must be a list of topics from exam.json');
  };

  const letters = new Set();
  for (const file of list('writing')) {
    const where = `writing/${file}`;
    const task = read(where);
    if (!task) continue;
    checkHeader(where, task, file.replace(/\.json$/, ''));
    checkTopics(where, task);
    if (task.status !== 'retired') letters.add(task.id);
    if (!text(task.prompt)) fail(where, 'prompt is required');
    if (!['formal', 'informal'].includes(task.register)) fail(where, 'register must be formal or informal');
    if (!Array.isArray(task.points) || task.points.length < 2 || !task.points.every(text)) fail(where, 'at least two points are required');
  }
  if (letters.size < 2) fail('writing', 'the letter cycle needs at least two topics');

  const drilled = new Set();
  for (const file of list('drills')) {
    const where = `drills/${file}`;
    const drill = read(where);
    if (!drill) continue;
    checkHeader(where, drill, file.replace(/\.json$/, ''));
    if (!text(drill.label)) fail(where, 'label is required');
    if (!skills.has(drill.skill)) fail(where, `skill "${drill.skill}" is not described in exam.json`);
    drilled.add(drill.skill);
    const ids = new Set();
    for (const part of drill.parts ?? []) checkPart(where, part, ids);
  }
  for (const skill of skills) if (!drilled.has(skill)) fail('drills', `skill "${skill}" has no drill`);

  const bank = existsSync(join(folder, 'exercises'));
  const rules = bank ? read('exercises/rules.json') ?? {} : {};
  const usedRules = new Set();
  const seen = new Map();
  if (bank) for (const skill of readdirSync(join(folder, 'exercises'), {withFileTypes: true}).filter(entry => entry.isDirectory()).map(entry => entry.name)) {
    if (!skills.has(skill)) fail(`exercises/${skill}`, 'exam.json has no such skill');
    for (const file of list(`exercises/${skill}`)) {
      const where = `exercises/${skill}/${file}`;
      const set = read(where);
      if (!set) continue;
      checkHeader(where, set, file.replace(/\.json$/, ''));
      if (set.skill !== skill) fail(where, `skill must be "${skill}", the same as the folder`);
      if (!levels.includes(set.level) || set.level.toLowerCase() !== set.id) fail(where, `level must be one of ${levels.join(', ')} and match the file name`);
      for (const [index, item] of (set.items ?? []).entries()) {
        const name = `${where} → ${item.id}`;
        const id = `${skill}-${set.id}-${index + 1}`;
        if (item.id !== id) fail(name, `the item id must be "${id}": the history of learners refers to it, so add new sentences at the end`);
        usedRules.add(item.rule);
        if (!text(rules[item.rule])) fail(name, `rule "${item.rule}" is not in exercises/rules.json`);
        if (!text(item.text)) { fail(name, 'text is required'); continue; }
        const key = normalize(sentence(item.text)) + (item.context ?? '');
        if (seen.has(key)) fail(name, `the sentence is the same as in ${seen.get(key)}`);
        seen.set(key, item.id);
        const answer = answerOf(item.text);
        const formats = item.formats ?? [];
        if (!formats.length || !formats.every(format => ['choice', 'input', 'fix', 'order'].includes(format))) fail(name, 'formats must list choice, input, fix or order');
        if (formats.some(format => format !== 'order')) {
          if (!answer || (item.text.match(/\{/g) ?? []).length !== 1) fail(name, 'exactly one gap in braces is required');
          else if (!Array.isArray(item.wrong) || item.wrong.length < 2 || !item.wrong.every(text)) fail(name, 'at least two wrong answers are required');
          else {
            const all = [answer, ...item.wrong, ...(item.accept ?? [])].map(normalize);
            if (new Set(all).size !== all.length) fail(name, 'answers must differ by more than case, punctuation or umlauts');
            if (formats.includes('fix')) {
              if ([answer, ...item.wrong].some(word => /\s/.test(word))) fail(name, 'the format fix needs single words');
              const words = normalize(sentence(item.text.replace(`{${answer}}`, item.wrong[0]))).split(' ');
              if (words.filter(word => word === normalize(item.wrong[0])).length !== 1) fail(name, 'the wrong word occurs twice, so the mistake is ambiguous');
            }
          }
        }
        if (formats.includes('order')) {
          const count = chunks(item.text).length;
          if (count < 3) fail(name, 'the format order needs at least three parts after the first one');
          const plain = Array.from({length: count}, (_, i) => i + 1).join('');
          for (const order of item.orders ?? []) if (order === plain || [...order].sort().join('') !== plain) fail(name, `orders: "${order}" is not another order of the ${count} parts`);
          // The server shuffles the parts until they are in a wrong order, so it would never finish.
          const all = plain.split('').reduce((product, digit) => product * Number(digit), 1);
          if (new Set([plain, ...item.orders ?? []]).size >= all) fail(name, 'every order of the parts is accepted, so there is nothing to put in order');
        }
      }
    }
  }
  for (const rule of Object.keys(rules)) if (!usedRules.has(rule)) fail('exercises/rules.json', `rule "${rule}" is not used`);

  const types = new Map((exam.parts ?? []).map(type => [type.id, type]));
  const stock = new Set();
  for (const name of list('tasks')) if (!types.has(name)) fail(`tasks/${name}`, 'exam.json has no such type in parts');
  for (const type of types.values()) for (const file of list(`tasks/${type.id}`)) {
    const where = `tasks/${type.id}/${file}`;
    const task = read(where);
    if (!task) continue;
    checkHeader(where, task, file.replace(/\.json$/, ''));
    checkTopics(where, task);
    if (task.status !== 'retired') stock.add(type.id);
    const ready = expand(type, task);
    checkPart(where, ready, new Set());
    if (ready.items.length !== type.items) fail(where, `${type.items} items required, found ${ready.items.length}`);
    if (ready.items.some(item => item.options?.length !== type.options)) fail(where, `every item needs ${type.options} options`);
    // With a shared list every option fits once, except "Keine Anzeige".
    const used = task.options?.length > 2 ? ready.items.map(item => task.options[item.answer]).filter(option => option !== 'Keine Anzeige') : [];
    if (new Set(used).size !== used.length) fail(where, 'an option from the shared list fits two items');
    const listening = type.listening;
    if (!listening) continue;
    if (!task.audio) { fail(where, 'Hören needs an audio recording'); continue; }
    const speakers = (recordings[task.audio]?.speakers ?? []).filter(speaker => !listening.human || speaker.kind === 'human');
    if (new Set(speakers.map(speaker => speaker.name)).size < listening.speakers)
      fail(where, listening.human ? `at least ${listening.speakers} different human voices are required` : `at least ${listening.speakers} different voices are required`);
  }
  const mock = (exam.mock ?? []).flatMap(block => {
    if (!text(block.label) || !Number.isInteger(block.minutes) || block.minutes < 1) fail('exam.json', 'a mock block needs label and minutes');
    if (!block.writing && !block.parts?.length) fail('exam.json', `mock block "${block.label}" is empty`);
    return block.parts ?? [];
  });
  if (!mock.length) fail('exam.json', 'the mock scheme is required');
  if (new Set(mock).size !== mock.length) fail('exam.json', 'a part is repeated in mock');
  for (const part of new Set([...mock, ...(exam.sections ?? []).flatMap(section => section.parts)])) {
    if (!types.has(part)) fail('exam.json', `part "${part}" is not described in parts`);
    else if (!stock.has(part)) fail(`tasks/${part}`, `no tasks for "${types.get(part).label}"`);
  }
  // Points of the written exam: the server gives no summary when a weight is missing, so the check catches it first.
  if (exam.written) {
    const positive = value => typeof value === 'number' && value > 0;
    const {pass_percent: percent, writing_max_points: writing, subtests, max_points: weights = {}} = exam.written;
    if (!Number.isInteger(percent) || percent < 1 || percent > 100) fail('exam.json', 'written.pass_percent must be a whole number from 1 to 100');
    if (!positive(writing) || !exam.mock?.some(block => block.writing)) fail('exam.json', 'written.writing_max_points needs a positive number and a Schreiben block in mock');
    const sections = new Map((exam.sections ?? []).map(section => [section.id, section]));
    const scored = (subtests ?? []).flatMap(id => sections.get(id)?.parts ?? (fail('exam.json', `written.subtests: no section "${id}"`), []));
    if (new Set(scored).size !== scored.length) fail('exam.json', 'written.subtests share a part');
    for (const part of mock) if (!scored.includes(part)) fail('exam.json', `written.subtests do not count the mock part "${part}"`);
    for (const part of scored) if (!mock.includes(part)) fail('exam.json', `written.subtests count "${part}", which is not in the mock`);
    for (const [part, points] of Object.entries(weights)) {
      if (!scored.includes(part)) fail('exam.json', `written.max_points: "${part}" is not a part of the subtests`);
      else if (!positive(points)) fail('exam.json', `written.max_points of "${part}" must be a positive number`);
    }
    for (const part of scored) if (!(part in weights)) fail('exam.json', `written.max_points: the mock part "${part}" needs a weight`);
    // The readiness needs the grades of the letter, and the grades need one criterion that the server takes from the task points.
    const {reserve, writing_grades: grades = [], writing_criteria: criteria = []} = exam.written;
    if (reserve !== undefined || grades.length || criteria.length) {
      if (!Number.isInteger(reserve) || reserve < 0) fail('exam.json', 'written.reserve must be a whole number from 0');
      if (grades.length !== 4 || grades.some((points, index) => !Number.isInteger(points) || points < 0 || index && points >= grades[index - 1])) fail('exam.json', 'written.writing_grades needs falling points for A, B, C and D');
      if (grades[0] * criteria.length !== writing) fail('exam.json', 'written.writing_criteria with the best grade must add up to writing_max_points');
      if (criteria.filter(criterion => criterion.from_points).length !== 1) fail('exam.json', 'written.writing_criteria needs exactly one criterion from_points');
      if (new Set(criteria.map(criterion => criterion.id)).size !== criteria.length) fail('exam.json', 'written.writing_criteria share an id');
      if (criteria.some(({from_points, greeting_and_closing: framed}) => framed !== undefined && (framed !== true || from_points))) fail('exam.json', 'written.writing_criteria: greeting_and_closing is true or left out, and not for from_points');
      for (const {id, label, hint} of criteria) if (!/^[a-z_]+$/.test(id ?? '') || !text(label) || !text(hint)) fail('exam.json', `written.writing_criteria: "${id}" needs an id, a label and a hint`);
    }
  }
  // A translation may be incomplete while a task is a draft, but never stale or shifted: the server would drop it.
  const explained = new Map(contentFiles(folder).filter(file => !/^(writing|exercises)\//.test(file)).map(file => {
    const entry = read(file) ?? {};
    return [file.replace(/\.json$/, ''), {entry, items: entry.items ?? (entry.parts ?? []).flatMap(part => part.items ?? [])}];
  }));
  const labelled = new Set([...types.keys(), ...(exam.sections ?? []).map(section => section.id), ...(exam.practice ?? []).map(practice => practice.id),
    ...(exam.written?.writing_criteria ?? []).map(criterion => criterion.id)]);
  const drills = new Set([...explained.keys()].filter(path => path.startsWith('drills/')).map(path => path.slice(7)));
  for (const file of list('locales')) {
    const where = `locales/${file}`;
    const locale = read(where);
    if (!locale) continue;
    if (locale.language !== file.replace(/\.json$/, '') || locale.language === exam.explanation_language) fail(where, 'language must match the file name and differ from explanation_language');
    for (const [group, known] of [['labels', labelled], ['skills', skills], ['drills', drills]]) {
      for (const [id, label] of Object.entries(locale[group] ?? {})) if (!known.has(id) || !text(label)) fail(where, `${group}: "${id}" is unknown or empty`);
    }
    for (const [path, {version, texts}] of Object.entries(locale.explanations ?? {})) {
      const task = explained.get(path);
      if (!task) fail(where, `"${path}" is not in the exam`);
      else if (version !== task.entry.version) fail(where, `"${path}" translates version ${version}, the task is at version ${task.entry.version}`);
      else if (!Array.isArray(texts) || texts.length !== task.items.length || !texts.every(text)) fail(where, `"${path}" needs ${task.items.length} explanations`);
    }
    for (const [path, {entry}] of explained) if (['validated', 'reviewed'].includes(entry.status) && !locale.explanations?.[path]) fail(where, `"${path}" is published without a translation`);
    for (const rule of Object.keys(locale.rules ?? {})) if (!(rule in rules)) fail(where, `rules: "${rule}" is unknown`);
    for (const rule of Object.keys(rules)) if (!text(locale.rules?.[rule])) fail(where, `rule "${rule}" is not translated`);
    for (const skill of skills) if (!text(locale.skills?.[skill])) fail(where, `skill "${skill}" is not translated`);
  }
  return problems;
}

export function validateAll(root) {
  return readdirSync(root, { withFileTypes: true }).filter(entry => entry.isDirectory())
    .flatMap(entry => validateExam(join(root, entry.name)).map(problem => `${entry.name}/${problem}`));
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const problems = validateAll(process.argv[2] ?? fileURLToPath(new URL('../content', import.meta.url)));
  for (const problem of problems) console.error(problem);
  console.log(problems.length ? `Problems found: ${problems.length}` : 'Content structure, translations and receipts are valid.');
  process.exitCode = problems.length ? 1 : 0;
}

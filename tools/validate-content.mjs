// Checks every exam in content/ and prints one line per problem. Usage: node tools/validate-content.mjs [folder]
import { existsSync, readdirSync, readFileSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { part as expand } from './content-format.mjs';
import { checks, evidenceDigest } from './content-review.mjs';
import { narrator, readManifest } from './media.mjs';

const text = value => typeof value === 'string' && value.trim() !== '';
const statuses = ['draft', 'validated', 'reviewed', 'retired'];
// Лицензии, с которыми запись можно распространять вместе с заданиями (ADR 0022).
const licenses = /^(CC0|Public Domain|CC BY(-SA)? \d\.\d)/;

export function validateExam(folder) {
  const problems = [];
  const fail = (where, message) => problems.push(`${where}: ${message}`);
  const read = path => {
    try { return JSON.parse(readFileSync(join(folder, path), 'utf8')); }
    catch (error) { fail(path, `не читается как JSON (${error.message})`); return null; }
  };
  const list = name => existsSync(join(folder, name)) ? readdirSync(join(folder, name)).filter(file => !file.startsWith('.')).sort() : [];
  const exam = read('exam.json');
  if (!exam) return problems;
  for (const field of ['id', 'title', 'language', 'explanation_language']) if (!text(exam[field])) fail('exam.json', `нужно поле ${field}`);
  const skills = new Set((exam.skills ?? []).map(skill => skill.id));
  const topics = new Set(exam.topics ?? []);
  const recordings = readManifest(join(folder, 'audio')).files;
  if (exam.sound_check && !recordings[exam.sound_check]) fail('exam.json', `нет записи ${exam.sound_check} в audio/media.json`);
  for (const [name, recording] of Object.entries(recordings)) {
    const where = `audio/media.json → ${name}`;
    const speakers = Array.isArray(recording.speakers) ? recording.speakers : [];
    if (!licenses.test(recording.license)) fail(where, 'нужна лицензия, которая разрешает распространение: CC0, CC BY или CC BY-SA');
    if (!text(recording.source)) fail(where, 'нужен source: ссылка на оригинал или происхождение записи');
    if (recording.narrator !== narrator) fail(where, `инструкции читает один диктор: "narrator": "${narrator}"`);
    if (name !== exam.sound_check && (!speakers.length || !speakers.every(speaker => text(speaker.name) && ['human', 'synthetic'].includes(speaker.kind)))) fail(where, 'в speakers нужны name и kind: human или synthetic');
    if (speakers.some(speaker => speaker.kind === 'human') && !/^https:\/\//.test(recording.source) && recording.consent !== 'signed')
      fail(where, 'для собственной записи людей нужно согласие: "consent": "signed"');
  }

  const checkHeader = (where, data, id) => {
    if (data.id !== id) fail(where, `id должен быть «${id}», как в имени файла`);
    if (!Number.isInteger(data.version) || data.version < 1) fail(where, 'version должна быть целым числом от 1');
    if (!statuses.includes(data.status)) fail(where, `status должен быть одним из: ${statuses.join(', ')}`);
    if (!['validated', 'reviewed'].includes(data.status)) return;
    const receipt = data.review;
    const method = data.status === 'reviewed' ? 'human' : 'automated';
    try {
      if (receipt?.method !== method || receipt.file !== where || receipt.version !== data.version
        || receipt.digest !== evidenceDigest(folder, where, data) || !checks.every(check => receipt.checks?.[check] === true)
        || !Array.isArray(receipt.findings) || receipt.findings.length !== 0
        || (method === 'automated' && !text(receipt.reviewer_profile))) {
        fail(where, 'для публикации нужен актуальный протокол проверки без замечаний');
      }
    } catch (error) { fail(where, `не удалось сверить протокол (${error.message})`); }
  };
  const checkPart = (where, part, itemIds) => {
    const name = `${where} → ${part.id ?? part.label}`;
    if (!text(part.id) || !text(part.label)) fail(name, 'нужны id и label');
    if (part.audio && !recordings[part.audio]) fail(name, `нет записи ${part.audio} в audio/media.json`);
    if (part.audio && !existsSync(join(folder, 'audio', part.audio.replace(/\.m4a$/, '.txt')))) fail(name, `нет расшифровки записи ${part.audio}`);
    if (!Array.isArray(part.items) || part.items.length === 0) { fail(name, 'нужен хотя бы один вопрос'); return; }
    const gaps = [...(part.passage ?? '').matchAll(/\{\{(\d+)\}\}/g)].map(match => Number(match[1]));
    if (gaps.length && gaps.join() !== part.items.map((_, index) => index + 1).join())
      fail(name, 'пропуски {{1}}, {{2}}… должны идти по порядку и совпадать с числом вопросов');
    for (const item of part.items) {
      const label = `${name} → ${item.id}`;
      if (!text(item.id) || itemIds.has(item.id)) fail(label, 'id вопроса должен быть непустым и уникальным');
      itemIds.add(item.id);
      if (!text(item.prompt)) fail(label, 'нужен prompt');
      if (!Array.isArray(item.options) || item.options.length < 2 || !item.options.every(text)
        || new Set(item.options.map(option => option.trim())).size !== item.options.length) { fail(label, 'нужны хотя бы два разных непустых варианта'); continue; }
      if (!Number.isInteger(item.answer) || !item.options[item.answer]) fail(label, 'answer должен быть номером варианта, считая с 0');
      if (!text(item.explanation)) fail(label, 'нужно пояснение');
      else if (/^(правильный вариант|richtige antwort)/i.test(item.explanation)) fail(label, 'пояснение должно объяснять ответ, а не повторять его');
    }
    const keys = part.items.map(item => item.answer);
    const step = keys[1] - keys[0];
    if (keys.length >= 5 && part.items[0].options.length > 2 && keys.every((key, index) => index === 0 || key - keys[index - 1] === step))
      fail(name, 'ответы идут по предсказуемому порядку, перемешайте варианты');
    if (keys.length >= 5 && part.items[0].options.length === 2 && keys.every((key, index) => index === 0 || key !== keys[index - 1]))
      fail(name, 'ответы строго чередуются, измените утверждения');
  };

  const checkTopics = (where, data) => {
    if (!Array.isArray(data.topics) || !data.topics.every(topic => topics.has(topic))) fail(where, 'topics должен быть списком тем из exam.json');
  };

  const letters = new Set();
  for (const file of list('writing')) {
    const where = `writing/${file}`;
    const task = read(where);
    if (!task) continue;
    checkHeader(where, task, file.replace(/\.json$/, ''));
    checkTopics(where, task);
    if (task.status !== 'retired') letters.add(task.id);
    if (!text(task.prompt)) fail(where, 'нужен prompt');
    if (!['formal', 'informal'].includes(task.register)) fail(where, 'register должен быть formal или informal');
    if (!Array.isArray(task.points) || task.points.length < 2 || !task.points.every(text)) fail(where, 'нужны минимум два пункта points');
  }
  if (letters.size < 2) fail('writing', 'для цикла писем нужны минимум две темы');

  const drilled = new Set();
  for (const file of list('drills')) {
    const where = `drills/${file}`;
    const drill = read(where);
    if (!drill) continue;
    checkHeader(where, drill, file.replace(/\.json$/, ''));
    if (!text(drill.label)) fail(where, 'нужен label');
    if (!skills.has(drill.skill)) fail(where, `навык «${drill.skill}» не описан в exam.json`);
    drilled.add(drill.skill);
    const ids = new Set();
    for (const part of drill.parts ?? []) checkPart(where, part, ids);
  }
  for (const skill of skills) if (!drilled.has(skill)) fail('drills', `для навыка «${skill}» нет упражнения`);

  const types = new Map((exam.parts ?? []).map(type => [type.id, type]));
  const stock = new Set();
  for (const name of list('tasks')) if (!types.has(name)) fail(`tasks/${name}`, 'такого типа нет в parts файла exam.json');
  for (const type of types.values()) for (const file of list(`tasks/${type.id}`)) {
    const where = `tasks/${type.id}/${file}`;
    const task = read(where);
    if (!task) continue;
    checkHeader(where, task, file.replace(/\.json$/, ''));
    checkTopics(where, task);
    if (task.status !== 'retired') stock.add(type.id);
    const ready = expand(type, task);
    checkPart(where, ready, new Set());
    if (ready.items.length !== type.items) fail(where, `нужно вопросов: ${type.items}, сейчас ${ready.items.length}`);
    if (ready.items.some(item => item.options?.length !== type.options)) fail(where, `у каждого вопроса нужно вариантов: ${type.options}`);
    // В заданиях с общим списком каждый вариант подходит один раз, кроме «Keine Anzeige».
    const used = task.options?.length > 2 ? ready.items.map(item => task.options[item.answer]).filter(option => !/^Keine /.test(option)) : [];
    if (new Set(used).size !== used.length) fail(where, 'вариант из общего списка подходит к двум вопросам');
    const listening = type.listening;
    if (!listening) continue;
    if (!task.audio) { fail(where, 'для Hören нужна запись audio'); continue; }
    const speakers = (recordings[task.audio]?.speakers ?? []).filter(speaker => !listening.human || speaker.kind === 'human');
    if (new Set(speakers.map(speaker => speaker.name)).size < listening.speakers)
      fail(where, listening.human ? `нужны живые голоса, минимум разных: ${listening.speakers}` : `нужно разных голосов: ${listening.speakers}`);
  }
  const mock = (exam.mock ?? []).flatMap(block => {
    if (!text(block.label) || !Number.isInteger(block.minutes) || block.minutes < 1) fail('exam.json', 'у блока пробника нужны label и minutes');
    if (!block.writing && !block.parts?.length) fail('exam.json', `блок пробника «${block.label}» пустой`);
    return block.parts ?? [];
  });
  if (!mock.length) fail('exam.json', 'нужна схема пробника mock');
  if (new Set(mock).size !== mock.length) fail('exam.json', 'часть повторяется в mock');
  for (const part of new Set([...mock, ...(exam.sections ?? []).flatMap(section => section.parts)])) {
    if (!types.has(part)) fail('exam.json', `часть «${part}» не описана в parts`);
    else if (!stock.has(part)) fail(`tasks/${part}`, `нет ни одного задания для «${types.get(part).label}»`);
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
  console.log(problems.length ? `Найдено проблем: ${problems.length}` : 'Структура контента и протоколы проверены.');
  process.exitCode = problems.length ? 1 : 0;
}

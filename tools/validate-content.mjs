// Checks every exam in content/ and prints one line per problem. Usage: node tools/validate-content.mjs [folder]
import { existsSync, readdirSync, readFileSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { checks, evidenceDigest } from './content-review.mjs';

const text = value => typeof value === 'string' && value.trim() !== '';
const statuses = ['draft', 'validated', 'reviewed', 'retired'];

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
  if (exam.sound_check && !existsSync(join(folder, 'audio', exam.sound_check))) fail('exam.json', `нет файла audio/${exam.sound_check}`);

  const checkHeader = (where, data, id) => {
    if (data.id !== id) fail(where, `id должен быть «${id}», как в имени файла`);
    if (!Number.isInteger(data.version) || data.version < 1) fail(where, 'version должна быть целым числом от 1');
    if (!statuses.includes(data.status)) fail(where, `status должен быть одним из: ${statuses.join(', ')}`);
    if (!['validated', 'reviewed'].includes(data.status)) return;
    const receipt = data.review;
    const method = data.status === 'reviewed' ? 'human' : 'automated';
    try {
      if (receipt?.method !== method || receipt.file !== where || receipt.version !== data.version
        || receipt.digest !== evidenceDigest(folder, data) || !checks.every(check => receipt.checks?.[check] === true)
        || !Array.isArray(receipt.findings) || receipt.findings.length !== 0
        || (method === 'automated' && !text(receipt.reviewer_profile))) {
        fail(where, 'для публикации нужен актуальный протокол проверки без замечаний');
      }
    } catch (error) { fail(where, `не удалось сверить протокол (${error.message})`); }
  };
  const checkPart = (where, part, itemIds) => {
    const name = `${where} → ${part.id ?? part.label}`;
    if (!text(part.id) || !text(part.label)) fail(name, 'нужны id и label');
    if (part.audio && !existsSync(join(folder, 'audio', part.audio))) fail(name, `нет файла audio/${part.audio}`);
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

  const tasks = new Set();
  for (const file of list('writing')) {
    const where = `writing/${file}`;
    const task = read(where);
    if (!task) continue;
    checkHeader(where, task, file.replace(/\.json$/, ''));
    tasks.add(task.id);
    if (!text(task.prompt)) fail(where, 'нужен prompt');
    if (!['formal', 'informal'].includes(task.register)) fail(where, 'register должен быть formal или informal');
    if (!Array.isArray(task.points) || task.points.length < 2 || !task.points.every(text)) fail(where, 'нужны минимум два пункта points');
  }
  if (tasks.size < 2) fail('writing', 'для цикла писем нужны минимум две темы');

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

  const sets = list('sets');
  const known = new Map((exam.sections ?? []).map(section => [section.id, false]));
  let mocks = 0;
  const practised = new Set(sets.map(file => read(`sets/${file}`)).filter(set => set?.practice_only && set.status !== 'retired')
    .flatMap(set => (set.blocks ?? []).flatMap(block => block.parts ?? []).map(part => part.id)));
  if (sets.length === 0) fail('sets', 'нужен хотя бы один комплект');
  for (const file of sets) {
    const where = `sets/${file}`;
    const set = read(where);
    if (!set) continue;
    checkHeader(where, set, file.replace(/\.json$/, ''));
    const ids = new Set();
    const parts = new Set();
    for (const block of set.blocks ?? []) {
      if (!text(block.label) || !Number.isInteger(block.minutes) || block.minutes < 1) fail(where, 'у блока нужны label и minutes');
      if (block.writing && !tasks.has(block.writing)) fail(where, `нет темы письма «${block.writing}»`);
      if (!block.writing && !block.parts?.length) fail(where, `блок «${block.label}» пустой`);
      for (const part of block.parts ?? []) {
        if (parts.has(part.id)) fail(where, `часть «${part.id}» повторяется`);
        parts.add(part.id);
        checkPart(where, part, ids);
      }
    }
    if (set.practice_only !== undefined && typeof set.practice_only !== 'boolean') fail(where, 'practice_only должен быть true или false');
    if (set.status === 'retired') continue;
    const covered = (exam.sections ?? []).filter(section => section.parts.every(part => parts.has(part)));
    for (const section of covered) known.set(section.id, true);
    if (!set.practice_only) {
      mocks++;
      // Раздел только для тренировки в пробник не входит, все остальные нужны целиком.
      for (const section of exam.sections ?? []) if (section.parts.some(part => parts.has(part)) || !section.parts.every(part => practised.has(part)))
        for (const part of section.parts) if (!parts.has(part)) fail(where, `нет части «${part}» для раздела «${section.label}»`);
    } else if (!covered.length) fail(where, 'комплект для тренировки не подходит ни к одному разделу из exam.json');
  }
  if (sets.length && !mocks) fail('sets', 'нужен хотя бы один комплект пробника');
  for (const section of exam.sections ?? []) if (!known.get(section.id))
    fail('sets', `нет комплекта со всеми частями раздела «${section.label}»: ${section.parts.join(', ')}`);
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

import { readdirSync, readFileSync } from 'node:fs';
import { basename, dirname, join } from 'node:path';
import type { Common, Copy, Exam, Exercise, Language, Practice, Sample, Section } from './src/site';

// The pages show the exam and the tasks from the shared content folder, so they cannot drift away from the app.
const root = process.env.USTAMI_ROOT ?? join(import.meta.dirname, '../..');
const folder = join(root, 'content/telc-b1');
const read = (path: string) => JSON.parse(readFileSync(path, 'utf8'));
const definition = read(join(folder, 'exam.json'));
const recordings = read(join(folder, 'audio/media.json')).files;
const media = process.env.USTAMI_MEDIA ?? 'https://api.ustami.org';
export const mediaOrigin = new URL(media).origin;

const {max_points: points, writing_max_points: writing, pass_percent: percent} = definition.written;
const parts = definition.mock.flatMap((block: {parts?: string[]}) => block.parts ?? []).map((id: string) => {
  const {label, items} = definition.parts.find((part: {id: string}) => part.id === id);
  return {id, label, items, points: points[id], section: id.replace(/-\d$/, '')};
});
const total = parts.reduce((sum: number, part: {points: number}) => sum + part.points, writing);
const exam: Exam = {parts, total, writing, pass: total * percent / 100, minutes: {reading: definition.mock[0].minutes, hoeren: definition.mock[1].minutes, schreiben: definition.mock[2].minutes}};

export const common = async (language: Language): Promise<Common> => ({copy: read(join(import.meta.dirname, `src/locales/${language}.json`)) as Copy, exam});

const chosen: Record<Section, {file: string; items?: number}> = {
  lesen: {file: 'tasks/lesen-2/nachtzug', items: 3},
  sprachbausteine: {file: 'tasks/sprachbausteine-1/neue-stelle'},
  hoeren: {file: 'tasks/hoeren-1/reisen'},
  schreiben: {file: 'writing/gartenfest'},
};
// The rule of the public API: a draft or a retired task is not shown. Then, or when the file is gone, another task of the same type takes its place.
const published = (file: string) => ['validated', 'reviewed'].includes(read(join(folder, `${file}.json`)).status);
for (const choice of Object.values(chosen)) {
  const type = dirname(choice.file);
  const files = readdirSync(join(folder, type)).filter(name => name.endsWith('.json')).sort().map(name => `${type}/${basename(name, '.json')}`);
  const file = [...files.filter(name => name === choice.file), ...files].find(published);
  if (!file) throw new Error(`No published task in ${type}`);
  choice.file = file;
}
export const sample = async (language: Language, section: Section): Promise<Sample> => {
  const {file, items: count} = chosen[section];
  const task = read(join(folder, `${file}.json`));
  const translated = language === 'en' ? undefined : read(join(folder, `locales/${language}.json`)).explanations[file];
  const texts = translated?.version === task.version ? translated.texts : undefined;
  return {
    passage: task.passage ?? null, prompt: task.prompt ?? null, points: task.points ?? [], credit: task.credit ?? null,
    audio: task.audio ? new URL(`/api/audio/${recordings[task.audio].sha256}.m4a`, media).href : null,
    items: (task.items ?? []).slice(0, count).map((item: {prompt?: string; options?: string[]; answer: number; explanation: string}, index: number) => ({
      prompt: item.prompt ?? null, options: item.options ?? task.options, answer: item.answer, explanation: texts?.[index] ?? item.explanation,
    })),
  };
};

// Short practice: the first sentence with a choice stands for its skill and level, unless `shown` names one that leaves no doubt without the app. Files that are not published are left out, as in the public API.
const shown = ['connectors-a1-5', 'connectors-b1-5'];
type Sentence = {id: string; rule: string; text: string; wrong?: string[]; formats: string[]; context?: string; hint?: string; note?: string};
const rules = read(join(folder, 'exercises/rules.json'));
const bank = definition.skills.flatMap(({id: skill}: {id: string}) => readdirSync(join(folder, 'exercises', skill)).filter(name => name.endsWith('.json')).sort()
  .map(name => read(join(folder, 'exercises', skill, name))).filter((set: {status: string}) => ['validated', 'reviewed'].includes(set.status))
  .map(({level, items}: {level: string; items: Sentence[]}) => ({skill, level, items}))) as {skill: string; level: string; items: Sentence[]}[];
const levels = [...new Set(bank.map(set => set.level))].sort();
const amount = bank.reduce((sum, set) => sum + set.items.reduce((formats, item) => formats + item.formats.length, 0), 0);
export const practice = async (language: Language): Promise<Practice> => {
  const translated = language === 'en' ? undefined : read(join(folder, `locales/${language}.json`));
  const exercise = ({skill, items}: typeof bank[number]): Exercise[] => items.filter(item => item.formats.includes('choice')).sort((a, b) => +shown.includes(b.id) - +shown.includes(a.id)).slice(0, 1).map(item => {
    const text = item.text.replaceAll(' | ', ' '), right = text.match(/\{(.+)\}/)![1];
    const options = [right, ...item.wrong!].sort((a, b) => a.localeCompare(b, 'de'));
    return {skill, prompt: text.replace(`{${right}}`, '…').replace(/…\.$/, '…'), solution: text.replace(/[{}]/g, ''), context: item.context ?? null, hint: item.hint ?? null,
      options, answer: options.indexOf(right), explanation: translated?.rules[item.rule] ?? rules[item.rule], note: item.note ?? null};
  });
  return {amount, skills: definition.skills.map(({id, label}: {id: string; label: string}) => ({id, label: translated?.skills[id] ?? label})),
    levels: levels.map(level => ({level, exercises: bank.filter(set => set.level === level).flatMap(exercise)}))};
};
export const privacy = async () => ({markdown: readFileSync(join(root, 'PRIVACY.md'), 'utf8')});

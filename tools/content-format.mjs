// Shared task assembly for the validator and the review sheet. The server follows the same rules in Content.kt.
import { existsSync, readdirSync } from 'node:fs';
import { join } from 'node:path';

const json = folder => existsSync(folder) ? readdirSync(folder).filter(name => name.endsWith('.json')).sort() : [];

/** Paths of all tasks, letters, drills and exercise sets of an exam. */
export function contentFiles(folder) {
  const root = join(folder, 'tasks');
  const types = existsSync(root) ? readdirSync(root).filter(name => !name.startsWith('.')).sort() : [];
  const bank = join(folder, 'exercises');
  const skills = existsSync(bank) ? readdirSync(bank, {withFileTypes: true}).filter(entry => entry.isDirectory()).map(entry => entry.name).sort() : [];
  return [...types.map(type => `tasks/${type}`), 'writing', 'drills', ...skills.map(skill => `exercises/${skill}`)].flatMap(kind => json(join(folder, kind)).map(name => `${kind}/${name}`));
}

const gap = /\{(.+?)\}/g;
/** The sentence of an exercise without its markup. */
export const sentence = text => text.replace(gap, '$1').replace(/\s*\|+\s*/g, ' ').trim();
export const answerOf = text => /\{(.+?)\}/.exec(text)?.[1];
/** Two answers count as the same when only case, punctuation, spaces or the spelling of umlauts differ. The server and the apps use the same rules. */
export const normalize = text => text.normalize('NFC').toLowerCase().replaceAll('ß', 'ss').replaceAll('ä', 'ae').replaceAll('ö', 'oe').replaceAll('ü', 'ue')
  .replace(/[^\p{L}\p{N}\s-]/gu, ' ').trim().replace(/\s+/g, ' ');
/** The parts the learner puts in order. The first part of the text is given, and so is everything after `||` or the last comma. */
export const chunks = text => text.split('||')[0].split('|').slice(1).map(part => sentence(part));

/** Adds what all tasks of a type share: the label, the instruction, numbers and common options. */
export function part(type, task) {
  const gaps = /\{\{\d+\}\}/.test(task.passage ?? '');
  return {
    id: type.id, label: type.label, passage: task.passage, audio: task.audio,
    instruction: [task.instruction ?? type.instruction, task.credit].filter(Boolean).join('\n\n'),
    items: (task.items ?? []).map((item, index) => ({
      ...item, id: `${type.id}-${index + 1}`, options: item.options ?? task.options,
      prompt: type.first_number ? `${type.first_number + index}. ${item.prompt ?? ''}` : item.prompt ?? (gaps ? `Lücke ${index + 1}` : undefined),
    })),
  };
}

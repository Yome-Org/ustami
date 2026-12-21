// Shared task assembly for the validator and the review sheet. The server follows the same rules in Content.kt.
import { existsSync, readdirSync } from 'node:fs';
import { join } from 'node:path';

const json = folder => existsSync(folder) ? readdirSync(folder).filter(name => name.endsWith('.json')).sort() : [];

/** Paths of all tasks, letters and drills of an exam. */
export function contentFiles(folder) {
  const root = join(folder, 'tasks');
  const types = existsSync(root) ? readdirSync(root).filter(name => !name.startsWith('.')).sort() : [];
  return [...types.map(type => `tasks/${type}`), 'writing', 'drills'].flatMap(kind => json(join(folder, kind)).map(name => `${kind}/${name}`));
}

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

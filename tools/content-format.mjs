// Общая сборка заданий для проверки и листа вычитки. Сервер собирает их по тем же правилам в Content.kt.
import { existsSync, readdirSync } from 'node:fs';
import { join } from 'node:path';

const json = folder => existsSync(folder) ? readdirSync(folder).filter(name => name.endsWith('.json')).sort() : [];

/** Пути всех заданий, писем и упражнений экзамена. */
export function contentFiles(folder) {
  const root = join(folder, 'tasks');
  const types = existsSync(root) ? readdirSync(root).filter(name => !name.startsWith('.')).sort() : [];
  return [...types.map(type => `tasks/${type}`), 'writing', 'drills'].flatMap(kind => json(join(folder, kind)).map(name => `${kind}/${name}`));
}

/** Дополняет задание тем, что одинаково для всего типа: названием, инструкцией, номерами и общими вариантами. */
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

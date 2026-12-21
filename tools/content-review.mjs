import { createHash } from 'node:crypto';
import { readFileSync, realpathSync, writeFileSync, readdirSync } from 'node:fs';
import { basename, join, relative, isAbsolute, resolve } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

export const checks = ['key_and_alternatives', 'language_and_register', 'level_and_format', 'explanation_and_audio'];
const digest = value => createHash('sha256').update(value).digest('hex');

function asset(folder, name) {
  const root = realpathSync(folder);
  const target = realpathSync(join(root, name));
  const path = relative(root, target);
  if (!path || path === '..' || path.startsWith('../') || isAbsolute(path)) throw new Error('Review asset must be inside the exam folder');
  return readFileSync(target);
}

function childName(value) {
  if (!/^[a-z0-9][a-z0-9._-]*$/i.test(value) || basename(value) !== value) throw new Error('Invalid review asset name');
  return value;
}

function parts(entry) {
  return entry.blocks?.flatMap(block => block.parts ?? []) ?? entry.parts ?? [];
}

export function evidenceDigest(folder, entry) {
  const {status, review, ...content} = entry;
  const references = [];
  for (const block of entry.blocks ?? []) {
    if (block.writing) {
      const file = 'writing/' + childName(block.writing) + '.json';
      const {status, review, ...letter} = JSON.parse(asset(folder, file));
      references.push([file, digest(JSON.stringify(letter))]);
    }
  }
  for (const part of parts(entry)) {
    if (!part.audio) continue;
    const file = 'audio/' + childName(part.audio);
    references.push([file, digest(asset(folder, file))]);
    const transcript = file.replace(/\.m4a$/, '.txt');
    references.push([transcript, digest(asset(folder, transcript))]);
  }
  return digest(JSON.stringify({content, references}));
}

const escape = value => String(value ?? '').replace(/[&<>"']/g, char => ({
  '&':'&amp;', '<':'&lt;', '>':'&gt;', '"':'&quot;', "'":'&#39;',
})[char]);

function letter(entry) {
  return `<p>${escape(entry.prompt)}</p><ul>${entry.points.map(point => `<li>${escape(point)}</li>`).join('')}</ul><small>Регистр: ${escape(entry.register)}</small>`;
}

function section(folder, part) {
  let audio = '';
  if (part.audio) {
    const file = 'audio/' + childName(part.audio);
    audio = `<audio controls preload="none" src="data:audio/mp4;base64,${asset(folder, file).toString('base64')}"></audio>
      <details><summary>Посмотреть расшифровку</summary><p>${escape(asset(folder, file.replace(/\.m4a$/, '.txt')).toString())}</p></details>`;
  }
  return `<h3>${escape(part.label)}</h3><p>${escape(part.instruction)}</p><p>${escape(part.passage)}</p>${audio}
    ${part.items.map(item => `<div class="question"><strong>${escape(item.prompt)}</strong><ol type="A">${item.options.map(text => `<li>${escape(text)}</li>`).join('')}</ol>
    <details><summary>Ключ и пояснение · ${escape(item.id)}</summary><b>${escape(item.options[item.answer])}</b><p>${escape(item.explanation)}</p></details></div>`).join('')}`;
}

export function reviewPage(folder) {
  const entries = ['sets', 'writing', 'drills'].flatMap(kind => readdirSync(join(folder, kind))
    .filter(name => name.endsWith('.json')).sort().map(name => ({
      name: kind + '/' + name, entry: JSON.parse(asset(folder, kind + '/' + childName(name))),
    })));
  const cards = entries.map(({name, entry}, index) => {
    const blocks = entry.blocks?.map(block => `<h3>${escape(block.label)} · ${block.minutes} мин</h3>${block.writing
      ? letter(JSON.parse(asset(folder, 'writing/' + childName(block.writing) + '.json')))
      : (block.parts ?? []).map(part => section(folder, part)).join('')}`).join('');
    const content = blocks ?? (entry.points ? letter(entry) : parts(entry).map(part => section(folder, part)).join(''));
    return `<article id="task-${index}" data-name="${escape(name)}" data-version="${entry.version}" data-digest="${evidenceDigest(folder, entry)}">
      <h2>${escape(entry.title ?? entry.label ?? entry.id)}</h2>
      <small>${escape(name)} · v${entry.version} · ${escape(entry.status)}</small>${content}
      <fieldset><legend>Лист проверки</legend>
        ${checks.map((id, i) => `<label><input type="checkbox" value="${id}"> ${['Ключ и однозначность ответов', 'Естественность языка и уместность регистра', 'Уровень и формат задания', 'Пояснения, сценарий и звук (если применимо)'][i]}</label>`).join('')}
        <label>Замечания<textarea rows="2" placeholder="Укажи ID задания и конкретную проблему"></textarea></label>
        <button type="button">Скачать протокол</button>
      </fieldset></article>`;
  }).join('');
  return `<!doctype html><html lang="ru"><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>Ustami · Проверка заданий</title><style>
:root{color:#172d27;background:#f2f5ee;font:16px/1.55 system-ui,sans-serif}
body{max-width:920px;margin:auto;padding:28px}h1{margin-top:0;font:700 2.8rem Georgia,serif;color:#0c5844}
article,nav{background:#fff;border:1px solid #d5e0d7;border-radius:14px;padding:24px;margin:20px 0}
a,summary{color:#0a6148}summary{cursor:pointer}p{white-space:pre-wrap}small{color:#4d6257}
.question{border-bottom:1px solid #d5e0d7;padding:12px 0}fieldset{margin-top:24px;border:1px solid #d5e0d7}
label{display:block;margin:10px 0}textarea{display:block;width:min(100%,550px)}button{color:white;background:#0b6049;border:0;border-radius:8px;padding:10px 16px;font:inherit}
</style><main><h1>Проверка заданий Ustami</h1>
<p>Пройди задание, затем открой ключ. Отметь выполненные проверки. При замечаниях скачай протокол и приложи его к PR.</p>
<nav aria-label="Задания"><ul>${entries.map(({name},index) => `<li><a href="#task-${index}">${escape(name)}</a></li>`).join('')}</ul></nav>
${cards}</main><script>
document.querySelectorAll('article button').forEach(button => button.addEventListener('click', () => {
  const card = button.closest('article');
  const review = {
    file: card.dataset.name,
    version: Number(card.dataset.version),
    digest: card.dataset.digest,
    method: 'human',
    checks: Object.fromEntries([...card.querySelectorAll('input[type=checkbox]')].map(input => [input.value, input.checked])),
    findings: card.querySelector('textarea').value.trim().split(/\\n+/).filter(Boolean),
  };
  const path = URL.createObjectURL(new Blob([JSON.stringify(review, null, 2) + '\\n'], {type:'application/json'}));
  const link = document.createElement('a');
  link.href = path;
  link.download = card.dataset.name.replace(/[/.]/g, '-') + '.review.json';
  link.click();
  setTimeout(() => URL.revokeObjectURL(path), 1000);
}));
</script></html>`;
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const folder = resolve(process.argv[2] ?? fileURLToPath(new URL('../content/telc-b1', import.meta.url)));
  const out = process.argv[3] ?? 'ustami-content-review.html';
  writeFileSync(out, reviewPage(folder));
  console.log(`Review report: ${out}`);
}

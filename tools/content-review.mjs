import { createHash } from 'node:crypto';
import { readFileSync, realpathSync, writeFileSync } from 'node:fs';
import { basename, join, relative, isAbsolute, resolve } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { answerOf, contentFiles, part, sentence } from './content-format.mjs';
import { readManifest } from './media.mjs';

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

/** The folder defines the task type: tasks/lesen-1/… */
function typeOf(folder, file) {
  const id = file.match(/^tasks\/([^/]+)\//)?.[1];
  return id && JSON.parse(asset(folder, 'exam.json')).parts.find(type => type.id === id);
}

/** A recording counts by its hash in the manifest, so a receipt can be verified without downloaded files. */
export function evidenceDigest(folder, file, entry) {
  const {status, review, ...content} = entry;
  const type = typeOf(folder, file);
  const references = type ? [['exam.json', digest(JSON.stringify(type))]] : [];
  for (const name of [entry.audio, ...(entry.parts ?? []).map(part => part.audio)].filter(Boolean)) {
    const recording = readManifest(join(folder, 'audio')).files[childName(name)];
    if (!recording) throw new Error(`${name} is not in audio/media.json`);
    references.push(['audio/' + name, digest(JSON.stringify(recording))]);
    const transcript = 'audio/' + name.replace(/\.m4a$/, '.txt');
    references.push([transcript, digest(asset(folder, transcript))]);
  }
  if (file.startsWith('exercises/')) {
    const rules = JSON.parse(asset(folder, 'exercises/rules.json'));
    references.push(['exercises/rules.json', digest(JSON.stringify([...new Set(entry.items.map(item => item.rule))].sort().map(rule => [rule, rules[rule]])))]);
  }
  return digest(JSON.stringify({content, references}));
}

const escape = value => String(value ?? '').replace(/[&<>"']/g, char => ({
  '&':'&amp;', '<':'&lt;', '>':'&gt;', '"':'&quot;', "'":'&#39;',
})[char]);

function letter(entry) {
  return `<p>${escape(entry.prompt)}</p><ul>${entry.points.map(point => `<li>${escape(point)}</li>`).join('')}</ul><small>Register: ${escape(entry.register)}</small>`;
}

function exercises(folder, entry) {
  const rules = JSON.parse(asset(folder, 'exercises/rules.json'));
  return entry.items.map(item => {
    const answer = answerOf(item.text);
    const task = answer ? item.text.replace(`{${answer}}`, '…') : item.text;
    return `<div class="question"><small>${escape(item.id)} · ${escape(item.formats.join(', '))}</small><p>${escape([item.context, task].filter(Boolean).join('\n'))}</p>
    <p>${escape([answer, ...(item.wrong ?? [])].filter(Boolean).sort().join(' / '))}${item.hint ? ` (${escape(item.hint)})` : ''}</p>
    <details><summary>Key and explanation</summary><b>${escape(sentence(item.text))}</b><p>${escape([item.accept?.length && `Also accepted: ${item.accept.join(', ')}`,
      item.orders?.length && `Other orders: ${item.orders.join(', ')}`, item.note, rules[item.rule]].filter(Boolean).join('\n'))}</p></details></div>`;
  }).join('');
}

function section(folder, part) {
  let audio = '';
  if (part.audio) {
    const file = 'audio/' + childName(part.audio);
    audio = `<audio controls preload="none" src="data:audio/mp4;base64,${asset(folder, file).toString('base64')}"></audio>
      <details><summary>Show the transcript</summary><p>${escape(asset(folder, file.replace(/\.m4a$/, '.txt')).toString())}</p></details>`;
  }
  return `<h3>${escape(part.label)}</h3><p>${escape(part.instruction)}</p><p>${escape(part.passage)}</p>${audio}
    ${part.items.map(item => `<div class="question"><strong>${escape(item.prompt)}</strong><ol type="A">${item.options.map(text => `<li>${escape(text)}</li>`).join('')}</ol>
    <details><summary>Key and explanation · ${escape(item.id)}</summary><b>${escape(item.options[item.answer])}</b><p>${escape(item.explanation)}</p></details></div>`).join('')}`;
}

/** The sheet embeds recordings, so a large pool is reviewed folder by folder: `tasks/hoeren-2`. */
export function reviewPage(folder, only = '') {
  const entries = contentFiles(folder).filter(name => name.startsWith(only))
    .map(name => ({name, entry: JSON.parse(asset(folder, name))}));
  const cards = entries.map(({name, entry}, index) => {
    const type = typeOf(folder, name);
    const content = entry.points ? letter(entry) : name.startsWith('exercises/') ? exercises(folder, entry) : (type ? [part(type, entry)] : entry.parts).map(one => section(folder, one)).join('');
    return `<article id="task-${index}" data-name="${escape(name)}" data-version="${entry.version}" data-digest="${evidenceDigest(folder, name, entry)}">
      <h2>${escape(type ? `${type.label} · ${entry.id}` : entry.level ? `${entry.skill} · ${entry.level}` : entry.label ?? entry.id)}</h2>
      <small>${escape(name)} · v${entry.version} · ${escape(entry.status)}</small>${content}
      <fieldset><legend>Review checklist</legend>
        ${checks.map((id, i) => `<label><input type="checkbox" value="${id}"> ${['Key and unambiguous answers', 'Natural language and fitting register', 'Task level and format', 'Explanations, transcript and sound (if any)'][i]}</label>`).join('')}
        <label>Findings<textarea rows="2" placeholder="Name the task ID and the exact problem"></textarea></label>
        <button type="button">Download the receipt</button>
      </fieldset></article>`;
  }).join('');
  return `<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>Ustami · Content review</title><style>
:root{color:#172d27;background:#f2f5ee;font:16px/1.55 system-ui,sans-serif}
body{max-width:920px;margin:auto;padding:28px}h1{margin-top:0;font:700 2.8rem Georgia,serif;color:#0c5844}
article,nav{background:#fff;border:1px solid #d5e0d7;border-radius:14px;padding:24px;margin:20px 0}
a,summary{color:#0a6148}summary{cursor:pointer}p{white-space:pre-wrap}small{color:#4d6257}
.question{border-bottom:1px solid #d5e0d7;padding:12px 0}fieldset{margin-top:24px;border:1px solid #d5e0d7}
label{display:block;margin:10px 0}textarea{display:block;width:min(100%,550px)}button{color:white;background:#0b6049;border:0;border-radius:8px;padding:10px 16px;font:inherit}
</style><main><h1>Ustami content review</h1>
<p>Do the task first, then open the key. Tick the checks you have made. If you have findings, download the receipt and attach it to the PR.</p>
<nav aria-label="Tasks"><ul>${entries.map(({name},index) => `<li><a href="#task-${index}">${escape(name)}</a></li>`).join('')}</ul></nav>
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
  writeFileSync(out, reviewPage(folder, process.argv[4]));
  console.log(`Review report: ${out}`);
}

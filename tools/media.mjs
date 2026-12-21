// Записи лежат в релизах GitHub под именем своего хеша, в Git хранится только опись audio/media.json.
// Usage: node tools/media.mjs fetch | check | add <файл.m4a …> | publish
import { createHash, randomUUID } from 'node:crypto';
import { execFile, execFileSync } from 'node:child_process';
import { copyFileSync, existsSync, mkdtempSync, readFileSync, readdirSync, renameSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { basename, dirname, join, resolve } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { promisify } from 'node:util';

// Все инструкции в дорожках Hören читает один голос (ADR 0022).
export const narrator = 'Piper Thorsten High';

export const sha256 = bytes => createHash('sha256').update(bytes).digest('hex');
const root = fileURLToPath(new URL('..', import.meta.url));
const run = (command, args) => execFileSync(command, args, {cwd: root, encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe']}).trim();

export function readManifest(audio) {
  const file = join(audio, 'media.json');
  return existsSync(file) ? JSON.parse(readFileSync(file, 'utf8')) : {files: {}};
}

export function manifests(content) {
  return readdirSync(content, {withFileTypes: true}).filter(entry => entry.isDirectory())
    .map(entry => join(content, entry.name, 'audio')).filter(audio => existsSync(join(audio, 'media.json')));
}

/** Файлы, которых нет на диске или чьё содержимое не совпадает с описью. */
export function missing(content) {
  return manifests(content).flatMap(audio => Object.entries(readManifest(audio).files).map(([name, entry]) => {
    if (!/^[a-z0-9][a-z0-9-]*\.m4a$/.test(name) || !/^[a-f0-9]{64}$/.test(entry.sha256) || !/^media-\d+$/.test(entry.release)) throw new Error(`Некорректная запись в описи: ${name}`);
    return {path: join(audio, name), name, ...entry};
  })).filter(entry => !existsSync(entry.path) || sha256(readFileSync(entry.path)) !== entry.sha256);
}

/** Форк не копирует релизы, поэтому сначала берём адрес основного репозитория. */
function repository() {
  if (process.env.USTAMI_MEDIA_REPOSITORY ?? process.env.GITHUB_REPOSITORY) return process.env.USTAMI_MEDIA_REPOSITORY ?? process.env.GITHUB_REPOSITORY;
  for (const remote of ['upstream', 'origin']) {
    try {
      const match = run('git', ['remote', 'get-url', remote]).match(/github\.com[:/]([\w.-]+\/[\w.-]+?)(?:\.git)?$/);
      if (match) return match[1];
    } catch { /* нет такого remote */ }
  }
  throw new Error('Не найден репозиторий на GitHub. Задай USTAMI_MEDIA_REPOSITORY=владелец/название');
}

/** В закрытом репозитории ссылки на релиз отвечают 404, тогда файл берём через GitHub CLI с правами пользователя. */
async function download(base, entry) {
  const file = `${entry.sha256}.m4a`;
  const response = await fetch(`${base}/${entry.release}/${file}`, {signal: AbortSignal.timeout(120_000)});
  if (response.ok) return Buffer.from(await response.arrayBuffer());
  const repo = base.match(/^https:\/\/github\.com\/([\w.-]+\/[\w.-]+)\/releases\/download$/)?.[1];
  if (response.status !== 404 || !repo) throw new Error(`${entry.name}: HTTP ${response.status} из релиза ${entry.release}`);
  try {
    // Синхронный вызов остановил бы остальные загрузки, и файлы шли бы по одному.
    const {stdout} = await promisify(execFile)('gh', ['release', 'download', entry.release, '--repo', repo, '--pattern', file, '--output', '-'],
      {maxBuffer: 2 ** 28, encoding: 'buffer'});
    return stdout;
  } catch (error) { throw new Error(`${entry.name}: нет в релизе ${entry.release} (${String(error.stderr || error.message).trim()})`); }
}

export async function fetchAll(content, base = process.env.USTAMI_MEDIA_URL ?? `https://github.com/${repository()}/releases/download`) {
  const queue = missing(content);
  const total = queue.length;
  await Promise.all(Array.from({length: 8}, async () => {
    for (let entry; (entry = queue.shift());) {
      const body = await download(base, entry);
      if (sha256(body) !== entry.sha256) throw new Error(`${entry.name}: содержимое не совпадает с описью`);
      const draft = `${entry.path}.${randomUUID()}.part`;
      writeFileSync(draft, body);
      renameSync(draft, entry.path);
    }
  }));
  return total;
}

/** Авторство и лицензию опись берёт из рецепта монтажа, чтобы не переписывать их руками. */
function credits(file) {
  const recipe = file.replace(/\.m4a$/, '.cut.json');
  if (!existsSync(recipe)) return {};
  const {texts} = JSON.parse(readFileSync(recipe, 'utf8'));
  const unique = values => [...new Set(values)];
  return {speakers: unique(texts.flatMap(text => text.speakers)).map(name => ({name, kind: 'human'})),
    license: unique(texts.map(text => text.license)).join(' / '), source: unique(texts.map(text => text.page)).join(' · '), narrator};
}

function add(files) {
  for (const file of files.map(name => resolve(name))) {
    const audio = dirname(file);
    const manifest = readManifest(audio);
    const body = readFileSync(file);
    const known = manifest.files[basename(file)];
    manifest.files[basename(file)] = {release: known?.release ?? 'media-1', speakers: [], license: '', source: '', ...known, ...credits(file), sha256: sha256(body), bytes: body.length};
    manifest.files = Object.fromEntries(Object.entries(manifest.files).sort(([a], [b]) => a < b ? -1 : 1));
    writeFileSync(join(audio, 'media.json'), JSON.stringify(manifest, null, 2) + '\n');
  }
}

/** Дозагружает в релизы новые записи. Имя файла равно хешу, поэтому опубликованное не перезаписывается. */
function publish(content) {
  if (missing(content).length) throw new Error('Сначала добейся чистого `node tools/media.mjs check`');
  const repo = repository();
  const releases = new Map();
  for (const audio of manifests(content)) for (const [name, entry] of Object.entries(readManifest(audio).files))
    releases.set(entry.release, new Map(releases.get(entry.release)).set(`${entry.sha256}.m4a`, join(audio, name)));
  for (const [tag, files] of releases) {
    let published;
    try { published = new Set(JSON.parse(run('gh', ['release', 'view', tag, '--repo', repo, '--json', 'assets'])).assets.map(asset => asset.name)); }
    catch (error) {
      if (!/release not found/i.test(String(error.stderr))) throw error;
      run('gh', ['release', 'create', tag, '--repo', repo, '--latest=false', '--title', `Записи Hören · ${tag}`,
        '--notes', 'Файлы для content/*/audio. Авторы, источники и лицензии указаны в media.json каждого экзамена.']);
      published = new Set();
    }
    const fresh = [...files].filter(([name]) => !published.has(name));
    if (published.size + fresh.length > 1000) throw new Error(`В релизе ${tag} не хватит места, GitHub хранит до 1000 файлов. Укажи новым записям следующий релиз`);
    const temporary = mkdtempSync(join(tmpdir(), 'ustami-media-'));
    try {
      const copies = fresh.map(([name, path]) => { copyFileSync(path, join(temporary, name)); return join(temporary, name); });
      if (copies.length) run('gh', ['release', 'upload', tag, '--repo', repo, ...copies]);
      console.log(`${tag}: загружено ${copies.length}, уже было ${published.size}`);
    } finally { rmSync(temporary, {recursive: true, force: true}); }
  }
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const content = join(root, 'content');
  const [command, ...files] = process.argv.slice(2);
  try {
    if (command === 'fetch') console.log(`Загружено записей: ${await fetchAll(content)}`);
    else if (command === 'add' && files.length) add(files);
    else if (command === 'publish') publish(content);
    else if (command === 'check') {
      const lost = missing(content);
      for (const {name} of lost) console.error(`${name}: нет файла или другое содержимое`);
      if (lost.length) throw new Error('Загрузи записи командой `node tools/media.mjs fetch`');
      console.log('Все записи на месте.');
    } else throw new Error('Usage: node tools/media.mjs fetch | check | add <файл.m4a …> | publish');
  } catch (error) { console.error(error.message); process.exitCode = 1; }
}

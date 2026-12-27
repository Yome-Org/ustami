// Takes the screenshots of the Android app from a running emulator, see README.md.
// node android.mjs <folder> [languages] [scenes]
import { execFileSync } from 'node:child_process';
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { setTimeout as pause } from 'node:timers/promises';
import { join } from 'node:path';

const [out, languages = 'en,de,ru,uk', only] = process.argv.slice(2);
const run = (...args) => execFileSync(process.env.ADB ?? 'adb', args, {maxBuffer: 64 << 20, timeout: 30_000, stdio: ['ignore', 'pipe', 'ignore']});
// The script clears the data of the app, so it never touches a real phone, even when nothing else is connected.
const emulators = run('devices').toString().split('\n').slice(1).map(line => line.split('\t')).filter(([, state]) => state?.trim() === 'device').map(([serial]) => serial)
  .filter(serial => run('-s', serial, 'shell', 'getprop', 'ro.boot.qemu').toString().trim() === '1');
const wanted = process.env.ANDROID_SERIAL;
if (wanted ? !emulators.includes(wanted) : emulators.length !== 1)
  throw new Error(`${wanted ? `${wanted} is not a running emulator` : 'Start one emulator or name it in ANDROID_SERIAL'}. Running emulators: ${emulators.join(', ') || 'none'}`);
const adb = (...args) => run('-s', wanted || emulators[0], ...args);
const app = 'org.ustami.android';
const strings = language => Object.fromEntries([...readFileSync(new URL(`../../android/app/src/main/res/values${language === 'en' ? '' : `-${language}`}/strings.xml`, import.meta.url), 'utf8')
  .matchAll(/<string name="(\w+)">(.*?)<\/string>/gs)].map(match => [match[1], match[2].replace(/\\'/g, '\'')]));
const nodes = () => [...adb('exec-out', 'uiautomator', 'dump', '/dev/tty').toString().matchAll(/<node [^>]*>/g)].map(([node]) => {
  const value = name => node.match(new RegExp(` ${name}="([^"]*)"`))?.[1] ?? '';
  const [left, top, right, bottom] = value('bounds').match(/\d+/g).map(Number);
  return {text: value('text') || value('content-desc'), x: (left + right) / 2, y: (top + bottom) / 2};
});
const press = async ({x, y}) => { adb('shell', 'input', 'tap', String(Math.round(x)), String(Math.round(y))); await pause(900); };
const tap = async (label, scroll = 0) => {
  for (let round = 0; round < 6 + scroll; round++) {
    // The navigation bar covers the last lines of a list.
    const found = nodes().find(node => node.text === label && node.y < 2130);
    if (found) return press(found);
    if (round < scroll) adb('shell', 'input', 'swipe', '540', '1700', '540', '900', '300');
    await pause(500);
  }
  throw new Error(`"${label}" is not on the screen: ${nodes().map(node => node.text).filter(Boolean).join(' | ')}`);
};
const tab = async label => {
  const found = nodes().filter(node => node.text === label).sort((a, b) => b.y - a.y)[0];
  if (!found) throw new Error(`No tab ${label}`);
  return press(found);
};

mkdirSync(out, {recursive: true});
adb('shell', 'settings', 'put', 'global', 'sysui_demo_allowed', '1');
const demo = (...extra) => adb('shell', 'am', 'broadcast', '-a', 'com.android.systemui.demo', ...extra);
demo('-e', 'command', 'enter');
demo('-e', 'command', 'clock', '-e', 'hhmm', '0941');
demo('-e', 'command', 'battery', '-e', 'level', '100', '-e', 'plugged', 'false');
demo('-e', 'command', 'network', '-e', 'wifi', 'show', '-e', 'level', '4', '-e', 'mobile', 'hide');
demo('-e', 'command', 'notifications', '-e', 'visible', 'false');

for (const language of languages.split(',')) {
  const text = strings(language);
  const scenes = {
    home: async () => {},
    lesen: () => tap('Lesen', 2),
    schreiben: () => tap(text.write_letter, 2),
    progress: () => tab(text.tab_progress),
    feedback: async () => { await tab(text.tab_progress); await tap('Schreiben', 4); },
  };
  for (const [name, open] of Object.entries(scenes)) {
    if (only && !only.split(',').includes(name)) continue;
    adb('shell', 'pm', 'clear', app);
    adb('shell', 'cmd', 'locale', 'set-app-locales', app, '--locales', language);
    adb('shell', 'am', 'start', '-W', '-n', `${app}/.MainActivity`);
    await pause(2500);
    await tap(text.continue_as_guest);
    await pause(1200);
    await open();
    await pause(1200);
    writeFileSync(join(out, `android-${name}-${language}.png`), adb('exec-out', 'screencap', '-p'));
  }
}
demo('-e', 'command', 'exit');

// Turns the PNG screenshots of screens/ into the pictures of the website: node screens/images.mjs <folder with PNG>
import { mkdirSync, readdirSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import sharp from 'sharp';

const [from] = process.argv.slice(2);
const to = fileURLToPath(new URL('../src/screens', import.meta.url));
const widths = {iphone: 660, android: 600, ipad: 1600};
mkdirSync(to, {recursive: true});
let bytes = 0;
const files = readdirSync(from).filter(name => /^(iphone|android|ipad)-.+\.png$/.test(name));
for (const name of files) {
  const device = name.split('-')[0];
  let image = sharp(join(from, name));
  // The simulator saves a tablet held sideways in portrait.
  const {width, height} = await image.metadata();
  if (device === 'ipad' && height > width) image = image.rotate(270);
  // Resizing after a turn needs a second pass, otherwise the width is measured before the turn.
  const upright = device === 'ipad' ? await image.png({compressionLevel: 1}).toBuffer() : await image.toBuffer();
  const small = await sharp(upright).resize({width: widths[device]}).removeAlpha().png({compressionLevel: 1}).toBuffer();
  for (const [format, options] of [['avif', {quality: 58, effort: 4, chromaSubsampling: '4:4:4'}], ['webp', {quality: 82, effort: 5}]]) {
    bytes += (await sharp(small).toFormat(format, options).toFile(join(to, name.replace('.png', `.${format}`)))).size;
  }
}
console.log(`${files.length} screens, ${Math.round(bytes / 1024)} KB`);

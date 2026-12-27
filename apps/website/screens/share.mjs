// Renders public/share-<language>.jpg from the running site and the icons from the app: npm run dev, then node screens/share.mjs
import { fileURLToPath } from 'node:url';
import { chromium } from '@playwright/test';
import sharp from 'sharp';

const root = fileURLToPath(new URL('..', import.meta.url));
const site = process.env.WEBSITE ?? 'http://127.0.0.1:8093';
const icon = `${root}../ios/Ustami/Assets.xcassets/AppIcon.appiconset/AppIcon.png`;
for (const size of [180, 512]) await sharp(icon).resize(size).png({palette: true, quality: 90}).toFile(`${root}public/icon-${size}.png`);

const browser = await chromium.launch({channel: 'chrome', args: ['--use-angle=metal', '--enable-gpu']});
await Promise.all(['en', 'de', 'ru', 'uk'].map(async language => {
  const page = await browser.newPage({viewport: {width: 1200, height: 630}});
  await page.goto(`${site}/${language === 'en' ? '' : language}`);
  // The first screen without the parts that nobody can read or press in a small picture.
  await page.addStyleTag({content: `.links, .menu, .words .lead, .words .stores, .words .quiet { display: none !important }
    .hero { min-height: 630px !important; height: 630px; --unit: 145px !important } .hero .stage { left: 75% !important; bottom: 218px !important }
    .words h1 { font-size: ${language === 'en' || language === 'de' ? 72 : 62}px; max-width: 560px !important }
    .top, .wrap { padding-inline: 56px !important } .top .brand { font-size: 1.7rem }`});
  await page.waitForTimeout(3500);
  await sharp(await page.screenshot()).jpeg({quality: 86, mozjpeg: true}).toFile(`${root}public/share-${language}.jpg`);
}));
await browser.close();

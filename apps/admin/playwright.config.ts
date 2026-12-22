import { defineConfig } from '@playwright/test';

export default defineConfig({
  testDir: './visual',
  workers: 1,
  timeout: 15_000,
  // References are recorded on Linux in the Playwright image that CI uses, see README.md.
  expect: { toHaveScreenshot: { maxDiffPixelRatio: 0.01 } },
  use: {
    baseURL: 'http://127.0.0.1:18912',
    viewport: { width: 1280, height: 980 },
    locale: 'en-US',
    timezoneId: 'UTC',
    colorScheme: 'light',
    deviceScaleFactor: 1,
    trace: 'retain-on-failure',
  },
  webServer: {
    command: 'node visual/server.mjs',
    url: 'http://127.0.0.1:18912/login',
    timeout: 15_000,
  },
});

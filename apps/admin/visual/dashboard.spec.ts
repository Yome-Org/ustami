import { expect, test } from '@playwright/test';

test('desktop dashboard renders, exports and applies a period without hydration errors', async ({page}) => {
  const pageErrors: string[] = [];
  page.on('pageerror', (error) => pageErrors.push(error.message));
  await page.goto('/admin/analytics');
  await expect(page).toHaveURL(/\/login$/);
  await page.getByLabel('Owner key').fill('visual-fixture');
  await page.getByRole('button', {name:'Sign in'}).click();
  await expect(page.getByRole('heading', {name:'Learner journey'})).toBeVisible();
  await expect(page).toHaveScreenshot('dashboard.png', {animations:'disabled'});
  await expect(page.getByRole('region', {name:'Overview'})).toHaveScreenshot('metric-cards.png', {animations:'disabled'});
  await page.getByLabel('From', {exact:true}).fill('2030-01-01');
  await page.getByRole('button', {name:'Apply'}).click();
  await expect(page).toHaveURL(/from=2030-01-01/);
  await expect(page.getByRole('row', {name:/Submitted a new letter/})).toContainText('0');
  await expect(page.getByRole('link', {name:'CSV'})).toHaveAttribute('href', /from=2030-01-01/);

  await page.getByRole('link', {name:'Usage'}).click();
  await expect(page.getByRole('region', {name:'Speech limits'})).toContainText('Almost used up. 78,500 left of 500,000');
  await expect(page.getByText('Alerts are not delivered.')).toBeVisible();
  await expect(page.getByRole('link', {name:'CSV'})).toHaveAttribute('href', '/usage.csv');
  await expect(page).toHaveScreenshot('usage.png', {animations:'disabled', fullPage:true});
  const csv = await (await page.request.get('/usage.csv')).text();
  expect(csv.split('\n')[30]).toBe('2030-01-01,154900,0,0,58,0,20090,319,0,0');

  await page.getByRole('link', {name:'Emails'}).click();
  await expect(page.getByRole('heading', {name:'Sign-in code'})).toBeVisible();
  await expect(page.frameLocator('iframe').getByText('482913', {exact:true})).toBeVisible();
  await expect(page).toHaveScreenshot('emails.png', {animations:'disabled', fullPage:true});
  await page.getByRole('link', {name:'German'}).click();
  await expect(page).toHaveURL(/language=de/);
  await expect(page.frameLocator('iframe').getByRole('heading', {name:'Beispiel'})).toBeVisible();
  expect(pageErrors).toEqual([]);
});

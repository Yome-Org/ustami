import { expect, test } from '@playwright/test';

test('desktop dashboard renders, exports and applies a period without hydration errors', async ({page}) => {
  const pageErrors: string[] = [];
  page.on('pageerror', (error) => pageErrors.push(error.message));
  await page.goto('/admin/analytics');
  await expect(page).toHaveURL(/\/login$/);
  await page.getByLabel('Ключ владельца').fill('visual-fixture');
  await page.getByRole('button', {name:'Войти'}).click();
  await expect(page.getByRole('heading', {name:'Путь ученика'})).toBeVisible();
  await expect(page).toHaveScreenshot('dashboard.png', {animations:'disabled'});
  await expect(page.getByRole('region', {name:'Обзор'})).toHaveScreenshot('metric-cards.png', {animations:'disabled'});
  await page.getByLabel('С', {exact:true}).fill('2030-01-01');
  await page.getByRole('button', {name:'Применить'}).click();
  await expect(page).toHaveURL(/from=2030-01-01/);
  await expect(page.getByRole('row', {name:/Сдали новое письмо/})).toContainText('0');
  await expect(page.getByRole('link', {name:'CSV'})).toHaveAttribute('href', /from=2030-01-01/);
  expect(pageErrors).toEqual([]);
});

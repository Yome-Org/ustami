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

test('a profile is deleted only after the address is found and confirmed', async ({page}) => {
  const addresses: string[] = [];
  page.on('request', request => addresses.push(request.url()));
  expect((await page.request.post('/profiles/find', {data: {email: 'learner@example.org'}})).status()).toBe(401);
  await page.goto('/login');
  await page.getByLabel('Owner key').fill('visual-fixture');
  await page.getByRole('button', {name:'Sign in'}).click();
  await page.getByRole('link', {name:'Profiles'}).click();
  // Another site, and a script without the browser's own header, are refused even with the cookie.
  for (const headers of [{}, {'sec-fetch-site': 'cross-site'}])
    expect((await page.request.post('/profiles/delete', {data: {id: '11111111-0000-4000-8000-000000000000'}, headers})).status()).toBe(403);

  const email = page.getByLabel('Email address or number of the profile');
  const find = page.getByRole('button', {name:'Find'});
  const remove = page.getByRole('button', {name:'Delete the profile'});
  const confirm = async () => {
    await expect(page.getByRole('checkbox')).toHaveCount(2);
    for (const box of await page.getByRole('checkbox').all()) await box.check();
  };
  await email.fill('nobody@example.org');
  await find.click();
  await expect(page.getByText('No profile has the address or number nobody@example.org')).toBeVisible();
  await expect(remove).toHaveCount(0);
  // A failure is not taken for an answer about the profile.
  await email.fill('broken@example.org');
  await find.click();
  await expect(page.getByText('The server did not answer')).toBeVisible();
  await expect(remove).toHaveCount(0);
  await email.fill('learner@example.org');
  await find.click();
  await expect(page.getByRole('heading', {name:'learner@example.org'})).toBeVisible();
  await expect(page).toHaveScreenshot('profile.png', {animations:'disabled'});
  await remove.click();
  await expect(remove).toBeVisible();
  await page.getByRole('checkbox').first().check();
  await remove.click();
  await expect(remove).toBeVisible();
  await confirm();
  // A guest joined after the numbers were shown, so the list of deletions is not complete.
  await remove.click();
  await expect(page.getByText('The history of another guest has joined the profile')).toBeVisible();
  await expect(remove).toHaveCount(0);
  await find.click();
  await expect(page.getByRole('listitem')).toHaveCount(151);
  await expect(page.getByText('part of this profile: 151.')).toBeVisible();
  await confirm();
  await remove.click();
  await expect(page.getByText('The profile learner@example.org is deleted')).toBeVisible();
  await find.click();
  await expect(page.getByText('No profile has the address or number learner@example.org')).toBeVisible();

  // The deletion worked and only its answer got lost. Repeating it does not reach the new profile of the same address.
  await email.fill('returned@example.org');
  await find.click();
  await expect(page.getByText('22222222-0000-4000-8000-000000000000')).toBeVisible();
  await confirm();
  await remove.click();
  await expect(page.getByText('The server did not confirm the deletion')).toBeVisible();
  await remove.click();
  await expect(page.getByText('This profile of returned@example.org no longer exists')).toBeVisible();
  await find.click();
  await expect(page.getByText('33333333-0000-4000-8000-000000000000')).toBeVisible();
  // After a restore the list of deletions has only numbers.
  await email.fill('33333333-0000-4000-8000-000000000000');
  await expect(remove).toHaveCount(0);
  await find.click();
  await confirm();
  await remove.click();
  await expect(page.getByText('The profile 33333333-0000-4000-8000-000000000000 is deleted')).toBeVisible();
  await email.fill('44444444-0000-4000-8000-000000000000');
  await find.click();
  await expect(page.getByText('A guest without an address')).toBeVisible();
  expect(addresses.filter(address => address.includes('example.org'))).toEqual([]);
});

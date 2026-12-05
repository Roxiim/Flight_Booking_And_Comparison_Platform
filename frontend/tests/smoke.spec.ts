import { expect, test } from '@playwright/test';

test('customer application homepage loads', async ({ page }) => {
  await page.goto('/');

  await expect(page).toHaveTitle(/New Horizons/);
  await expect(page.locator('.app-shell')).toBeVisible();
  await expect(page.getByRole('banner').getByRole('link', { name: 'New Horizons' })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Search flights' })).toBeVisible();
});

import { expect, test, type Page } from '@playwright/test';

// Audit 02 / P-01 + T-D13a: the user editor must never drop an airline admin's airline.
const admin = { id: 8, firstName: 'Platform', lastName: 'Admin', email: 'admin.platform@example.test', role: 'PLATFORM_ADMIN', active: true };
const tarom = { id: 3, firstName: 'Radu', lastName: 'Airline Admin', email: 'admin.tarom@example.test', role: 'AIRLINE_ADMIN', airlineId: 1, active: true, phoneNumber: null };
const customer = { id: 1, firstName: 'Demo', lastName: 'Customer', email: 'customer.demo@example.test', role: 'CUSTOMER', airlineId: null, active: true, phoneNumber: null };
const airlines = [{ id: 1, name: 'TAROM', code: 'RO', country: 'Romania', website: null, supportEmail: null }, { id: 2, name: 'Wizz Air', code: 'W6', country: 'Hungary', website: null, supportEmail: null }];

async function openUsers(page: Page, onPut: (id: string, body: any) => void) {
  await page.route('**/api/v1/auth/login', route => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ accessToken: 'admin-token', user: admin }) }));
  await page.route('**/api/v1/platform-admin/dashboard', route => route.fulfill({ status: 200, contentType: 'application/json',
    body: JSON.stringify({ users: 3, airlines: 2, flights: 0, upcomingFlights: 0, bookings: 0, passengers: 0, completedRevenue: [], recentBookings: [] }) }));
  await page.route('**/api/v1/airlines', route => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(airlines) }));
  await page.route('**/api/v1/airports', route => route.fulfill({ status: 200, contentType: 'application/json', body: '[]' }));
  await page.route('**/api/v1/aircraft', route => route.fulfill({ status: 200, contentType: 'application/json', body: '[]' }));
  // P-17: the Users screen reads the paginated server-side directory.
  await page.route('**/api/v1/platform-admin/users?**', route => route.fulfill({ status: 200, contentType: 'application/json',
    body: JSON.stringify({ content: [admin, tarom, customer], page: 0, size: 20, totalElements: 3, totalPages: 1, first: true, last: true }) }));
  await page.route('**/api/v1/users/*', route => { const id = route.request().url().split('/').pop()!; onPut(id, route.request().postDataJSON());
    return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ ...tarom, ...route.request().postDataJSON(), id: Number(id) }) }); });
  await page.goto('/');
  await page.getByRole('button', { name: 'Log in' }).click();
  await page.getByLabel('Email address').fill(admin.email);
  await page.getByLabel('Password').fill('ValidPassword123!');
  await page.getByRole('button', { name: /Log in/ }).last().click();
  await page.locator('.platform-navigation').getByText('Users', { exact: true }).click();
  await expect(page.locator('tr', { hasText: tarom.email })).toBeVisible();
}

test('Users opened directly shows the airline and saving keeps it', async ({ page }) => {
  const puts: { id: string; body: any }[] = [];
  await openUsers(page, (id, body) => puts.push({ id, body }));
  await expect(page.locator('tr', { hasText: tarom.email })).toContainText('TAROM');

  await page.locator('tr', { hasText: tarom.email }).getByRole('button', { name: 'Manage' }).click();
  await expect(page.locator('select[name="airlineId"]')).toHaveValue('1');
  await page.getByRole('button', { name: 'Save user' }).click();

  await expect.poll(() => puts.length).toBe(1);
  expect(puts[0]).toMatchObject({ id: '3', body: { role: 'AIRLINE_ADMIN', airlineId: 1 } });
});

test('the airline is required for airline admins and cleared for other roles', async ({ page }) => {
  const puts: { id: string; body: any }[] = [];
  await openUsers(page, (id, body) => puts.push({ id, body }));

  await page.locator('tr', { hasText: customer.email }).getByRole('button', { name: 'Manage' }).click();
  await expect(page.locator('select[name="airlineId"]')).toBeDisabled();
  await page.locator('select[name="role"]').selectOption('AIRLINE_ADMIN');
  await expect(page.locator('select[name="airlineId"]')).toBeEnabled();
  await page.getByRole('button', { name: 'Save user' }).click();
  // Native validation blocks the request: an airline admin needs an airline.
  await expect.poll(() => page.locator('select[name="airlineId"]').evaluate(el => (el as HTMLSelectElement).validity.valueMissing)).toBe(true);
  expect(puts).toHaveLength(0);

  await page.locator('select[name="role"]').selectOption('CUSTOMER');
  await page.getByRole('button', { name: 'Save user' }).click();
  await expect.poll(() => puts.length).toBe(1);
  expect(puts[0].body).toMatchObject({ role: 'CUSTOMER', airlineId: null });
});

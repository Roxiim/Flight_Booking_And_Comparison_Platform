import { expect, test, type Page } from '@playwright/test';

// Audit 02, group 3: P-13 (own profile), P-16 (upcoming/past), P-17 (server-side user directory), P-12 (catalog screens).
const admin = { id: 8, firstName: 'Platform', lastName: 'Admin', email: 'admin.platform@example.test', role: 'PLATFORM_ADMIN', airlineId: null, active: true, phoneNumber: null };
const customer = { id: 1, firstName: 'Demo', lastName: 'Customer', email: 'customer.demo@example.test', role: 'CUSTOMER', airlineId: null, active: true, phoneNumber: null };
const page = <T,>(content: T[], totalPages = 1) => ({ content, page: 0, size: 20, totalElements: content.length * totalPages, totalPages, first: true, last: totalPages === 1 });

type Calls = { url: string; method: string; body: any }[];

async function setup(p: Page): Promise<Calls> {
  const calls: Calls = [];
  const json = (body: unknown, status = 200) => ({ status, contentType: 'application/json', body: JSON.stringify(body) });
  await p.route('**/api/v1/**', route => {
    const req = route.request(); const url = req.url().replace(/^.*\/api\/v1/, '');
    calls.push({ url, method: req.method(), body: req.postDataJSON?.() ?? null });
    if (url.startsWith('/auth/login')) return route.fulfill(json({ accessToken: 'admin-token', user: admin }));
    if (url.startsWith('/platform-admin/dashboard')) return route.fulfill(json({ users: 2, airlines: 1, flights: 0, upcomingFlights: 0, bookings: 0, passengers: 0, completedRevenue: [], recentBookings: [] }));
    if (url.startsWith('/platform-admin/users')) return route.fulfill(json(page([admin, customer], 3)));
    if (url.startsWith('/platform-admin/flights')) return route.fulfill(json({ flights: page([]) }));
    if (url.startsWith('/users/me')) return route.fulfill(json(admin));
    if (url.startsWith('/airlines')) return route.fulfill(json([{ id: 1, name: 'TAROM', code: 'RO', country: 'Romania', website: null, supportEmail: null }]));
    if (url.startsWith('/airports') && req.method() === 'GET') return route.fulfill(json([{ id: 1, name: 'Henri Coanda', iataCode: 'OTP', city: 'Bucharest', country: 'Romania', timezone: 'Europe/Bucharest' }]));
    if (url.startsWith('/airports')) return route.fulfill(json({ id: 2, ...req.postDataJSON() }, req.method() === 'POST' ? 201 : 200));
    if (url.startsWith('/services') && req.method() === 'GET') return route.fulfill(json([{ id: 5, name: 'Onboard Wi-Fi', description: 'Fast internet' }]));
    if (url.startsWith('/services') && req.method() === 'DELETE') return route.fulfill({ status: 204, body: '' });
    if (url.startsWith('/services')) return route.fulfill(json({ id: 6, ...req.postDataJSON() }, 201));
    if (url.startsWith('/addons') && req.method() === 'GET') return route.fulfill(json([{ id: 4, name: 'In-flight meal', description: 'Hot meal', price: 12, currency: 'EUR', type: 'SERVICE', baggageWeightKg: null, code: null, system: false }, { id: 7, name: 'Priority boarding', description: 'Board first', price: 15, currency: 'EUR', type: 'SERVICE', baggageWeightKg: null, code: 'PRIORITY_BOARDING', system: true }]));
    if (url.startsWith('/addons') && req.method() === 'DELETE') return route.fulfill({ status: 204, body: '' });
    if (url.startsWith('/addons')) return route.fulfill(json({ id: 9, type: 'BAGGAGE', ...req.postDataJSON() }, 201));
    return route.fulfill(json([]));
  });
  await p.goto('/');
  await p.getByRole('button', { name: 'Log in' }).click();
  await p.getByLabel('Email address').fill(admin.email);
  await p.getByLabel('Password').fill('ValidPassword123!');
  await p.getByRole('button', { name: /Log in/ }).last().click();
  await expect(p.locator('.platform-navigation')).toBeVisible();
  return calls;
}
const nav = (p: Page, label: string) => p.locator('.platform-navigation').getByText(label, { exact: true }).click();

test('P-16: the flight list shows upcoming flights by default and can switch to past flights', async ({ page: p }) => {
  const calls = await setup(p);
  await nav(p, 'Flights');
  await expect.poll(() => calls.some(c => c.url.startsWith('/platform-admin/flights') && c.url.includes('departure=UPCOMING'))).toBe(true);
  await p.getByLabel('Show').selectOption('PAST');
  await expect.poll(() => calls.some(c => c.url.includes('departure=PAST') && c.url.includes('direction=desc'))).toBe(true);
});

test('P-17: users come from the paginated server-side directory', async ({ page: p }) => {
  const calls = await setup(p);
  await nav(p, 'Users');
  await expect(p.locator('tr', { hasText: customer.email })).toBeVisible();
  await expect(p.locator('.admin-pagination')).toContainText('page 1 of 3');
  await p.getByPlaceholder('Search name or email').fill('demo');
  await p.locator('.admin-filter-panel select').first().selectOption('CUSTOMER');
  await p.getByRole('button', { name: /Search/ }).click();
  await expect.poll(() => calls.some(c => c.url.startsWith('/platform-admin/users') && c.url.includes('search=demo') && c.url.includes('role=CUSTOMER'))).toBe(true);
  expect(calls.some(c => c.url === '/users' && c.method === 'GET')).toBe(false);
});

test('P-13: the own email is changed from My profile, not from the user directory', async ({ page: p }) => {
  await setup(p);
  await nav(p, 'Users');
  await p.locator('tr', { hasText: admin.email }).getByRole('button', { name: 'Manage' }).click();
  await expect(p.locator('form.platform-editor input[name="email"]')).toHaveAttribute('readonly', '');
  await expect(p.locator('form.platform-editor')).toContainText('My profile');
  await p.locator('form.platform-editor').getByRole('button', { name: 'Cancel' }).click();
  await nav(p, 'My profile');
  await expect(p.getByLabel('Email')).toHaveValue(admin.email);
  await expect(p.getByLabel('Current password')).toBeVisible();
});

test('P-12: airports can be listed and created', async ({ page: p }) => {
  const calls = await setup(p);
  await nav(p, 'Airports');
  await expect(p.locator('tr', { hasText: 'OTP' })).toContainText('Europe/Bucharest');
  await p.getByRole('button', { name: /Add airport/ }).click();
  await p.getByLabel('Name').fill('Cluj Airport');
  await p.getByLabel('IATA code').fill('clj');
  await p.getByLabel('City').fill('Cluj-Napoca');
  await p.getByLabel('Country', { exact: true }).fill('Romania');
  // check-in phase 1 (b): the ISO country code is required and sent upper-case
  await p.getByLabel('Country code (ISO)').fill('ro');
  await p.getByLabel('Time zone').fill('Europe/Bucharest');
  await p.getByRole('button', { name: 'Save airport' }).click();
  await expect.poll(() => calls.find(c => c.url === '/airports' && c.method === 'POST')?.body).toMatchObject({ iataCode: 'CLJ', timezone: 'Europe/Bucharest', countryCode: 'RO' });
});

test('P-12: global services can be created and deleted', async ({ page: p }) => {
  const calls = await setup(p);
  await nav(p, 'Services');
  await expect(p.locator('tr', { hasText: 'Onboard Wi-Fi' })).toBeVisible();
  await p.getByRole('button', { name: /Add service/ }).click();
  await p.getByLabel('Name').fill('USB charging');
  await p.getByRole('button', { name: 'Save service' }).click();
  await expect.poll(() => calls.find(c => c.url === '/services' && c.method === 'POST')?.body).toMatchObject({ name: 'USB charging' });
  p.once('dialog', d => d.accept());
  await p.locator('tr', { hasText: 'Onboard Wi-Fi' }).getByRole('button', { name: 'Delete' }).click();
  await expect.poll(() => calls.some(c => c.url === '/services/5' && c.method === 'DELETE')).toBe(true);
});

test('P-12: catalog add-ons are created with type, baggage weight and EUR price, and can be deleted', async ({ page: p }) => {
  const calls = await setup(p);
  await nav(p, 'Add-ons');
  await expect(p.locator('tr', { hasText: 'In-flight meal' })).toContainText('SERVICE');
  // check-in phase 1 (c): the system add-on is marked and cannot be deleted from the UI
  const priority = p.locator('tr', { hasText: 'Priority boarding' });
  await expect(priority).toContainText('system (PRIORITY_BOARDING)');
  await expect(priority.getByRole('button', { name: 'Delete' })).toHaveCount(0);
  await expect(priority.getByRole('button', { name: 'Edit' })).toBeVisible();
  await p.getByRole('button', { name: /Add add-on/ }).click();
  await expect(p.locator('form.platform-editor')).toContainText('EUR');
  await p.getByLabel('Name').fill('Checked bag 32 kg');
  await p.getByLabel('Type').selectOption('BAGGAGE');
  await p.getByLabel('Baggage weight (kg)').fill('32');
  await p.getByLabel(/Price/).fill('60');
  await p.getByRole('button', { name: 'Save add-on' }).click();
  await expect.poll(() => calls.find(c => c.url === '/addons' && c.method === 'POST')?.body).toMatchObject({ name: 'Checked bag 32 kg', addonType: 'BAGGAGE', baggageWeightKg: 32, price: 60, currency: 'EUR' });
  p.once('dialog', d => d.accept());
  await p.locator('tr', { hasText: 'In-flight meal' }).getByRole('button', { name: 'Delete' }).click();
  await expect.poll(() => calls.some(c => c.url === '/addons/4' && c.method === 'DELETE')).toBe(true);
});

import { expect, test, type Page } from '@playwright/test';

// System status page of the platform admin: cards from GET /platform-admin/system-status (never /actuator/**), Refresh,
// auto-refresh every 10 s (off by default, stops when leaving the page), a clear error, and no access for other actors.
const platformAdmin = { id: 8, firstName: 'Platform', lastName: 'Admin', email: 'admin.platform@example.test', role: 'PLATFORM_ADMIN', airlineId: null, active: true, phoneNumber: null };
const customer = { id: 1, firstName: 'Demo', lastName: 'Customer', email: 'customer.demo@example.test', role: 'CUSTOMER', airlineId: null, active: true, phoneNumber: null };
const airlineAdmin = { id: 3, firstName: 'Radu', lastName: 'Airline Admin', email: 'admin.tarom@example.test', role: 'AIRLINE_ADMIN', airlineId: 1, active: true, phoneNumber: null };
const first = { status: 'UP', database: 'UP', measuredAt: '2026-12-07T10:00:00Z', uptimeSeconds: 7500,
  memory: { usedBytes: 268435456, maxBytes: 1073741824 }, databasePool: { active: 3, max: 10 },
  httpRequests: { total: 1234, meanMs: 12.5, maxMs: 340, clientErrors: 17, serverErrors: 2 }, version: '0.0.1-SNAPSHOT' };
const second = { ...first, status: 'DOWN', database: 'DOWN', measuredAt: '2026-12-07T10:00:10Z', uptimeSeconds: 7510,
  httpRequests: { ...first.httpRequests, total: 1240, serverErrors: 3 } };

type Calls = { url: string; method: string }[];

async function login(p: Page, user: object, options: { fail?: boolean } = {}): Promise<Calls> {
  const calls: Calls = [];
  let statusCalls = 0;
  const json = (body: unknown, status = 200) => ({ status, contentType: 'application/json', body: JSON.stringify(body) });
  await p.route('**/api/v1/**', route => {
    const req = route.request(); const url = req.url().replace(/^.*\/api\/v1/, ''); const path = url.split('?')[0];
    calls.push({ url, method: req.method() });
    if (url.startsWith('/auth/login')) return route.fulfill(json({ accessToken: 'token', user }));
    if (path === '/platform-admin/system-status') {
      if (options.fail) return route.abort('failed');
      statusCalls += 1;
      return route.fulfill(json(statusCalls === 1 ? first : second));
    }
    if (path === '/platform-admin/dashboard') return route.fulfill(json({ users: 2, airlines: 1, flights: 0, upcomingFlights: 0, bookings: 0, passengers: 0, completedRevenue: [], recentBookings: [] }));
    if (path === '/airline-admin/dashboard') return route.fulfill(json({ airline: { id: 1, name: 'TAROM', code: 'RO', country: 'Romania', website: null, supportEmail: null }, statistics: { totalFlights: 0, upcomingFlights: 0, activeFlights: 0, cancelledFlights: 0, totalBookings: 0, passengerCount: 0 }, upcomingDepartures: [] }));
    return route.fulfill(json([]));
  });
  await p.goto('/');
  await p.getByRole('button', { name: 'Log in' }).click();
  await p.getByLabel('Email address').fill((user as { email: string }).email);
  await p.getByLabel('Password').fill('ValidPassword123!');
  await p.getByRole('button', { name: /Log in/ }).last().click();
  return calls;
}

const openStatus = (p: Page) => p.locator('.platform-navigation').getByText('System status', { exact: true }).click();
const statusCalls = (calls: Calls) => calls.filter(c => c.url.startsWith('/platform-admin/system-status')).length;

test('the platform admin sees the system status cards and Refresh updates them', async ({ page: p }) => {
  const calls = await login(p, platformAdmin);
  await expect(p.locator('.platform-navigation')).toBeVisible();
  await openStatus(p);
  const page = p.getByTestId('system-status');
  await expect(page.getByRole('heading', { name: 'System status' })).toBeVisible();
  await expect(page.getByTestId('status-application')).toContainText('UP');
  await expect(page.getByTestId('status-application')).toHaveClass(/up/);
  await expect(page.getByTestId('status-database')).toContainText('UP');
  await expect(page.getByTestId('status-uptime')).toContainText('2 h 5 min');
  await expect(page.getByTestId('status-memory')).toContainText('256 MB of 1,024 MB');
  await expect(page.getByTestId('status-memory')).toContainText('25%');
  await expect(page.getByTestId('status-pool')).toContainText('3 of 10');
  await expect(page.getByTestId('status-requests')).toContainText('1,234');
  await expect(page.getByTestId('status-requests')).toContainText('12.5 ms');
  await expect(page.getByTestId('status-requests')).toContainText('340 ms');
  await expect(page.getByTestId('status-errors')).toContainText('17');
  await expect(page.getByTestId('status-errors')).toContainText('2');
  await expect(page.getByTestId('status-version')).toContainText('0.0.1-SNAPSHOT');

  await page.getByRole('button', { name: /Refresh/ }).click();
  await expect(page.getByTestId('status-requests')).toContainText('1,240');
  await expect(page.getByTestId('status-database')).toContainText('DOWN');
  await expect(page.getByTestId('status-database')).toHaveClass(/down/);
  await expect(page.getByTestId('status-errors')).toContainText('3');
  expect(statusCalls(calls)).toBe(2);
  expect(calls.some(c => c.url.includes('actuator'))).toBe(false);
});

test('auto-refresh is off by default, polls every 10 seconds when on and stops when leaving the page', async ({ page: p }) => {
  await p.clock.install();
  const calls = await login(p, platformAdmin);
  await openStatus(p);
  await expect(p.getByTestId('status-requests')).toContainText('1,234');
  const toggle = p.getByRole('checkbox', { name: /Auto-refresh every 10 s/ });
  await expect(toggle).not.toBeChecked();
  await p.clock.runFor(25_000);
  expect(statusCalls(calls)).toBe(1);

  await toggle.check();
  await p.clock.runFor(10_500);
  await expect(p.getByTestId('status-requests')).toContainText('1,240');
  const whileOn = statusCalls(calls);
  expect(whileOn).toBeGreaterThanOrEqual(2);

  await p.locator('.platform-navigation').getByText('Dashboard', { exact: true }).click();
  await p.clock.runFor(30_000);
  expect(statusCalls(calls)).toBe(whileOn);
  await openStatus(p);
  await expect(p.getByRole('checkbox', { name: /Auto-refresh every 10 s/ })).not.toBeChecked();
});

test('a network error shows a clear message', async ({ page: p }) => {
  await login(p, platformAdmin, { fail: true });
  await openStatus(p);
  const alert = p.getByTestId('system-status').getByRole('alert');
  await expect(alert).toContainText('System status could not be loaded');
  await expect(alert).toContainText('Could not connect to the flight service');
  await expect(p.getByTestId('status-application')).toHaveCount(0);
});

for (const [name, user] of [['a customer', customer], ['an airline admin', airlineAdmin]] as const) {
  test(`${name} does not see the system status page`, async ({ page: p }) => {
    const calls = await login(p, user);
    // Signed in: the airline admin topbar shows "Log out"; the customer header shows the account button ("D Demo").
    await expect(p.getByRole('button', { name: /Log out|Demo/ }).first()).toBeVisible();
    await expect(p.getByText('System status', { exact: true })).toHaveCount(0);
    await p.goto('/platform-admin/system-status');
    await expect(p.getByText('System status', { exact: true })).toHaveCount(0);
    expect(statusCalls(calls)).toBe(0);
  });
}

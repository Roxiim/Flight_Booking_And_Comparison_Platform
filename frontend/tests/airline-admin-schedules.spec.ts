import { expect, test, type Page } from '@playwright/test';

// Audit 03 (airline admin), group 5: M-3 / D12 — the Schedules screen. Every change is previewed on the server and
// confirmed with the impact the server computed; route and flight numbers are fixed after creation.
const admin = { id: 3, firstName: 'Radu', lastName: 'Airline Admin', email: 'admin.tarom@example.test', role: 'AIRLINE_ADMIN', airlineId: 1, active: true, phoneNumber: null };
const airline = { id: 1, name: 'TAROM', code: 'RO', country: 'Romania', website: null, supportEmail: null };
const airports = [
  { id: 1, name: 'Henri Coanda', iataCode: 'OTP', city: 'Bucharest', country: 'Romania', timezone: 'Europe/Bucharest' },
  { id: 6, name: 'Charles de Gaulle', iataCode: 'CDG', city: 'Paris', country: 'France', timezone: 'Europe/Paris' },
  { id: 7, name: 'Frankfurt', iataCode: 'FRA', city: 'Frankfurt', country: 'Germany', timezone: 'Europe/Berlin' },
];
const aircraft = [{ id: 5, airlineId: 1, airlineName: 'TAROM', model: 'Airbus A320-200', registrationNumber: 'YR-ROA', totalSeats: 120, aisleAfterColumns: 'C' }];
const ref = (a: typeof airports[number]) => ({ id: a.id, iataCode: a.iataCode, city: a.city, timezone: a.timezone });
const schedule = {
  id: 11, flightNumber: 'RO381', connectionFlightNumber: null, aircraft: { id: 5, model: 'Airbus A320-200', registrationNumber: 'YR-ROA' }, connectionAircraft: null,
  origin: ref(airports[0]), connection: null, destination: ref(airports[1]), departureTime: '09:00:00', firstLegDurationMinutes: 150, layoverMinutes: 0, secondLegDurationMinutes: 0,
  totalDurationMinutes: 150, recurrenceType: 'WEEKLY', operatingDays: ['MONDAY', 'THURSDAY'], recurrenceIntervalDays: null, effectiveStartDate: '2027-01-04', effectiveEndDate: '2027-06-30',
  active: true, baseFarePrice: 120, currency: 'EUR', priceVariationPercent: 20, refundAllowed: false, version: 4, createdBy: 'Radu Airline Admin', updatedAt: '2026-12-01T10:00:00',
  upcomingFlights: 12, bookedFlights: 2, editable: true, readOnlyReason: null,
};
const partner = { ...schedule, id: 12, flightNumber: 'RO651', connectionFlightNumber: 'LH902', connection: ref(airports[2]), editable: false,
  readOnlyReason: 'The connecting leg of this schedule is operated by another airline; it can only be deactivated' };
const page = (content: unknown[]) => ({ content, page: 0, size: 10, totalElements: content.length, totalPages: 1, first: true, last: true });
const result = (s: unknown, impact: unknown) => ({ schedule: { schedule: s, nextDates: [] }, impact });

type Calls = { url: string; method: string; body: any }[];

async function setup(p: Page, options: { previewError?: string } = {}): Promise<Calls> {
  const calls: Calls = [];
  const json = (body: unknown, status = 200) => ({ status, contentType: 'application/json', body: JSON.stringify(body) });
  await p.route('**/api/v1/**', route => {
    const req = route.request(); const url = req.url().replace(/^.*\/api\/v1/, ''); const method = req.method(); const path = url.split('?')[0];
    const body = req.postDataJSON?.() ?? null;
    calls.push({ url, method, body });
    if (url.startsWith('/auth/login')) return route.fulfill(json({ accessToken: 'airline-token', user: admin }));
    if (url.startsWith('/airline-admin/dashboard')) return route.fulfill(json({ airline, statistics: { totalFlights: 0, upcomingFlights: 0, activeFlights: 0, cancelledFlights: 0, totalBookings: 0, passengerCount: 0 }, upcomingDepartures: [] }));
    if (path === '/airline-admin/schedules' && method === 'GET') return route.fulfill(json(page([schedule, partner])));
    if (path === '/airline-admin/schedules/preview') {
      if (options.previewError) return route.fulfill(json({ status: 422, error: 'BUSINESS_RULE_VIOLATION', message: options.previewError }, 422));
      if (body.action === 'DEACTIVATE') return route.fulfill(json({ created: 0, updated: 0, removed: 10, kept: 2, unchanged: 0, nextDates: [] }));
      if (body.scheduleId) return route.fulfill(json({ created: 0, updated: 10, removed: 0, kept: 2, unchanged: 0, nextDates: ['2027-01-04', '2027-01-07'] }));
      return route.fulfill(json({ created: 25, updated: 0, removed: 0, kept: 0, unchanged: 0, nextDates: ['2027-01-04', '2027-01-07'] }));
    }
    if (path === '/airline-admin/schedules' && method === 'POST') return route.fulfill(json(result({ ...schedule, id: 13 }, { created: 25, updated: 0, removed: 0, kept: 0, unchanged: 0, nextDates: [] }), 201));
    if (path === '/airline-admin/schedules/11' && method === 'PUT') return route.fulfill(json(result({ ...schedule, version: 5 }, { created: 0, updated: 10, removed: 0, kept: 2, unchanged: 0, nextDates: [] })));
    if (path === '/airline-admin/schedules/11/deactivate') return route.fulfill(json(result({ ...schedule, active: false }, { created: 0, updated: 0, removed: 10, kept: 2, unchanged: 0, nextDates: [] })));
    if (url.startsWith('/airports')) return route.fulfill(json(airports));
    if (url.startsWith('/aircraft')) return route.fulfill(json(aircraft));
    return route.fulfill(json([]));
  });
  await p.goto('/');
  await p.getByRole('button', { name: 'Log in' }).click();
  await p.getByLabel('Email address').fill(admin.email);
  await p.getByLabel('Password').fill('ValidPassword123!');
  await p.getByRole('button', { name: /Log in/ }).last().click();
  await expect(p.locator('.admin-side-nav')).toBeVisible();
  await p.locator('.admin-side-nav').getByRole('button', { name: 'Schedules', exact: true }).click();
  await expect(p.locator('.admin-schedule-table')).toBeVisible();
  return calls;
}
const writes = (calls: Calls) => calls.filter(c => c.method !== 'GET' && c.url !== '/airline-admin/schedules/preview' && !c.url.startsWith('/auth/'));
const select = (p: Page, label: RegExp) => p.locator('form.admin-schedule-editor label').filter({ hasText: label }).locator('select');

test('M-3: the schedule list shows generated flights and locks schedules shared with another airline', async ({ page: p }) => {
  await setup(p);
  const rows = p.locator('.admin-schedule-table tbody tr');
  await expect(rows).toHaveCount(2);
  await expect(rows.first()).toContainText('RO381');
  await expect(rows.first()).toContainText('Mon, Thu');
  await expect(rows.first()).toContainText('2 booked');
  await expect(p.getByRole('button', { name: 'Edit RO651' })).toBeDisabled();
  await expect(p.getByRole('button', { name: 'Edit RO651' })).toHaveAttribute('title', /another airline/);
  await expect(p.getByRole('button', { name: 'Deactivate RO651' })).toBeEnabled();
  await expect(p.locator('.admin-side-nav')).not.toContainText('Later');
});

test('M-3: a new schedule is previewed on the server and created only after confirmation', async ({ page: p }) => {
  const calls = await setup(p);
  await p.getByRole('button', { name: /New schedule/ }).click();
  const editor = p.locator('form.admin-schedule-editor');
  await editor.getByLabel('Flight number').fill('ro905');
  await editor.getByLabel('Aircraft').selectOption('5');
  await select(p, /^Origin/).selectOption('1');
  await select(p, /^Destination/).selectOption('6');
  await editor.getByLabel('Departure (local)').fill('07:45');
  await editor.getByLabel('Duration (minutes)').fill('150');
  await editor.getByLabel('Base price (EUR)').fill('99.50');
  await editor.getByRole('button', { name: 'Review changes' }).click();

  const dialog = p.getByRole('dialog', { name: 'Confirm schedule change' });
  await expect(dialog.getByTestId('impact-created')).toHaveText('25');
  const preview = calls.find(c => c.url === '/airline-admin/schedules/preview');
  expect(preview?.body).toMatchObject({ scheduleId: null, action: 'SAVE', schedule: { flightNumber: 'RO905', departureTime: '07:45', recurrenceType: 'WEEKLY', operatingDays: ['MONDAY', 'THURSDAY'], baseFarePrice: 99.5, currency: 'EUR' } });
  expect(writes(calls)).toEqual([]); // nothing is saved before the confirmation

  await dialog.getByRole('button', { name: 'Create schedule' }).click();
  await expect(p.getByRole('status')).toContainText('Schedule created: 25 created');
  const created = calls.find(c => c.url === '/airline-admin/schedules' && c.method === 'POST');
  expect(created?.body).toMatchObject({ flightNumber: 'RO905', aircraftId: 5, originAirportId: 1, destinationAirportId: 6 });
  expect(created?.body).not.toHaveProperty('airlineId');
  expect(created?.body).not.toHaveProperty('scheduleKey');
});

test('M-3: editing keeps route and numbers fixed and shows which flights change', async ({ page: p }) => {
  const calls = await setup(p);
  await p.getByRole('button', { name: 'Edit RO381' }).click();
  const editor = p.locator('form.admin-schedule-editor');
  await expect(editor.getByLabel('Flight number')).toBeDisabled();
  await expect(select(p, /^Origin/)).toBeDisabled();
  await expect(select(p, /^Destination/)).toBeDisabled();
  await editor.getByLabel('Departure (local)').fill('10:30');
  await editor.getByRole('button', { name: 'Review changes' }).click();

  const dialog = p.getByRole('dialog', { name: 'Confirm schedule change' });
  await expect(dialog.getByTestId('impact-updated')).toHaveText('10');
  await expect(dialog.getByTestId('impact-kept')).toHaveText('2');
  expect(calls.find(c => c.url === '/airline-admin/schedules/preview')?.body).toMatchObject({ scheduleId: 11, action: 'SAVE', schedule: { departureTime: '10:30', version: 4 } });
  await dialog.getByRole('button', { name: 'Back' }).click();
  await expect(dialog).toBeHidden();
  expect(writes(calls)).toEqual([]);

  await editor.getByRole('button', { name: 'Review changes' }).click();
  await p.getByRole('dialog', { name: 'Confirm schedule change' }).getByRole('button', { name: 'Save changes' }).click();
  await expect(p.getByRole('status')).toContainText('Schedule saved: 0 created, 10 updated, 0 removed, 2 kept');
  expect(calls.find(c => c.url === '/airline-admin/schedules/11' && c.method === 'PUT')?.body).toMatchObject({ departureTime: '10:30', version: 4 });
});

test('M-3: deactivation shows the flights removed and kept before it runs', async ({ page: p }) => {
  const calls = await setup(p);
  await p.getByRole('button', { name: 'Deactivate RO381' }).click();
  const dialog = p.getByRole('dialog', { name: 'Confirm schedule change' });
  await expect(dialog.getByTestId('impact-removed')).toHaveText('10');
  await expect(dialog.getByTestId('impact-kept')).toHaveText('2');
  expect(calls.find(c => c.url === '/airline-admin/schedules/preview')?.body).toEqual({ scheduleId: 11, action: 'DEACTIVATE' });
  await dialog.getByRole('button', { name: 'Deactivate schedule' }).click();
  await expect(p.getByRole('status')).toContainText('Schedule deactivated: 0 created, 0 updated, 10 removed, 2 kept');
  expect(calls.filter(c => c.url === '/airline-admin/schedules/11/deactivate' && c.method === 'POST')).toHaveLength(1);
});

test('M-3: a rule refused by the server is shown and nothing is saved', async ({ page: p }) => {
  const calls = await setup(p, { previewError: 'Flight number RO381 is already used by another active schedule in the same period' });
  await p.getByRole('button', { name: /New schedule/ }).click();
  const editor = p.locator('form.admin-schedule-editor');
  await editor.getByLabel('Flight number').fill('RO381');
  await editor.getByLabel('Aircraft').selectOption('5');
  await select(p, /^Origin/).selectOption('1');
  await select(p, /^Destination/).selectOption('6');
  await editor.getByRole('button', { name: 'Review changes' }).click();
  await expect(p.getByRole('alert')).toContainText('already used by another active schedule');
  await expect(p.getByRole('dialog', { name: 'Confirm schedule change' })).toHaveCount(0);
  expect(writes(calls)).toEqual([]);
});

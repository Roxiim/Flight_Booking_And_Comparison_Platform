import { expect, test, type Page } from '@playwright/test';

// Check-in phase 4: the airline manifest shows the check-in (checked in, group, number, seat) and can be filtered by it;
// the airline sets the departure gate of its own segments.
const admin = { id: 3, firstName: 'Radu', lastName: 'Airline Admin', email: 'admin.tarom@example.test', role: 'AIRLINE_ADMIN', airlineId: 1, active: true, phoneNumber: null };
const airline = { id: 1, name: 'TAROM', code: 'RO', country: 'Romania', website: null, supportEmail: null };
const flight = { id: 40, flightNumber: 'RO951', origin: 'OTP', destination: 'CLJ', departureTime: '2027-03-01T15:00:00', status: 'SCHEDULED', owned: true,
  segments: [{ id: 400, sequenceNumber: 1, flightNumber: 'RO951', origin: 'OTP', destination: 'CLJ', departureTime: '2027-03-01T15:00:00', operatedByAirline: true, gate: null as string | null }] };
const row = (name: string, extra: object) => ({ passengerName: name, bookingReference: 'DEMO-CHECKIN-1', bookingStatus: 'CONFIRMED', flightId: 40, segmentId: 400, flightNumber: 'RO951',
  fromIata: 'OTP', toIata: 'CLJ', departureTime: '2027-03-01T15:00:00', seatNumber: null, seatCategory: null, seatPrice: null, paymentStatus: 'COMPLETED',
  personalItemIncluded: true, personalItemDimensions: null, baggageAndServices: [], checkedIn: false, boardingGroup: null, boardingSequence: null, ...extra });
const ana = row('Ana Popescu', { seatNumber: '05A', seatCategory: 'STANDARD', checkedIn: true, boardingGroup: 1, boardingSequence: 3 });
const mihai = row('Mihai Popescu', {});

type Calls = { url: string; method: string; body: any }[];

async function setup(p: Page, gateStatus = 200): Promise<Calls> {
  const calls: Calls = [];
  const json = (body: unknown, status = 200) => ({ status, contentType: 'application/json', body: JSON.stringify(body) });
  await p.route('**/api/v1/**', route => {
    const req = route.request(); const url = req.url().replace(/^.*\/api\/v1/, ''); const method = req.method(); const path = url.split('?')[0];
    const params = new URL(req.url()).searchParams;
    calls.push({ url, method, body: req.postDataJSON?.() ?? null });
    if (url.startsWith('/auth/login')) return route.fulfill(json({ accessToken: 'airline-token', user: admin }));
    if (url.startsWith('/airline-admin/dashboard')) return route.fulfill(json({ airline, statistics: { totalFlights: 1, upcomingFlights: 1, activeFlights: 1, cancelledFlights: 0, totalBookings: 1, passengerCount: 2 }, upcomingDepartures: [] }));
    if (path === '/airline-admin/flights/options') return route.fulfill(json(params.get('departure') === 'PAST' ? [] : [flight]));
    if (path === '/airline-admin/bookings') return route.fulfill(json({ statistics: { totalBookings: 1, confirmedBookings: 1, cancelledBookings: 0, pendingBookings: 0, passengerCount: 2 }, bookings: { content: [], totalElements: 0, totalPages: 0, page: 0, size: 20 } }));
    if (path === '/airline-admin/manifest') {
      const checked = params.get('checkedIn');
      const content = checked === 'true' ? [ana] : checked === 'false' ? [mihai] : [ana, mihai];
      return route.fulfill(json({ passengers: { content, totalElements: content.length, totalPages: 1, page: 0, size: 25 } }));
    }
    if (path === '/airline-admin/manifest/export') return route.fulfill({ status: 200, contentType: 'text/csv', body: 'Passenger\r\n' });
    if (path === '/airline-admin/flights/40/segments/400/gate' && method === 'PUT') {
      if (gateStatus !== 200) return route.fulfill(json({ status: gateStatus, error: 'Forbidden', code: 'ACCESS_DENIED', message: 'You do not have access to this resource', path }, gateStatus));
      flight.segments[0].gate = req.postDataJSON().gate;
      return route.fulfill(json({ segmentId: 400, gate: req.postDataJSON().gate }));
    }
    return route.fulfill(json([]));
  });
  await p.goto('/');
  await p.getByRole('button', { name: 'Log in' }).click();
  await p.getByLabel('Email address').fill(admin.email);
  await p.getByLabel('Password').fill('ValidPassword123!');
  await p.getByRole('button', { name: /Log in/ }).last().click();
  await expect(p.locator('.admin-side-nav')).toBeVisible();
  await p.locator('.admin-side-nav').getByRole('button', { name: 'Bookings', exact: true }).click();
  await p.getByRole('tab', { name: /Passenger manifest/ }).click();
  return calls;
}

test.beforeEach(() => { flight.segments[0].gate = null; });

test('the manifest shows checked in, group, number and seat, and can be filtered by check-in', async ({ page: p }) => {
  const calls = await setup(p);
  const table = p.locator('.admin-manifest-table');
  await expect(table.locator('thead')).toContainText('Checked in');
  await expect(table.locator('thead')).toContainText('Group');
  await expect(table.locator('thead')).toContainText('No.');
  const anaRow = table.locator('tr', { hasText: 'Ana Popescu' });
  await expect(anaRow.getByTestId('checked-in')).toHaveText('✓');
  await expect(anaRow.getByTestId('boarding-group')).toHaveText('1');
  await expect(anaRow.getByTestId('boarding-sequence')).toHaveText('3');
  await expect(anaRow).toContainText('05A');
  const mihaiRow = table.locator('tr', { hasText: 'Mihai Popescu' });
  await expect(mihaiRow.getByTestId('checked-in')).toHaveText('—');
  await expect(mihaiRow.getByTestId('boarding-group')).toHaveText('—');
  await expect(mihaiRow.getByTestId('boarding-sequence')).toHaveText('—');
  await expect(mihaiRow).toContainText('Unassigned');

  await p.locator('.admin-manifest-filters label').filter({ hasText: /^Check-in/ }).locator('select').selectOption('true');
  await p.locator('.admin-manifest-filters').getByRole('button', { name: /Apply/ }).click();
  await expect.poll(() => calls.some(c => c.url.startsWith('/airline-admin/manifest?') && c.url.includes('checkedIn=true'))).toBe(true);
  await expect(table.locator('tbody tr')).toHaveCount(1);
  await expect(table).not.toContainText('Mihai Popescu');
  await p.getByRole('button', { name: /Export CSV/ }).click();
  await expect.poll(() => calls.some(c => c.url.startsWith('/airline-admin/manifest/export?') && c.url.includes('checkedIn=true'))).toBe(true);
});

test('the airline sets the gate of its own segment from the manifest', async ({ page: p }) => {
  const calls = await setup(p);
  await p.locator('.admin-manifest-filters label').filter({ hasText: /^Flight/ }).locator('select').selectOption('40');
  const gates = p.getByTestId('segment-gates');
  await expect(gates).toContainText('RO951 · OTP → CLJ');
  await expect(gates).toContainText('Not set');
  const input = gates.getByLabel('Gate for RO951');
  await input.fill('b-12');
  await expect(input).toHaveValue('B-12');
  await gates.getByRole('button', { name: 'Save gate' }).click();
  await expect(gates).toContainText('Use 1 to 8 capital letters or digits');
  expect(calls.some(c => c.method === 'PUT')).toBe(false);

  await input.fill('b12');
  await expect(input).toHaveValue('B12');
  await gates.getByRole('button', { name: 'Save gate' }).click();
  await expect.poll(() => calls.find(c => c.url === '/airline-admin/flights/40/segments/400/gate' && c.method === 'PUT')?.body).toEqual({ gate: 'B12' });
  await expect(gates).toContainText('Gate B12 saved. Boarding passes show it now.');
  await expect(gates).toContainText('Current: B12');
});

test('a refused gate change shows a clear message', async ({ page: p }) => {
  await setup(p, 403);
  await p.locator('.admin-manifest-filters label').filter({ hasText: /^Flight/ }).locator('select').selectOption('40');
  const gates = p.getByTestId('segment-gates');
  await gates.getByLabel('Gate for RO951').fill('A1');
  await gates.getByRole('button', { name: 'Save gate' }).click();
  await expect(gates.getByRole('alert')).toContainText('You can only change the gate of flights your airline operates.');
  await expect(gates).not.toContainText('ACCESS_DENIED');
});

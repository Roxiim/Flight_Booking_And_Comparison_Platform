import { expect, test, type Page } from '@playwright/test';

// Check-in phase 4: the platform admin sees the check-in state and the boarding passes of a booking, read-only, without document data.
const admin = { id: 8, firstName: 'Platform', lastName: 'Admin', email: 'admin.platform@example.test', role: 'PLATFORM_ADMIN', airlineId: null, active: true, phoneNumber: null };
const booking = { id: 104, bookingReference: 'DEMO-CHECKIN-4', status: 'CONFIRMED', totalPrice: 190, currency: 'EUR', createdAt: '2026-12-02T10:00:00', customerName: 'Demo Customer', customerEmail: 'customer.demo@example.test', passengerCount: 2, paymentStatuses: ['COMPLETED'] };
const details = { booking, passengerNames: ['Ioana Stan', 'Dan Stan'], flights: [{ id: 1005, flightNumber: 'RO951', route: 'OTP → CLJ', departureTime: '2027-03-01T15:00:00', arrivalTime: '2027-03-01T16:00:00', airline: 'TAROM', fareName: 'Flex', priceAtBooking: 95 }], payments: [] };
const direction = (extra: object) => ({ bookingFlightId: 1005, direction: 'OUTBOUND', flightId: 40, origin: 'OTP', destination: 'CLJ', departureLocal: '2027-03-01T15:00:00', opensAt: '2027-02-28T13:00:00Z', closesAt: '2027-03-01T12:00:00Z', opensAtLocal: '2027-02-28T15:00:00', closesAtLocal: '2027-03-01T14:00:00', priorityWindow: false, status: 'COMPLETED', blockedReason: 'ALREADY_CHECKED_IN', checkinId: 504, ...extra });
const directions = [direction({}), direction({ bookingFlightId: 1006, direction: 'RETURN', origin: 'CLJ', destination: 'OTP', departureLocal: '2027-03-10T18:00:00', status: 'NOT_OPEN', blockedReason: 'NOT_OPEN_YET', checkinId: null, opensAtLocal: '2027-03-09T18:00:00' })];
// A 1×1 PNG: the API sends the QR, the platform admin panel must not show it (§19, deviation 4).
const QR = 'data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==';
const pass = (id: number, name: string, seat: string, sequence: number) => ({ id, bookingReference: 'DEMO-CHECKIN-4', passengerId: id, passengerName: name, segmentId: 400, flightNumber: 'RO951', origin: 'OTP', destination: 'CLJ', date: '2027-03-01', departureLocal: '2027-03-01T15:00:00', seat, boardingTime: '2027-03-01T14:20:00', gate: 'G21', group: 2, sequence, status: 'VALID', qrPngDataUri: QR });

type Calls = { url: string; method: string }[];

async function setup(p: Page): Promise<Calls> {
  const calls: Calls = [];
  const json = (body: unknown, status = 200) => ({ status, contentType: 'application/json', body: JSON.stringify(body) });
  await p.route('**/api/v1/**', route => {
    const req = route.request(); const url = req.url().replace(/^.*\/api\/v1/, ''); const path = url.split('?')[0];
    calls.push({ url, method: req.method() });
    if (url.startsWith('/auth/login')) return route.fulfill(json({ accessToken: 'admin-token', user: admin }));
    if (url.startsWith('/platform-admin/dashboard')) return route.fulfill(json({ users: 2, airlines: 1, flights: 1, upcomingFlights: 1, bookings: 1, passengers: 2, completedRevenue: [], recentBookings: [booking] }));
    if (path === '/platform-admin/bookings/104') return route.fulfill(json(details));
    if (path === '/bookings/104/checkin') return route.fulfill(json(directions));
    if (path === '/checkins/504/boarding-passes') return route.fulfill(json([pass(1, 'Ioana Stan', '12A', 1), pass(2, 'Dan Stan', '12B', 2)]));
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

test('the booking detail shows the check-in and boarding passes read-only, without document data', async ({ page: p }) => {
  const calls = await setup(p);
  await p.locator('tr', { hasText: 'DEMO-CHECKIN-4' }).getByRole('button').first().click();
  const modal = p.locator('.platform-booking-modal');
  const checkin = modal.getByTestId('admin-checkin');
  await expect(checkin.getByRole('heading', { name: 'Online check-in' })).toBeVisible();
  await expect(checkin.getByTestId('admin-checkin-1005')).toContainText('OUTBOUND · OTP → CLJ');
  await expect(checkin.getByTestId('admin-checkin-1005')).toContainText('Checked in');
  await expect(checkin.getByTestId('admin-checkin-1006')).toContainText('Not open yet');
  await expect(checkin.getByTestId('boarding-pass')).toHaveCount(2);
  await expect(checkin.getByTestId('boarding-pass').first()).toContainText('12A');
  await expect(checkin.getByTestId('boarding-pass').first()).toContainText('G21');
  await expect(checkin).toContainText('Read-only');
  await expect(checkin.locator('img')).toHaveCount(0);
  await expect(checkin).not.toContainText(/QR/i);
  await expect(checkin.getByTestId('boarding-pass').first()).toContainText('RO951');
  await expect(checkin.getByTestId('boarding-pass').first()).toContainText('14:20');
  await expect(checkin.getByRole('button')).toHaveCount(0);
  await expect(checkin).not.toContainText(/passport|document number|expiry/i);
  expect(calls.filter(c => c.method !== 'GET' && !c.url.startsWith('/auth/'))).toEqual([]);
});

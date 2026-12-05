import { expect, test } from '@playwright/test';

// Audit 02 / P-09 (DD-3): flights generated from a recurring schedule are cancelled, never deleted.
const admin = { id: 8, firstName: 'Platform', lastName: 'Admin', email: 'admin.platform@example.test', role: 'PLATFORM_ADMIN', active: true };
const airport = (id: number, code: string) => ({ id, name: code + ' Airport', iataCode: code, city: code, country: 'RO' });
const flight = (id: number, number: string, scheduleGenerated: boolean) => ({
  id, airlineId: 1, airlineName: 'TAROM', aircraftId: 1, aircraftModel: 'A320', flightNumber: number,
  origin: airport(1, 'OTP'), destination: airport(2, 'CLJ'), departureTime: '2030-06-10T08:00:00', arrivalTime: '2030-06-10T09:00:00',
  numberOfStops: 0, status: 'SCHEDULED', itineraryComplete: true, totalDurationMinutes: 60,
  segments: [{ id: id * 10, sequenceNumber: 1, airlineId: 1, airlineName: 'TAROM', aircraftId: 1, aircraftModel: 'A320', flightNumber: number,
    origin: airport(1, 'OTP'), destination: airport(2, 'CLJ'), departureTime: '2030-06-10T08:00:00', arrivalTime: '2030-06-10T09:00:00', durationMinutes: 60, layoverAfterMinutes: null }],
  fares: [{ id: id * 100, flightId: id, fareName: 'Base ticket', price: 90, currency: 'EUR' }], services: [], scheduleGenerated,
});
const flights = [flight(1, 'RO101', true), flight(2, 'RO999', false)];

test('Delete is offered only for manually created flights', async ({ page }) => {
  await page.route('**/api/v1/auth/login', route => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ accessToken: 'admin-token', user: admin }) }));
  await page.route('**/api/v1/platform-admin/dashboard', route => route.fulfill({ status: 200, contentType: 'application/json',
    body: JSON.stringify({ users: 1, airlines: 1, flights: 2, upcomingFlights: 2, bookings: 0, passengers: 0, completedRevenue: [], recentBookings: [] }) }));
  await page.route('**/api/v1/airlines', route => route.fulfill({ status: 200, contentType: 'application/json', body: '[]' }));
  await page.route('**/api/v1/airports', route => route.fulfill({ status: 200, contentType: 'application/json', body: '[]' }));
  await page.route('**/api/v1/aircraft', route => route.fulfill({ status: 200, contentType: 'application/json', body: '[]' }));
  await page.route('**/api/v1/platform-admin/flights?**', route => route.fulfill({ status: 200, contentType: 'application/json',
    body: JSON.stringify({ flights: { content: flights, page: 0, size: 20, totalElements: 2, totalPages: 1, first: true, last: true } }) }));
  await page.route('**/api/v1/platform-admin/flights/1', route => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(flights[0]) }));
  await page.goto('/');
  await page.getByRole('button', { name: 'Log in' }).click();
  await page.getByLabel('Email address').fill(admin.email);
  await page.getByLabel('Password').fill('ValidPassword123!');
  await page.getByRole('button', { name: /Log in/ }).last().click();
  await page.locator('.platform-navigation').getByText('Flights', { exact: true }).click();

  const generated = page.locator('tr', { hasText: 'RO101' });
  const manual = page.locator('tr', { hasText: 'RO999' });
  await expect(generated).toBeVisible();
  await expect(generated.getByTitle(/Delete/)).toHaveCount(0);
  await expect(generated).toContainText('Recurring schedule');
  await expect(manual.getByTitle(/Delete/)).toHaveCount(1);

  await generated.getByRole('button', { name: 'View' }).click();
  await expect(page.locator('.admin-detail-modal')).toBeVisible();
  await expect(page.locator('.admin-detail-modal').getByRole('button', { name: /Delete/ })).toHaveCount(0);
  await expect(page.locator('.admin-detail-modal').getByRole('button', { name: /Cancel flight/ })).toBeVisible();
});

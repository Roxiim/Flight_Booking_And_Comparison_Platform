import { expect, test, type Page } from '@playwright/test';

// Audit 01 (customer), group 5: C-08, C-09, C-10, C-11, C-12, T-D3 (compare) and T-D2 (profile).
const airports = [
  { id: 2, name: 'Cluj International Airport', iataCode: 'CLJ', city: 'Cluj-Napoca', country: 'Romania' },
  { id: 3, name: 'Barcelona El Prat Airport', iataCode: 'BCN', city: 'Barcelona', country: 'Spain' },
];
const fare = (id: number, price: number, refundAllowed = false) => ({ fareId: id, fareName: 'Base ticket', pricePerPassenger: price, totalPrice: price, currency: 'EUR', cabinClass: 'ECONOMY', personalItemIncluded: true, personalItemLengthCm: 40, personalItemWidthCm: 30, personalItemHeightCm: 20, cabinBagIncluded: false, checkedBagsIncluded: 0, checkedBagWeightKg: null, changesAllowed: false, refundAllowed, includedServices: [] });
const itinerary = (id: number, price: number, hour: number, refundAllowed = false) => ({
  itineraryId: id, airline: { id: 2, name: 'Demo Air', code: 'DA' }, airlineLogoUrl: null, origin: airports[0], destination: airports[1],
  departureTime: `2030-06-10T${String(hour).padStart(2, '0')}:00:00`, arrivalTime: `2030-06-10T${String(hour + 2).padStart(2, '0')}:00:00`,
  totalDurationMinutes: 120, numberOfStops: 0,
  segments: [{ id: id * 10 + 1, sequenceNumber: 1, airline: { id: 2, name: 'Demo Air', code: 'DA' }, flightNumber: `DA${id}`, origin: airports[0], destination: airports[1], departureTime: `2030-06-10T${String(hour).padStart(2, '0')}:00:00`, arrivalTime: `2030-06-10T${String(hour + 2).padStart(2, '0')}:00:00`, durationMinutes: 120, services: [] }],
  layovers: [], fares: [fare(id * 10, price, refundAllowed)], lowestPricePerPassenger: price, lowestTotalPrice: price, currency: 'EUR', passengerCount: 1, availableSeats: 4,
  cabinAvailability: [{ cabinClass: 'ECONOMY', availableSeats: 4 }],
});
const flights = [itinerary(31, 100, 8), itinerary(32, 140, 10, true), itinerary(33, 90, 12), itinerary(34, 120, 14), itinerary(35, 160, 16)];
const user = { id: 90, firstName: 'Test', lastName: 'Customer', email: 'customer.audit@example.test', role: 'CUSTOMER', phoneNumber: '+40721234567' };
const summary = (over: Record<string, unknown>) => ({ id: 1, userId: 90, bookingReference: 'REF0001', status: 'CONFIRMED', totalPrice: 107, currency: 'EUR', createdAt: '2026-12-01T10:00:00', expiresAt: null, cancellable: false, cancellationBlockedReason: null, originIataCode: 'CLJ', destinationIataCode: 'BCN', firstDepartureTime: '2030-06-10T08:00:00', roundTrip: false, cancelledByAirline: false, ...over });
const details = (booking: Record<string, unknown>, payments: Record<string, unknown>[] = []) => ({ booking, passengers: [{ id: 1, firstName: 'Ana', lastName: 'Popescu' }], flights: [], payments, tickets: [] });

async function mockCommon(page: Page) {
  await page.route('**/api/v1/auth/login', route => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ accessToken: 'token-1', user }) }));
  await page.route('**/api/v1/airports', route => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(airports) }));
  await page.route('**/api/v1/flights/calendar**', route => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ days: [], cheapestDate: null }) }));
  await page.route('**/api/v1/flights/search**', route => route.fulfill({ status: 200, contentType: 'application/json',
    body: JSON.stringify({ outbound: { content: flights, totalElements: flights.length, totalPages: 1, number: 0, size: 10 }, facets: { airlines: [], stops: [0], cabinClasses: ['ECONOMY'], baggageIncludedAvailable: false } }) }));
  await page.route('**/api/v1/flights/recommendations', route => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ recommendations: [], scoringFormula: 'test' }) }));
}

async function login(page: Page) {
  await page.goto('/');
  await page.getByRole('button', { name: 'Log in' }).click();
  await page.getByLabel('Email address').fill(user.email);
  await page.getByLabel('Password').fill('ValidPassword123!');
  await page.getByRole('button', { name: /Log in/ }).last().click();
  await expect.poll(() => page.evaluate(() => sessionStorage.getItem('wayfarer_token'))).toBe('token-1');
}

async function search(page: Page) {
  await page.getByRole('button', { name: 'One way' }).click();
  await page.getByRole('textbox', { name: 'Origin airport' }).fill('CLJ');
  await page.getByRole('textbox', { name: 'Destination airport' }).fill('BCN');
  await page.getByRole('button', { name: 'Search flights' }).click();
  await expect(page.getByRole('button', { name: /Choose flight/ }).first()).toBeVisible();
}

async function toSeatStep(page: Page) {
  await page.route('**/api/v1/flights/31/segments/311/seats', route => route.fulfill({ status: 200, contentType: 'application/json',
    body: JSON.stringify({ aircraftId: 30, aircraftModel: 'Demo', aisleAfterColumns: 'C', seats: [{ aircraftSeatId: 3001, aircraftId: 30, seatNumber: '02A', cabinClass: 'ECONOMY', seatType: 'WINDOW', available: true, rowNumber: 2, seatColumn: 'A', category: 'FRONT_ROW', additionalPrice: 12 }] }) }));
  await page.route('**/api/v1/flights/31/addons', route => route.fulfill({ status: 200, contentType: 'application/json',
    body: JSON.stringify([{ addonId: 4, name: 'In-flight meal', description: 'Hot meal', type: 'SERVICE', baggageWeightKg: null, price: 12, currency: 'EUR' }]) }));
  await page.getByRole('button', { name: /Choose flight/ }).first().click();
  await page.locator('input[name="first-0"]').fill('Ana');
  await page.locator('input[name="last-0"]').fill('Popescu');
  await page.locator('input[name="dob-0"]').fill('1991-01-01');
  await page.locator('input[name="phone-0"]').fill('+40 721 234 567');
  await page.getByRole('button', { name: 'Continue' }).click();
  await expect(page.getByRole('heading', { name: 'Make it a little easier' })).toBeVisible();
  await page.getByRole('button', { name: 'Continue' }).click();
  await page.getByRole('button', { name: /02A/ }).click();
}

test('C-08/C-11/C-12: trip cards show route, date, cancellation rules and split upcoming from past', async ({ page }) => {
  await mockCommon(page);
  const bookings = [
    summary({ id: 1, bookingReference: 'NONREF01', cancellable: false, cancellationBlockedReason: 'NON_REFUNDABLE_FARE' }),
    summary({ id: 2, bookingReference: 'PENDING2', status: 'PENDING', cancellable: true, expiresAt: '2030-01-01T10:15:00', roundTrip: true }),
    summary({ id: 3, bookingReference: 'AIRLINE3', status: 'CANCELLED', cancellable: false, cancellationBlockedReason: 'NOT_ACTIVE', cancelledByAirline: true }),
  ];
  await page.route('**/api/v1/bookings', route => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(bookings) }));
  await login(page);
  await page.getByRole('button', { name: /trips/i }).first().click();

  const nonRefundable = page.locator('article.booking-card', { hasText: 'NONREF01' });
  await expect(nonRefundable).toContainText('CLJ → BCN');
  await expect(nonRefundable).toContainText('Non-refundable fare');
  await expect(nonRefundable.getByRole('button', { name: 'Cancel' })).toHaveCount(0);
  const pending = page.locator('article.booking-card', { hasText: 'PENDING2' });
  await expect(pending.getByRole('button', { name: 'Cancel' })).toHaveCount(1);
  await expect(pending).toContainText('Round trip');
  await expect(page.locator('article.booking-card', { hasText: 'AIRLINE3' })).toHaveCount(0);

  await page.getByRole('tab', { name: /Past & cancelled/ }).click();
  const airline = page.locator('article.booking-card', { hasText: 'AIRLINE3' });
  await expect(airline).toContainText('Cancelled by airline');
  await expect(page.locator('article.booking-card', { hasText: 'NONREF01' })).toHaveCount(0);
});

test('C-09: the add-ons step shows the server price breakdown before the booking is created', async ({ page }) => {
  await mockCommon(page);
  let quoted = 0;
  await page.route('**/api/v1/bookings/quote', route => { quoted++; return route.fulfill({ status: 200, contentType: 'application/json',
    body: JSON.stringify({ currency: 'EUR', total: 124, lines: [
      { kind: 'FARE', label: 'Base ticket CLJ→BCN × 1', flightId: 31, passengerIndex: null, amount: 100 },
      { kind: 'SEAT', label: 'Seat 02A · DA31', flightId: 31, passengerIndex: 0, amount: 12 },
      { kind: 'ADDON', label: 'In-flight meal', flightId: 31, passengerIndex: 0, amount: 12 }] }) }); });
  await login(page);
  await search(page);
  await toSeatStep(page);

  const panel = page.locator('.price-panel');
  await expect(panel).toContainText('Seat 02A');
  await expect(panel).toContainText('In-flight meal');
  await expect(panel.locator('.quote-total')).toContainText('124');
  expect(quoted).toBeGreaterThan(0);
});

test('C-10/C-11: a held booking shows a countdown and an expired hold says so', async ({ page }) => {
  await mockCommon(page);
  const heldUntil = new Date(Date.now() + 2 * 60_000);
  const local = new Date(heldUntil.getTime() - heldUntil.getTimezoneOffset() * 60_000).toISOString().slice(0, 19);
  let status = 'PENDING';
  await page.route('**/api/v1/bookings/quote', route => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ currency: 'EUR', total: 112, lines: [] }) }));
  await page.route('**/api/v1/bookings', route => route.fulfill({ status: 201, contentType: 'application/json', body: JSON.stringify(summary({ id: 7, status: 'PENDING', expiresAt: local })) }));
  await page.route('**/api/v1/bookings/7', route => route.fulfill({ status: 200, contentType: 'application/json',
    body: JSON.stringify(details(summary({ id: 7, status, expiresAt: status === 'PENDING' ? local : null }))) }));
  await login(page);
  await search(page);
  await toSeatStep(page);
  await page.getByRole('button', { name: /Create booking/ }).click();

  await expect(page.getByRole('timer')).toHaveText(/[12]:[0-5]\d/);

  status = 'EXPIRED';
  await page.route('**/api/v1/bookings', route => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify([summary({ id: 7, status: 'EXPIRED', cancellationBlockedReason: 'NOT_ACTIVE' })]) }));
  await page.getByRole('button', { name: /trips/i }).first().click();
  // The booking just created stays selected, so its details modal opens on top of the trips list.
  if (await page.locator('.details-modal .modal-close').isVisible()) await page.locator('.details-modal .modal-close').click();
  await page.getByRole('tab', { name: /Past & cancelled/ }).click();
  await page.locator('article.booking-card', { hasText: 'REF0001' }).getByRole('button', { name: /View details/ }).click();
  await expect(page.locator('.details-modal')).toContainText('Your hold has expired');
});

test('T-D3: up to four itineraries can be compared side by side', async ({ page }) => {
  await mockCommon(page);
  let compareUrl = '';
  await page.route('**/api/v1/flights/compare**', route => { compareUrl = route.request().url(); return route.fulfill({ status: 200, contentType: 'application/json',
    body: JSON.stringify({ itineraries: [flights[0], flights[1]], comparisonBasis: 'test' }) }); });
  await login(page);
  await search(page);

  const boxes = page.getByRole('checkbox', { name: /Compare/ });
  await expect(boxes).toHaveCount(5);
  for (let i = 0; i < 4; i++) await boxes.nth(i).check();
  await expect(boxes.nth(4)).toBeDisabled();
  await boxes.nth(2).uncheck(); await boxes.nth(3).uncheck();
  await page.getByRole('button', { name: /Compare 2 flights/ }).click();

  await expect.poll(() => compareUrl).toContain('ids=31%2C32');
  const table = page.getByRole('table', { name: /Flight comparison/ });
  await expect(table).toContainText('DA31');
  await expect(table).toContainText('DA32');
  await expect(table).toContainText('Refundable');
});

test('T-D2: the customer edits their profile and a changed email re-issues the session token', async ({ page }) => {
  await mockCommon(page);
  let putBody: any = null;
  await page.route('**/api/v1/users/me', route => {
    if (route.request().method() === 'PUT') {
      putBody = route.request().postDataJSON();
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ accessToken: 'token-2', tokenType: 'Bearer', expiresInSeconds: 1800, user: { ...user, email: putBody.email, firstName: putBody.firstName } }) });
    }
    return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(user) });
  });
  await login(page);
  await page.locator('.profile-button').click();
  await page.getByRole('button', { name: 'My profile' }).click();

  await expect(page.getByLabel('Email')).toHaveValue(user.email);
  await page.getByLabel('First name').fill('Renamed');
  await page.getByLabel('Email').fill('renamed@example.test');
  await page.getByLabel('Current password').fill('ValidPassword123!');
  await page.getByRole('button', { name: 'Save profile' }).click();

  await expect(page.getByText('Profile saved')).toBeVisible();
  expect(putBody).toMatchObject({ firstName: 'Renamed', email: 'renamed@example.test', currentPassword: 'ValidPassword123!' });
  await expect.poll(() => page.evaluate(() => sessionStorage.getItem('wayfarer_token'))).toBe('token-2');
  await expect.poll(() => page.evaluate(() => JSON.parse(sessionStorage.getItem('wayfarer_user') || '{}').email)).toBe('renamed@example.test');
});

test('C-08: fare terms are visible when choosing a flight', async ({ page }) => {
  await mockCommon(page);
  await login(page);
  await search(page);
  await expect(page.locator('article.flight-card').nth(0)).toContainText('Non-refundable');
  await expect(page.locator('article.flight-card').nth(1)).toContainText('Refundable');
});

test('a pending booking can be paid later from My trips while its hold is active', async ({ page }) => {
  await mockCommon(page);
  const inTenMinutes = new Date(Date.now() + 10 * 60_000);
  const holdUntil = new Date(inTenMinutes.getTime() - inTenMinutes.getTimezoneOffset() * 60_000).toISOString().slice(0, 19);
  let status = 'PENDING';
  const bookings = [
    summary({ id: 8, bookingReference: 'PAYLATER', status: 'PENDING', cancellable: true, expiresAt: holdUntil }),
    summary({ id: 9, bookingReference: 'OVERDUE9', status: 'PENDING', cancellable: true, expiresAt: '2020-01-01T10:00:00' }),
  ];
  await page.route('**/api/v1/bookings', route => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(bookings) }));
  await page.route('**/api/v1/bookings/8', route => route.fulfill({ status: 200, contentType: 'application/json',
    body: JSON.stringify(details(summary({ id: 8, bookingReference: 'PAYLATER', status, expiresAt: status === 'PENDING' ? holdUntil : null }))) }));
  let paid = false;
  await page.route('**/api/v1/bookings/8/payments', route => route.fulfill({ status: 201, contentType: 'application/json', body: JSON.stringify({ id: 80, status: 'PENDING' }) }));
  await page.route('**/api/v1/payments/80/simulate', route => { paid = true; status = 'CONFIRMED';
    return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ payment: { status: 'COMPLETED' }, booking: summary({ id: 8, status: 'CONFIRMED' }) }) }); });
  await login(page);
  await page.getByRole('button', { name: /trips/i }).first().click();

  await expect(page.locator('article.booking-card', { hasText: 'OVERDUE9' }).getByRole('button', { name: 'Complete payment' })).toHaveCount(0);
  await page.locator('article.booking-card', { hasText: 'PAYLATER' }).getByRole('button', { name: 'Complete payment' }).click();

  await expect(page.getByRole('timer')).toHaveText(/\d:[0-5]\d/);
  await page.getByRole('button', { name: /Simulate successful payment/ }).click();
  await expect.poll(() => paid).toBe(true);
  await expect(page.getByText('You’re going places.')).toBeVisible();
});

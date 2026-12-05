import { expect, test, type Page } from '@playwright/test';

// Priority Boarding makes a standard seat free (docs/features/checkin-design.md, D-CI-2).
// Add-ons come before the seat map, the seat step explains the rule and offers a shortcut button,
// and every price shown comes from the backend (seat map fields and /bookings/quote).
const airports = [
  { id: 2, name: 'Cluj International Airport', iataCode: 'CLJ', city: 'Cluj-Napoca', country: 'Romania', countryCode: 'RO' },
  { id: 3, name: 'Barcelona El Prat Airport', iataCode: 'BCN', city: 'Barcelona', country: 'Spain', countryCode: 'ES' },
];
const segment = { id: 301, sequenceNumber: 1, airline: { id: 2, name: 'Demo Air', code: 'DA' }, flightNumber: 'DA301', origin: airports[0], destination: airports[1], departureTime: '2030-06-10T08:00:00', arrivalTime: '2030-06-10T10:00:00', durationMinutes: 120, services: [] };
const itinerary = {
  itineraryId: 31, airline: { id: 2, name: 'Demo Air', code: 'DA' }, airlineLogoUrl: null, origin: airports[0], destination: airports[1],
  departureTime: '2030-06-10T08:00:00', arrivalTime: '2030-06-10T10:00:00', totalDurationMinutes: 120, numberOfStops: 0, segments: [segment], layovers: [],
  fares: [{ fareId: 301, fareName: 'Base ticket', pricePerPassenger: 100, totalPrice: 200, currency: 'EUR', cabinClass: 'ECONOMY', personalItemIncluded: true, personalItemLengthCm: 40, personalItemWidthCm: 30, personalItemHeightCm: 20, cabinBagIncluded: false, checkedBagsIncluded: 0, checkedBagWeightKg: null, changesAllowed: false, refundAllowed: false, includedServices: [] }],
  lowestPricePerPassenger: 100, lowestTotalPrice: 200, currency: 'EUR', passengerCount: 2, availableSeats: 2, cabinAvailability: [{ cabinClass: 'ECONOMY', availableSeats: 2 }],
};
const seat = (id: number, number: string, column: string, category: string, surcharge: number) => ({
  aircraftSeatId: id, aircraftId: 30, seatNumber: number, cabinClass: 'ECONOMY', seatType: 'WINDOW', available: true, rowNumber: 4, seatColumn: column,
  category, additionalPrice: surcharge, price: 8 + surcharge, surcharge, priorityPrice: surcharge,
});
const PRIORITY = { addonId: 77, name: 'Priority boarding', description: 'Board first', type: 'SERVICE', baggageWeightKg: null, price: 12, currency: 'EUR', code: 'PRIORITY_BOARDING' };

type Spy = { seatMapCalls: number; quoteBodies: any[]; bookingBody: any };

async function openBooking(page: Page): Promise<Spy> {
  const spy: Spy = { seatMapCalls: 0, quoteBodies: [], bookingBody: null };
  await page.addInitScript(() => {
    sessionStorage.setItem('wayfarer_token', 'playwright-test-token');
    sessionStorage.setItem('wayfarer_user', JSON.stringify({ id: 90, firstName: 'Test', lastName: 'Customer', email: 'customer.audit@example.test', role: 'CUSTOMER' }));
  });
  await page.route('**/api/v1/airports', route => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(airports) }));
  await page.route('**/api/v1/flights/calendar**', route => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ days: [], cheapestDate: null }) }));
  await page.route('**/api/v1/flights/search**', route => route.fulfill({ status: 200, contentType: 'application/json',
    body: JSON.stringify({ outbound: { content: [itinerary], totalElements: 1, totalPages: 1, number: 0, size: 10 }, facets: { airlines: [], stops: [0], cabinClasses: ['ECONOMY'], baggageIncludedAvailable: false } }) }));
  await page.route('**/api/v1/flights/recommendations', route => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ recommendations: [], scoringFormula: 'test' }) }));
  await page.route('**/api/v1/flights/31/segments/301/seats', route => {
    spy.seatMapCalls++;
    return route.fulfill({ status: 200, contentType: 'application/json',
      body: JSON.stringify({ aircraftId: 30, aircraftModel: 'Demo narrow-body', aisleAfterColumns: 'C', seats: [seat(3001, '04A', 'A', 'STANDARD', 0), seat(3002, '04B', 'B', 'EXTRA_LEGROOM', 17)] }) });
  });
  await page.route('**/api/v1/flights/31/addons', route => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify([PRIORITY]) }));
  // The mocked backend echoes what it was asked to price, so the panel shows exactly the backend lines.
  await page.route('**/api/v1/bookings/quote', route => {
    const body = route.request().postDataJSON();
    spy.quoteBodies.push(body);
    const flight = body.itineraries[0];
    const lines = [{ kind: 'FARE', label: 'Base ticket CLJ→BCN × 2', flightId: 31, passengerIndex: null, amount: 200 }];
    for (const a of flight.addons) lines.push({ kind: 'ADDON', label: 'Priority boarding', flightId: 31, passengerIndex: a.passengerIndex, amount: 12 });
    for (const s of flight.segments.flatMap((x: any) => x.seats)) lines.push({ kind: 'SEAT', label: `Seat ${s.aircraftSeatId === 3002 ? '04B' : '04A'}`, flightId: 31, passengerIndex: s.passengerIndex, amount: 5 });
    return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ currency: 'EUR', lines, total: lines.reduce((t, l) => t + l.amount, 0) }) });
  });
  await page.route('**/api/v1/bookings', route => {
    if (route.request().method() !== 'POST') return route.fulfill({ status: 200, contentType: 'application/json', body: '[]' });
    spy.bookingBody = route.request().postDataJSON();
    return route.fulfill({ status: 422, contentType: 'application/json', body: JSON.stringify({ message: 'stop here' }) });
  });

  await page.goto('/');
  await page.getByRole('button', { name: 'One way' }).click();
  await page.getByRole('textbox', { name: 'Origin airport' }).fill('CLJ');
  await page.getByRole('textbox', { name: 'Destination airport' }).fill('BCN');
  await page.locator('.traveller-control select').selectOption('2');
  await page.getByRole('button', { name: 'Search flights' }).click();
  await page.getByRole('button', { name: /Choose flight/ }).click();
  for (let i = 0; i < 2; i++) {
    await page.locator(`input[name="first-${i}"]`).fill(`Traveller${i}`);
    await page.locator(`input[name="last-${i}"]`).fill('Tester');
    await page.locator(`input[name="dob-${i}"]`).fill('1991-01-01');
    await page.locator(`input[name="phone-${i}"]`).fill('+40 721 234 567');
  }
  await page.getByRole('button', { name: 'Continue' }).click();
  // Add-ons (with Priority Boarding) come before the seats, so seat prices are right from the start.
  await expect(page.getByRole('heading', { name: 'Make it a little easier' })).toBeVisible();
  return spy;
}

async function toSeats(page: Page) {
  await page.getByRole('button', { name: 'Continue' }).click();
  await expect(page.getByRole('heading', { name: 'Choose seats (optional)' })).toBeVisible();
}

const travellerMap = (page: Page, index: number) => page.locator('.seat-passenger').nth(index);

test('without Priority Boarding the seat step says seats are paid and the map shows full prices', async ({ page }) => {
  await openBooking(page);
  await toSeats(page);

  const notice = page.getByTestId('priority-notice-31');
  await expect(notice).toContainText('Seat selection is paid. With Priority Boarding, standard seats are free (you only pay the surcharge for special seats).');
  await expect(notice.getByRole('button', { name: 'Add Priority Boarding' })).toBeVisible();
  for (const i of [0, 1]) {
    await expect(travellerMap(page, i).getByRole('button', { name: /04A/ })).toHaveAttribute('aria-label', /€8(\.00)?,/);
    await expect(travellerMap(page, i).getByRole('button', { name: /04B/ })).toHaveAttribute('aria-label', /€25(\.00)?,/);
  }
  // The price panel is visible on the seat step and shows the backend quote, seats included.
  await travellerMap(page, 0).getByRole('button', { name: /04B/ }).click();
  await expect(page.locator('.quote-breakdown')).toContainText('Seat 04B');
});

test('the Add Priority Boarding button adds it for every traveller, reloads the seat map and the prices', async ({ page }) => {
  const spy = await openBooking(page);
  await toSeats(page);
  const callsBefore = spy.seatMapCalls;

  await page.getByTestId('priority-notice-31').getByRole('button', { name: 'Add Priority Boarding' }).click();

  const notice = page.getByTestId('priority-notice-31');
  await expect(notice).toContainText('Priority Boarding: standard seats included');
  await expect(notice.getByRole('button', { name: 'Add Priority Boarding' })).toHaveCount(0);
  await expect.poll(() => spy.seatMapCalls).toBeGreaterThan(callsBefore);
  for (const i of [0, 1]) {
    await expect(travellerMap(page, i).getByRole('button', { name: /04A/ })).toHaveAttribute('aria-label', /Included,/);
    await expect(travellerMap(page, i).getByRole('button', { name: /04B/ })).toHaveAttribute('aria-label', /€17(\.00)?,/);
  }
  await expect.poll(() => spy.quoteBodies.at(-1)?.itineraries[0].addons.length).toBe(2);
  await expect(page.locator('.quote-breakdown')).toContainText('Priority boarding');

  await travellerMap(page, 0).getByRole('button', { name: /04A/ }).click();
  await expect(travellerMap(page, 0).locator('.selected-seat-summary')).toContainText('Included');
  await page.getByRole('button', { name: /Create booking/ }).click();
  await expect.poll(() => spy.bookingBody).not.toBeNull();
  expect(spy.bookingBody.itineraries[0].addons).toEqual([
    { addonId: 77, passengerIndex: 0, quantity: 1 },
    { addonId: 77, passengerIndex: 1, quantity: 1 },
  ]);
  expect(spy.bookingBody.itineraries[0].segments).toEqual([{ segmentId: 301, seats: [{ passengerIndex: 0, aircraftSeatId: 3001 }] }]);
});

test('one traveller with Priority Boarding and one without see different seat prices in the same booking', async ({ page }) => {
  const spy = await openBooking(page);
  // Priority for traveller 1 only, chosen on the add-ons step before any seat.
  await page.locator('.addon-traveller').nth(0).getByRole('checkbox', { name: /Priority boarding/ }).check();
  await expect(page.locator('.addon-traveller').nth(0)).toContainText('free standard seat');
  await toSeats(page);

  const notice = page.getByTestId('priority-notice-31');
  await expect(notice).toContainText('Seat selection is paid.');
  await expect(notice).toContainText('Standard seats are free for Traveller 1 (Priority Boarding); Traveller 2 pays the full seat price.');
  await expect(travellerMap(page, 0)).toContainText('Priority Boarding · standard seat included');
  await expect(travellerMap(page, 0).getByRole('button', { name: /04A/ })).toHaveAttribute('aria-label', /Included,/);
  await expect(travellerMap(page, 0).getByRole('button', { name: /04B/ })).toHaveAttribute('aria-label', /€17(\.00)?,/);
  await expect(travellerMap(page, 1).getByRole('button', { name: /04A/ })).toHaveAttribute('aria-label', /€8(\.00)?,/);
  await expect(travellerMap(page, 1).getByRole('button', { name: /04B/ })).toHaveAttribute('aria-label', /€25(\.00)?,/);

  // Removing it again (back on the add-ons step) reloads the map and the full price returns.
  const callsBefore = spy.seatMapCalls;
  await page.getByRole('button', { name: 'Back' }).click();
  await page.locator('.addon-traveller').nth(0).getByRole('checkbox', { name: /Priority boarding/ }).uncheck();
  await expect.poll(() => spy.seatMapCalls).toBeGreaterThan(callsBefore);
  await toSeats(page);
  await expect(travellerMap(page, 0).getByRole('button', { name: /04A/ })).toHaveAttribute('aria-label', /€8(\.00)?,/);
  await expect(page.getByTestId('priority-notice-31').getByRole('button', { name: 'Add Priority Boarding' })).toBeVisible();
});

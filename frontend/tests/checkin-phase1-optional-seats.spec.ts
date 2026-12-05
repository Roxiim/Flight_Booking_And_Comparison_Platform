import { expect, test } from '@playwright/test';

// Check-in phase 1 (docs/features/checkin-design.md): seats are optional and every seat shows its full price.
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

async function openSeatStep(page: import('@playwright/test').Page, onBooking: (body: any) => void) {
  await page.addInitScript(() => {
    sessionStorage.setItem('wayfarer_token', 'playwright-test-token');
    sessionStorage.setItem('wayfarer_user', JSON.stringify({ id: 90, firstName: 'Test', lastName: 'Customer', email: 'customer.audit@example.test', role: 'CUSTOMER' }));
  });
  await page.route('**/api/v1/airports', route => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(airports) }));
  await page.route('**/api/v1/flights/calendar**', route => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ days: [], cheapestDate: null }) }));
  await page.route('**/api/v1/flights/search**', route => route.fulfill({ status: 200, contentType: 'application/json',
    body: JSON.stringify({ outbound: { content: [itinerary], totalElements: 1, totalPages: 1, number: 0, size: 10 }, facets: { airlines: [], stops: [0], cabinClasses: ['ECONOMY'], baggageIncludedAvailable: false } }) }));
  await page.route('**/api/v1/flights/recommendations', route => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ recommendations: [], scoringFormula: 'test' }) }));
  await page.route('**/api/v1/flights/31/segments/301/seats', route => route.fulfill({ status: 200, contentType: 'application/json',
    body: JSON.stringify({ aircraftId: 30, aircraftModel: 'Demo narrow-body', aisleAfterColumns: 'C', seats: [seat(3001, '04A', 'A', 'STANDARD', 0), seat(3002, '04B', 'B', 'EXTRA_LEGROOM', 17)] }) }));
  await page.route('**/api/v1/flights/31/addons', route => route.fulfill({ status: 200, contentType: 'application/json', body: '[]' }));
  await page.route('**/api/v1/bookings/quote', route => route.fulfill({ status: 200, contentType: 'application/json',
    body: JSON.stringify({ currency: 'EUR', lines: [{ kind: 'FARE', label: 'Base ticket CLJ→BCN × 2', flightId: 31, passengerIndex: null, amount: 200 }], total: 200 }) }));
  await page.route('**/api/v1/bookings', route => {
    if (route.request().method() !== 'POST') return route.fulfill({ status: 200, contentType: 'application/json', body: '[]' });
    onBooking(route.request().postDataJSON());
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
  await expect(page.getByRole('heading', { name: 'Make it a little easier' })).toBeVisible();
  await page.getByRole('button', { name: 'Continue' }).click();
  await expect(page.getByRole('heading', { name: 'Choose seats (optional)' })).toBeVisible();
}

test('a booking can be created without choosing any seat', async ({ page }) => {
  let bookingBody: any = null;
  await openSeatStep(page, body => { bookingBody = body; });

  await expect(page.getByTestId('seat-step-note')).toContainText('free standard seat at online check-in');
  await expect(page.locator('.seat-passenger .seat-none')).toHaveCount(2);
  await page.getByRole('button', { name: /Create booking/ }).click();

  await expect.poll(() => bookingBody).not.toBeNull();
  expect(bookingBody.itineraries[0].segments).toEqual([]);
});

test('seats show their full price and can be chosen for only some travellers or removed again', async ({ page }) => {
  let bookingBody: any = null;
  await openSeatStep(page, body => { bookingBody = body; });

  const first = page.locator('.seat-passenger').nth(0);
  await expect(first.getByRole('button', { name: /04A/ })).toHaveAttribute('aria-label', /€8(\.00)?,/);
  await expect(first.getByRole('button', { name: /04B/ })).toHaveAttribute('aria-label', /€25(\.00)?,/);
  await first.getByRole('button', { name: /04B/ }).click();
  await expect(first.locator('.selected-seat-summary')).toContainText('surcharge');

  const second = page.locator('.seat-passenger').nth(1);
  await second.getByRole('button', { name: /04A/ }).click();
  await page.getByTestId('seat-clear-301-1').click();
  await expect(second.locator('.seat-none')).toBeVisible();

  await page.getByRole('button', { name: /Create booking/ }).click();
  await expect.poll(() => bookingBody).not.toBeNull();
  expect(bookingBody.itineraries[0].segments).toEqual([{ segmentId: 301, seats: [{ passengerIndex: 0, aircraftSeatId: 3002 }] }]);
});

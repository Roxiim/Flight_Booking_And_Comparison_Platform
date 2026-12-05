import { expect, test } from '@playwright/test';

const airports = [
  { id: 2, name: 'Cluj International Airport', iataCode: 'CLJ', city: 'Cluj-Napoca', country: 'Romania' },
  { id: 3, name: 'Barcelona El Prat Airport', iataCode: 'BCN', city: 'Barcelona', country: 'Spain' },
];

const itinerary = {
  itineraryId: 31,
  airline: { id: 2, name: 'Demo Air', code: 'DA' },
  airlineLogoUrl: null,
  origin: airports[0],
  destination: airports[1],
  departureTime: '2030-06-10T08:00:00',
  arrivalTime: '2030-06-10T10:00:00',
  totalDurationMinutes: 120,
  numberOfStops: 0,
  segments: [{ id: 301, sequenceNumber: 1, airline: { id: 2, name: 'Demo Air', code: 'DA' }, flightNumber: 'DA301', origin: airports[0], destination: airports[1], departureTime: '2030-06-10T08:00:00', arrivalTime: '2030-06-10T10:00:00', durationMinutes: 120, services: [] }],
  layovers: [],
  fares: [{ fareId: 301, fareName: 'Base ticket', pricePerPassenger: 100, totalPrice: 100, currency: 'EUR', cabinClass: 'ECONOMY', personalItemIncluded: true, personalItemLengthCm: 40, personalItemWidthCm: 30, personalItemHeightCm: 20, cabinBagIncluded: false, checkedBagsIncluded: 0, checkedBagWeightKg: null, changesAllowed: false, refundAllowed: false, includedServices: [] }],
  lowestPricePerPassenger: 100,
  lowestTotalPrice: 100,
  currency: 'EUR',
  passengerCount: 1,
  availableSeats: 2,
  cabinAvailability: [{ cabinClass: 'ECONOMY', availableSeats: 2 }],
};

test('customer login, search and passenger validation keep invalid DOB and phone from advancing', async ({ page }) => {
  await page.route('**/api/v1/auth/login', route => route.fulfill({
    status: 200,
    contentType: 'application/json',
    body: JSON.stringify({ accessToken: 'playwright-test-token', user: { id: 90, firstName: 'Test', lastName: 'Customer', email: 'customer.audit@example.test', role: 'CUSTOMER' } }),
  }));
  await page.route('**/api/v1/airports', route => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(airports) }));
  await page.route('**/api/v1/flights/calendar**', route => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ days: [], cheapestDate: null }) }));
  await page.route('**/api/v1/flights/search**', route => route.fulfill({
    status: 200,
    contentType: 'application/json',
    body: JSON.stringify({ outbound: { content: [itinerary], totalElements: 1, totalPages: 1, number: 0, size: 10 }, facets: { airlines: [], stops: [0], cabinClasses: ['ECONOMY'], baggageIncludedAvailable: false } }),
  }));
  await page.route('**/api/v1/flights/recommendations', route => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ recommendations: [], scoringFormula: 'test' }) }));
  await page.route('**/api/v1/flights/31/segments/301/seats', route => route.fulfill({
    status: 200,
    contentType: 'application/json',
    body: JSON.stringify({ aircraftId: 30, aircraftModel: 'Demo narrow-body', aisleAfterColumns: 'C', seats: [{ aircraftSeatId: 3001, aircraftId: 30, seatNumber: '04A', cabinClass: 'ECONOMY', seatType: 'WINDOW', available: true, rowNumber: 4, seatColumn: 'A', category: 'STANDARD', additionalPrice: 0 }] }),
  }));
  await page.route('**/api/v1/flights/31/addons', route => route.fulfill({ status: 200, contentType: 'application/json', body: '[]' }));

  await page.goto('/');
  await page.getByRole('button', { name: 'Log in' }).click();
  await page.getByLabel('Email address').fill('customer.audit@example.test');
  await page.getByLabel('Password').fill('ValidPassword123!');
  await page.getByRole('button', { name: /Log in/ }).last().click();
  await expect.poll(() => page.evaluate(() => sessionStorage.getItem('wayfarer_token'))).toBe('playwright-test-token');

  await page.getByRole('button', { name: 'One way' }).click();
  await page.getByRole('textbox', { name: 'Origin airport' }).fill('CLJ');
  await page.getByRole('textbox', { name: 'Destination airport' }).fill('BCN');
  await page.getByRole('button', { name: 'Search flights' }).click();
  await page.getByRole('button', { name: /Choose flight/ }).click();
  await expect(page.getByRole('heading', { name: 'Who’s coming along?' })).toBeVisible();

  await page.locator('input[name="first-0"]').fill('Test');
  await page.locator('input[name="last-0"]').fill('Passenger');
  const dob = page.locator('input[name="dob-0"]');
  const phone = page.locator('input[name="phone-0"]');
  await dob.fill('1890-01-01');
  await phone.fill('40721234567');
  await expect.poll(() => dob.evaluate(input => (input as HTMLInputElement).validity.rangeUnderflow)).toBe(true);
  await expect.poll(() => phone.evaluate(input => (input as HTMLInputElement).validity.patternMismatch)).toBe(true);
  await page.getByRole('button', { name: 'Continue' }).click();
  await expect(page.getByRole('heading', { name: 'Who’s coming along?' })).toBeVisible();

  await dob.fill('1991-01-01');
  await phone.fill('+40 721 234 567');
  await expect.poll(() => dob.evaluate(input => (input as HTMLInputElement).validity.valid)).toBe(true);
  await expect.poll(() => phone.evaluate(input => (input as HTMLInputElement).validity.valid)).toBe(true);
  await page.getByRole('button', { name: 'Continue' }).click();
  await expect(page.getByRole('heading', { name: 'Make it a little easier' })).toBeVisible();
  await page.getByRole('button', { name: 'Continue' }).click();
  await expect(page.getByRole('heading', { name: 'Choose seats (optional)' })).toBeVisible();
  await page.getByRole('button', { name: /04A/ }).click();
  await expect(page.getByRole('button', { name: /Create booking/ })).toBeVisible();
});

test('round-trip recommendation selects outbound and keeps return selection available', async ({ page }) => {
  const returnFlight = {
    ...itinerary,
    itineraryId: 32,
    origin: airports[1],
    destination: airports[0],
    departureTime: '2030-06-17T14:00:00',
    arrivalTime: '2030-06-17T16:00:00',
    segments: [{ ...itinerary.segments[0], id: 302, flightNumber: 'DA302', origin: airports[1], destination: airports[0], departureTime: '2030-06-17T14:00:00', arrivalTime: '2030-06-17T16:00:00' }],
  };
  await page.addInitScript(() => {
    sessionStorage.setItem('wayfarer_token', 'playwright-test-token');
    sessionStorage.setItem('wayfarer_user', JSON.stringify({ id: 90, firstName: 'Test', lastName: 'Customer', email: 'customer.audit@example.test', role: 'CUSTOMER' }));
  });
  await page.route('**/api/v1/airports', route => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(airports) }));
  await page.route('**/api/v1/flights/calendar**', route => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ days: [], cheapestDate: null }) }));
  await page.route('**/api/v1/flights/search**', route => route.fulfill({
    status: 200,
    contentType: 'application/json',
    body: JSON.stringify({ outbound: { content: [itinerary], totalElements: 1, totalPages: 1, number: 0, size: 10 }, returnFlights: { content: [returnFlight], totalElements: 1, totalPages: 1, number: 0, size: 10 }, facets: { airlines: [], stops: [0], cabinClasses: ['ECONOMY'], baggageIncludedAvailable: false } }),
  }));
  await page.route('**/api/v1/flights/recommendations', route => route.fulfill({
    status: 200,
    contentType: 'application/json',
    body: JSON.stringify({ recommendations: [{ itineraryId: itinerary.itineraryId, rank: 1, score: 0.9, categories: ['BEST_OVERALL'], flight: itinerary, selectedFare: { fare: itinerary.fares[0] }, explanation: { text: 'Best overall', source: 'JAVA' } }], scoringFormula: 'test' }),
  }));

  await page.goto('/');
  await page.getByRole('textbox', { name: 'Origin airport' }).fill('CLJ');
  await page.getByRole('textbox', { name: 'Destination airport' }).fill('BCN');
  await page.getByRole('button', { name: 'Search flights' }).click();
  await expect(page.getByRole('heading', { name: /Return flights/ })).toBeVisible();
  await page.getByRole('button', { name: 'Choose this flight' }).first().click();
  await expect(page.getByText(/Outbound selected:/)).toBeVisible();
  await expect(page.getByRole('heading', { name: /Return flights/ })).toBeVisible();
  await expect(page.getByRole('heading', { name: 'Who’s coming along?' })).toHaveCount(0);
});

import { expect, test } from '@playwright/test';

// Audit 01 / C-13: paid services (meal, Wi-Fi, ...) are chosen per traveller and sent with a passengerIndex.
const airports = [
  { id: 2, name: 'Cluj International Airport', iataCode: 'CLJ', city: 'Cluj-Napoca', country: 'Romania' },
  { id: 3, name: 'Barcelona El Prat Airport', iataCode: 'BCN', city: 'Barcelona', country: 'Spain' },
];
const segment = { id: 301, sequenceNumber: 1, airline: { id: 2, name: 'Demo Air', code: 'DA' }, flightNumber: 'DA301', origin: airports[0], destination: airports[1], departureTime: '2030-06-10T08:00:00', arrivalTime: '2030-06-10T10:00:00', durationMinutes: 120, services: [] };
const itinerary = {
  itineraryId: 31, airline: { id: 2, name: 'Demo Air', code: 'DA' }, airlineLogoUrl: null, origin: airports[0], destination: airports[1],
  departureTime: '2030-06-10T08:00:00', arrivalTime: '2030-06-10T10:00:00', totalDurationMinutes: 120, numberOfStops: 0, segments: [segment], layovers: [],
  fares: [{ fareId: 301, fareName: 'Base ticket', pricePerPassenger: 100, totalPrice: 200, currency: 'EUR', cabinClass: 'ECONOMY', personalItemIncluded: true, personalItemLengthCm: 40, personalItemWidthCm: 30, personalItemHeightCm: 20, cabinBagIncluded: false, checkedBagsIncluded: 0, checkedBagWeightKg: null, changesAllowed: false, refundAllowed: false, includedServices: [] }],
  lowestPricePerPassenger: 100, lowestTotalPrice: 200, currency: 'EUR', passengerCount: 2, availableSeats: 2, cabinAvailability: [{ cabinClass: 'ECONOMY', availableSeats: 2 }],
};
const seat = (id: number, number: string, column: string) => ({ aircraftSeatId: id, aircraftId: 30, seatNumber: number, cabinClass: 'ECONOMY', seatType: 'WINDOW', available: true, rowNumber: 4, seatColumn: column, category: 'STANDARD', additionalPrice: 0 });
const meal = { addonId: 4, name: 'In-flight meal', description: 'Hot meal', type: 'SERVICE', baggageWeightKg: null, price: 12, currency: 'EUR' };

test('services are selected per traveller and sent with a passenger index', async ({ page }) => {
  let bookingBody: any = null;
  await page.route('**/api/v1/auth/login', route => route.fulfill({ status: 200, contentType: 'application/json',
    body: JSON.stringify({ accessToken: 'playwright-test-token', user: { id: 90, firstName: 'Test', lastName: 'Customer', email: 'customer.audit@example.test', role: 'CUSTOMER' } }) }));
  await page.route('**/api/v1/airports', route => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(airports) }));
  await page.route('**/api/v1/flights/calendar**', route => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ days: [], cheapestDate: null }) }));
  await page.route('**/api/v1/flights/search**', route => route.fulfill({ status: 200, contentType: 'application/json',
    body: JSON.stringify({ outbound: { content: [itinerary], totalElements: 1, totalPages: 1, number: 0, size: 10 }, facets: { airlines: [], stops: [0], cabinClasses: ['ECONOMY'], baggageIncludedAvailable: false } }) }));
  await page.route('**/api/v1/flights/recommendations', route => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ recommendations: [], scoringFormula: 'test' }) }));
  await page.route('**/api/v1/flights/31/segments/301/seats', route => route.fulfill({ status: 200, contentType: 'application/json',
    body: JSON.stringify({ aircraftId: 30, aircraftModel: 'Demo narrow-body', aisleAfterColumns: 'C', seats: [seat(3001, '04A', 'A'), seat(3002, '04B', 'B')] }) }));
  await page.route('**/api/v1/flights/31/addons', route => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify([meal]) }));
  await page.route('**/api/v1/bookings', route => {
    if (route.request().method() !== 'POST') return route.fulfill({ status: 200, contentType: 'application/json', body: '[]' });
    bookingBody = route.request().postDataJSON();
    return route.fulfill({ status: 422, contentType: 'application/json', body: JSON.stringify({ message: 'stop here' }) });
  });

  await page.goto('/');
  await page.getByRole('button', { name: 'Log in' }).click();
  await page.getByLabel('Email address').fill('customer.audit@example.test');
  await page.getByLabel('Password').fill('ValidPassword123!');
  await page.getByRole('button', { name: /Log in/ }).last().click();
  await expect.poll(() => page.evaluate(() => sessionStorage.getItem('wayfarer_token'))).toBe('playwright-test-token');

  await page.getByRole('button', { name: 'One way' }).click();
  await page.getByRole('textbox', { name: 'Origin airport' }).fill('CLJ');
  await page.getByRole('textbox', { name: 'Destination airport' }).fill('BCN');
  await page.locator('.traveller-control select').selectOption('2');
  await page.getByRole('button', { name: 'Search flights' }).click();
  await page.getByRole('button', { name: /Choose flight/ }).click();

  await expect(page.locator('input[name^="first-"]')).toHaveCount(2);
  for (let i = 0; i < 2; i++) {
    await page.locator(`input[name="first-${i}"]`).fill(`Traveller${i}`);
    await page.locator(`input[name="last-${i}"]`).fill('Tester');
    await page.locator(`input[name="dob-${i}"]`).fill('1991-01-01');
    await page.locator(`input[name="phone-${i}"]`).fill('+40 721 234 567');
  }
  await page.getByRole('button', { name: 'Continue' }).click();
  // Add-ons come before seats (so Priority Boarding can price the seats).
  await expect(page.getByRole('heading', { name: 'Make it a little easier' })).toBeVisible();

  // One meal checkbox per traveller; pick it only for traveller 2.
  const mealBoxes = page.locator('label.addon-choice', { hasText: 'In-flight meal' }).locator('input[type="checkbox"]');
  await expect(mealBoxes).toHaveCount(2);
  await mealBoxes.nth(1).check();
  await page.getByRole('button', { name: 'Continue' }).click();
  // One seat map per traveller.
  await page.locator('.seat-passenger').nth(0).getByRole('button', { name: /04A/ }).click();
  await page.locator('.seat-passenger').nth(1).getByRole('button', { name: /04B/ }).click();
  await page.getByRole('button', { name: /Create booking/ }).click();

  await expect.poll(() => bookingBody).not.toBeNull();
  expect(bookingBody.itineraries[0].addons).toEqual([{ addonId: 4, passengerIndex: 1, quantity: 1 }]);
});

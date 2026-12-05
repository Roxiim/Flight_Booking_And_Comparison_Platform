import { expect, test, type Page } from '@playwright/test';

// Audit 03 (airline admin). Group 1: A-07 / DA-2 — prices are set in EUR only. Group 2: DA-7 — writes go through /airline-admin/** only.
// Group 3: A-08 (server paging, light pickers, per-flight add-ons), A-15/A-17, A-16 (DA-8), M-2 — screens Flights, Pricing, Aircraft & Seats, Bookings.
const admin = { id: 3, firstName: 'Radu', lastName: 'Airline Admin', email: 'admin.tarom@example.test', role: 'AIRLINE_ADMIN', airlineId: 1, active: true, phoneNumber: null };
const airline = { id: 1, name: 'TAROM', code: 'RO', country: 'Romania', website: null, supportEmail: null };
const airports = [
  { id: 1, name: 'Henri Coanda', iataCode: 'OTP', city: 'Bucharest', country: 'Romania', timezone: 'Europe/Bucharest' },
  { id: 6, name: 'Charles de Gaulle', iataCode: 'CDG', city: 'Paris', country: 'France', timezone: 'Europe/Paris' },
];
const aircraft = [{ id: 5, airlineId: 1, airlineName: 'TAROM', model: 'Airbus A320-200', registrationNumber: 'YR-ROA', totalSeats: 120, aisleAfterColumns: 'C', standardSeatPrice: 8 }];
const spare = { id: 6, airlineId: 1, airlineName: 'TAROM', model: 'ATR 72-600', registrationNumber: 'YR-ATS', totalSeats: 70, aisleAfterColumns: 'B', standardSeatPrice: 8 };
const fare = { id: 70, flightId: 40, fareName: 'Base ticket', price: 178.2, currency: 'EUR', personalItemIncluded: true, cabinBagIncluded: false, checkedBagsIncluded: 0, checkedBagWeightKg: null, changesAllowed: true, refundAllowed: true, personalItemLengthCm: 40, personalItemWidthCm: 30, personalItemHeightCm: 20, baseTicket: true };
const segment = { id: 400, sequenceNumber: 1, airlineId: 1, airlineName: 'TAROM', aircraftId: 5, aircraftModel: 'Airbus A320-200', flightNumber: 'RO381', origin: airports[0], destination: airports[1], departureTime: '2027-03-01T10:00:00', arrivalTime: '2027-03-01T12:30:00', durationMinutes: 210, layoverAfterMinutes: null };
const flight = { id: 40, airlineId: 1, airlineName: 'TAROM', aircraftId: 5, aircraftModel: 'Airbus A320-200', flightNumber: 'RO381', origin: airports[0], destination: airports[1], departureTime: segment.departureTime, arrivalTime: segment.arrivalTime, numberOfStops: 0, status: 'SCHEDULED', itineraryComplete: true, totalDurationMinutes: 210, segments: [segment], fares: [fare], services: [], scheduleGenerated: false };
const booked = { ...flight, id: 42, flightNumber: 'RO385', segments: [{ ...segment, id: 402, flightNumber: 'RO385' }], fares: [{ ...fare, id: 72, flightId: 42 }] };
const past = { ...flight, id: 39, flightNumber: 'RO301', status: 'COMPLETED', departureTime: '2025-01-01T10:00:00', arrivalTime: '2025-01-01T12:30:00', segments: [{ ...segment, id: 399, flightNumber: 'RO301' }] };
const page = (content: unknown[], number = 0, totalPages = 1, totalElements = content.length) => ({ content, page: number, size: 20, totalElements, totalPages, first: number === 0, last: number + 1 >= totalPages });
const option = (f: typeof flight, owned = true) => ({ id: f.id, flightNumber: f.flightNumber, origin: f.origin.iataCode, destination: f.destination.iataCode, departureTime: f.departureTime, status: f.status, owned, segments: f.segments.map(s => ({ id: s.id, sequenceNumber: s.sequenceNumber, flightNumber: s.flightNumber, origin: s.origin.iataCode, destination: s.destination.iataCode, departureTime: s.departureTime, operatedByAirline: s.airlineId === 1 })) });
// A connection owned by Lufthansa in which TAROM operates the second leg (DA-6).
const foreign = { ...option(flight, false), id: 50, flightNumber: 'LH1650', segments: [
  { id: 500, sequenceNumber: 1, flightNumber: 'LH1650', origin: 'FRA', destination: 'OTP', departureTime: '2027-03-02T08:00:00', operatedByAirline: false },
  { id: 501, sequenceNumber: 2, flightNumber: 'RO651', origin: 'OTP', destination: 'CDG', departureTime: '2027-03-02T13:00:00', operatedByAirline: true }] };
const bag = { addonId: 9, name: 'Checked bag', description: '23 kg hold bag', type: 'BAGGAGE', baggageWeightKg: 23, price: 30, currency: 'EUR', flightId: 40 };
const ownService = { id: 81, name: 'Lounge access', description: 'Business lounge' };
const sharedService = { id: 80, name: 'Wi-Fi', description: null };
const seat = { id: 900, aircraftId: 5, seatNumber: '1A', cabinClass: 'ECONOMY', seatType: 'WINDOW', rowNumber: 1, seatColumn: 'A', category: 'STANDARD', additionalPrice: 0 };

type Calls = { url: string; method: string; body: any }[];

async function setup(p: Page): Promise<Calls> {
  const calls: Calls = [];
  const json = (body: unknown, status = 200) => ({ status, contentType: 'application/json', body: JSON.stringify(body) });
  await p.route('**/api/v1/**', route => {
    const req = route.request(); const url = req.url().replace(/^.*\/api\/v1/, ''); const method = req.method(); const path = url.split('?')[0];
    const params = new URL(req.url()).searchParams;
    calls.push({ url, method, body: req.postDataJSON?.() ?? null });
    if (url.startsWith('/auth/login')) return route.fulfill(json({ accessToken: 'airline-token', user: admin }));
    if (url.startsWith('/airline-admin/dashboard')) return route.fulfill(json({ airline, statistics: { totalFlights: 3, upcomingFlights: 2, activeFlights: 2, cancelledFlights: 0, totalBookings: 1, passengerCount: 1 }, upcomingDepartures: [] }));
    if (path === '/airline-admin/flights/options') {
      if (params.get('aircraftId') === '5') return route.fulfill(json([option(flight)]));
      if (params.get('aircraftId')) return route.fulfill(json([]));
      if (params.get('departure') === 'PAST') return route.fulfill(json([option(past)]));
      return route.fulfill(json([option(flight), option(booked), foreign]));
    }
    if (path === '/airline-admin/flights' && method === 'GET') {
      if (params.get('departure') === 'PAST') return route.fulfill(json({ flights: page([past]), bookedFlightIds: [] }));
      const number = Number(params.get('page') || 0);
      return route.fulfill(json({ flights: page(number === 0 ? [flight, booked] : [{ ...flight, id: 43, flightNumber: 'RO387' }], number, 2, 3), bookedFlightIds: [42] }));
    }
    if (path === '/airline-admin/flights' && method === 'POST') return route.fulfill(json({ ...flight, id: 41 }, 201));
    if (path === '/airline-admin/flights/40/status') return route.fulfill(json({ ...flight, status: req.postDataJSON().status }));
    if (path === '/airline-admin/flights/42' && method === 'PUT') return route.fulfill(json(booked));
    if (path === '/airline-admin/flights/40/fare' && method === 'PUT') return route.fulfill(json({ ...fare, ...req.postDataJSON() }));
    if (/^\/airline-admin\/flights\/\d+\/addon-prices$/.test(path)) return route.fulfill(json(path.includes('/40/') ? [bag] : []));
    if (/^\/airline-admin\/flights\/\d+\/services$/.test(path)) return route.fulfill(json([sharedService]));
    if (/^\/airline-admin\/flights\/\d+\/services\/\d+$/.test(path)) return method === 'DELETE' ? route.fulfill({ status: 204 }) : route.fulfill(json(ownService));
    if (/^\/airline-admin\/flights\/\d+\/segments\/\d+\/seats$/.test(path)) return route.fulfill(json({ flightId: 40, segmentId: 400, aircraftId: 5, aircraftModel: 'Airbus A320-200', aisleAfterColumns: 'C', route: [], seats: [{ seat, available: true }] }));
    if (/^\/airline-admin\/flights\/\d+$/.test(path)) return route.fulfill(json(path.endsWith('/42') ? booked : flight));
    if (path === '/airline-admin/pricing/summary') return route.fulfill(json({ flights: 2200, flightsWithBaseFare: 2190, configuredFares: 2190, addonOffers: 24002, baggageOffers: 6000 }));
    if (path === '/airline-admin/services' && method === 'GET') return route.fulfill(json({ sharedServices: [sharedService], airlineServices: [ownService] }));
    if (path === '/airline-admin/services' && method === 'POST') return route.fulfill(json({ id: 82, ...req.postDataJSON() }, 201));
    if (path === '/airline-admin/services/81/flights/upcoming') return route.fulfill(json({ affectedFlights: 2 }));
    if (path === '/airline-admin/services/81/flights') return route.fulfill(json({ affectedFlights: 2 }));
    if (path === '/airline-admin/services/81' && method === 'DELETE') return route.fulfill({ status: 204 });
    if (path === '/airline-admin/aircraft' && method === 'GET') return route.fulfill(json({ aircraft: [{ aircraft: aircraft[0], configuredSeats: 1, associatedFlights: 2 }, { aircraft: spare, configuredSeats: 3, associatedFlights: 0 }] }));
    if (path === '/airline-admin/aircraft/5') return route.fulfill(json({ aircraft: aircraft[0], seats: [seat], associatedFlights: 2, categoryCounts: { STANDARD: 1 } }));
    if (path === '/airline-admin/aircraft/6' && method === 'GET') return route.fulfill(json({ aircraft: spare, seats: [], associatedFlights: 0, categoryCounts: {} }));
    if (path === '/airline-admin/aircraft/6' && method === 'DELETE') return route.fulfill({ status: 204 });
    if (path === '/airline-admin/bookings') return route.fulfill(json({ statistics: { totalBookings: 0, confirmedBookings: 0, cancelledBookings: 0, pendingBookings: 0, passengerCount: 0 }, bookings: { content: [], totalElements: 0, totalPages: 0, page: 0, size: 20 } }));
    if (path === '/airline-admin/manifest') return route.fulfill(json({ passengers: { content: [], totalElements: 0, totalPages: 0, page: 0, size: 25 } }));
    if (url.startsWith('/airports')) return route.fulfill(json(airports));
    if (url.startsWith('/aircraft')) return route.fulfill(json(aircraft));
    if (url.startsWith('/addons')) return route.fulfill(json([{ id: 9, name: 'Checked bag', description: '23 kg hold bag', price: 30, currency: 'EUR', type: 'BAGGAGE', baggageWeightKg: 23 }, { id: 10, name: 'Meal', description: 'Hot meal', price: 12, currency: 'EUR', type: 'SERVICE', baggageWeightKg: null }]));
    return route.fulfill(json([]));
  });
  await p.goto('/');
  await p.getByRole('button', { name: 'Log in' }).click();
  await p.getByLabel('Email address').fill(admin.email);
  await p.getByLabel('Password').fill('ValidPassword123!');
  await p.getByRole('button', { name: /Log in/ }).last().click();
  await expect(p.locator('.admin-side-nav')).toBeVisible();
  return calls;
}
// DA-7: no screen of the airline admin may call a generic write endpoint.
const genericWrites = (calls: Calls) => calls.filter(c => c.method !== 'GET' && !c.url.startsWith('/airline-admin/') && !c.url.startsWith('/auth/'));
// A-08: no screen may load the whole flight inventory or every add-on offer of the airline.
const heavyReads = (calls: Calls) => calls.filter(c => c.method === 'GET' && (c.url === '/airline-admin/flights' || c.url.startsWith('/airline-admin/addon-prices')));
const nav = (p: Page, label: string) => p.locator('.admin-side-nav').getByRole('button', { name: label, exact: true }).click();

test('A-07: a new flight is priced in EUR, without a currency choice', async ({ page: p }) => {
  const calls = await setup(p);
  await nav(p, 'Flights');
  await p.locator('.admin-welcome').getByRole('button', { name: /Add flight/ }).click();
  const editor = p.locator('form.admin-editor');
  await expect(editor.locator('select option', { hasText: 'RON' })).toHaveCount(0);
  await expect(editor.locator('input[value="EUR"]')).toHaveAttribute('readonly', '');
  await editor.getByLabel('Flight number').fill('RO901');
  await editor.getByLabel('Aircraft').selectOption('5');
  await editor.locator('label').filter({ hasText: /^Origin/ }).locator('select').selectOption('1');
  await editor.locator('label').filter({ hasText: /^Destination/ }).locator('select').selectOption('6');
  await editor.getByLabel('Departure (local time at origin)').fill('2027-04-01T10:00');
  await editor.getByLabel('Arrival (local time at destination)').fill('2027-04-01T12:30');
  await editor.getByLabel('Base ticket price').fill('120');
  await editor.getByRole('button', { name: 'Create flight' }).click();
  await expect.poll(() => calls.find(c => c.url === '/airline-admin/flights' && c.method === 'POST')?.body).toMatchObject({ basePrice: 120, currency: 'EUR' });
  expect(genericWrites(calls)).toEqual([]);
});

test('A-07: the fare editor keeps EUR and the fare conditions', async ({ page: p }) => {
  const calls = await setup(p);
  await nav(p, 'Pricing');
  await p.locator('tr', { hasText: 'RO381' }).getByRole('button', { name: /Edit fare/ }).click();
  const form = p.locator('form').last();
  await expect(form.locator('select option', { hasText: 'GBP' })).toHaveCount(0);
  await expect(form.getByLabel('Refund allowed')).toBeChecked();
  await expect(form.getByLabel('Base ticket price')).toHaveValue('178.20');
  await form.getByLabel('Base ticket price').fill('190');
  await form.getByRole('button', { name: 'Save base fare' }).click();
  await expect.poll(() => calls.find(c => c.url === '/airline-admin/flights/40/fare' && c.method === 'PUT')?.body).toMatchObject({ price: 190, refundAllowed: true, changesAllowed: true });
  expect(genericWrites(calls)).toEqual([]);
});

test('Flights: upcoming page from the server, past filter, delay status and locked itinerary for booked flights', async ({ page: p }) => {
  const calls = await setup(p);
  await nav(p, 'Flights');
  await expect(p.getByRole('heading', { name: '3 upcoming flights' })).toBeVisible();
  expect(calls.some(c => c.url.startsWith('/airline-admin/flights?') && c.url.includes('departure=UPCOMING') && c.url.includes('page=0') && c.url.includes('size=20'))).toBe(true);
  await expect(p.locator('tr', { hasText: 'RO381' })).toContainText('€178.20'); // A-17: two decimals
  await expect(p.getByLabel('Notifications')).toHaveCount(0);
  await p.getByRole('button', { name: /Next/ }).click();
  await expect(p.locator('tr', { hasText: 'RO387' })).toBeVisible();
  expect(calls.some(c => c.url.includes('page=1'))).toBe(true);

  await p.getByLabel('Show flights').selectOption('PAST');
  await expect(p.locator('tr', { hasText: 'RO301' })).toBeVisible();
  await expect(p.locator('tr', { hasText: 'RO301' }).getByRole('button', { name: 'Edit' })).toHaveCount(0); // DA-5: completed is final
  await p.getByLabel('Show flights').selectOption('UPCOMING');

  await p.locator('tr', { hasText: 'RO381' }).getByRole('button', { name: 'Mark delayed' }).click();
  await expect.poll(() => calls.find(c => c.url === '/airline-admin/flights/40/status')?.body).toEqual({ status: 'DELAYED' });

  await p.locator('tr', { hasText: 'RO385' }).getByRole('button', { name: 'Edit' }).click();
  const editor = p.locator('form.admin-editor');
  await expect(editor.getByRole('note')).toContainText('only the base ticket price can change');
  await expect(editor.getByLabel('Flight number')).toBeDisabled();
  await expect(editor.getByRole('button', { name: /Add connection segment/ })).toHaveCount(0);
  await editor.getByLabel('Base ticket price').fill('210.50');
  await editor.getByRole('button', { name: 'Save changes' }).click();
  await expect.poll(() => calls.find(c => c.url === '/airline-admin/flights/42' && c.method === 'PUT')?.body).toMatchObject({ basePrice: 210.5, segments: [{ flightNumber: 'RO385' }] });
  expect(heavyReads(calls)).toEqual([]);
  expect(genericWrites(calls)).toEqual([]);
});

test('Pricing: statistics from counts, add-on offers per flight and own services attached in bulk', async ({ page: p }) => {
  const calls = await setup(p);
  p.on('dialog', dialog => dialog.accept());
  await nav(p, 'Pricing');
  await expect(p.locator('.admin-pricing-stats')).toContainText('18,002'); // add-on offers minus baggage
  await expect(p.locator('.admin-pricing-stats')).toContainText('of 2,200 airline flights');
  await expect(p.locator('.admin-pricing-offer', { hasText: 'Checked bag' })).toContainText('€30.00');
  expect(calls.some(c => c.url === '/airline-admin/flights/40/addon-prices')).toBe(true);
  // The flight picker lists only flights owned by the airline (not the Lufthansa connection).
  await expect(p.locator('.admin-price-flight-select option', { hasText: 'LH1650' })).toHaveCount(0);

  const services = p.locator('.admin-pricing-service-panel');
  await services.getByRole('button', { name: 'Add to all upcoming' }).click();
  await expect(p.locator('.admin-alert.success')).toContainText('added to 2 flights');
  expect(calls.some(c => c.url === '/airline-admin/services/81/flights/upcoming' && c.method === 'POST')).toBe(true);
  await services.getByRole('button', { name: 'Remove from all' }).click();
  await expect(p.locator('.admin-alert.success')).toContainText('removed from 2 flights');
  await services.getByLabel('Lounge access on RO381').click();
  await expect(services.getByLabel('Lounge access on RO381')).toBeChecked();
  await expect.poll(() => calls.some(c => c.url === '/airline-admin/flights/40/services/81' && c.method === 'PUT')).toBe(true);
  await services.getByRole('button', { name: 'New service' }).click();
  const form = p.locator('form.admin-editor');
  await form.getByLabel('Service name').fill('Priority boarding');
  await form.getByRole('button', { name: 'Save service' }).click();
  await expect.poll(() => calls.find(c => c.url === '/airline-admin/services' && c.method === 'POST')?.body).toMatchObject({ name: 'Priority boarding' });
  await services.getByRole('button', { name: 'Delete Lounge access' }).click();
  await expect.poll(() => calls.some(c => c.url === '/airline-admin/services/81' && c.method === 'DELETE')).toBe(true);
  expect(heavyReads(calls)).toEqual([]);
  expect(genericWrites(calls)).toEqual([]);
});

test('Aircraft & Seats: light flight picker, server-filtered associated flights and deletion of an unused aircraft', async ({ page: p }) => {
  const calls = await setup(p);
  let confirmText = '';
  p.on('dialog', dialog => { confirmText = dialog.message(); void dialog.accept(); });
  await nav(p, 'Aircraft & Seats');
  await p.locator('.aircraft-card', { hasText: 'YR-ROA' }).getByRole('button', { name: /View details/ }).click();
  await expect(p.locator('.aircraft-associated-panel')).toContainText('RO381');
  await expect(p.getByRole('button', { name: /Delete aircraft/ })).toHaveCount(0); // used aircraft are kept (DA-8)
  expect(calls.some(c => c.url.startsWith('/airline-admin/flights/options?aircraftId=5'))).toBe(true);

  await p.getByRole('button', { name: /Open seat configuration/ }).click();
  await p.getByRole('button', { name: /Flight availability/ }).click();
  await p.getByLabel('Select flight').selectOption('50');
  // Only the leg operated by the airline can be opened on a foreign connection (DA-6).
  await expect(p.getByLabel('Flight segment').locator('option', { hasText: 'LH1650' })).toHaveCount(0);
  await expect(p.getByLabel('Flight segment')).toHaveValue('501');
  await expect.poll(() => calls.some(c => c.url === '/airline-admin/flights/50/segments/501/seats')).toBe(true);

  await p.getByRole('button', { name: /Back/ }).click();
  await p.locator('.aircraft-card', { hasText: 'YR-ATS' }).getByRole('button', { name: /View details/ }).click();
  await p.getByRole('button', { name: /Delete aircraft/ }).click();
  expect(confirmText).toContain('YR-ATS');
  await expect.poll(() => calls.some(c => c.url === '/airline-admin/aircraft/6' && c.method === 'DELETE')).toBe(true);
  await expect(p.locator('.admin-alert.success')).toContainText('YR-ATS deleted');
  expect(heavyReads(calls)).toEqual([]);
  expect(genericWrites(calls)).toEqual([]);
});

test('Aircraft & Seats: the standard seat price is shown and sent when the aircraft is edited (check-in phase 1)', async ({ page: p }) => {
  const calls = await setup(p);
  await nav(p, 'Aircraft & Seats');
  await p.locator('.aircraft-card', { hasText: 'YR-ROA' }).getByRole('button', { name: /View details/ }).click();
  await expect(p.getByTestId('aircraft-standard-seat-price')).toHaveText('€8.00');
  await p.getByRole('button', { name: /Edit information/ }).click();
  await expect(p.getByTestId('aircraft-standard-seat-price-input')).toHaveValue('8');
  await p.getByTestId('aircraft-standard-seat-price-input').fill('9.50');
  await p.getByRole('button', { name: 'Save aircraft' }).click();
  await expect.poll(() => calls.find(c => c.url === '/airline-admin/aircraft/5' && c.method === 'PUT')?.body).toMatchObject({ standardSeatPrice: 9.5, aisleAfterColumns: 'C' });
});

test('Bookings: the manifest picker uses light options and offers only the segments the airline operates', async ({ page: p }) => {
  const calls = await setup(p);
  await nav(p, 'Bookings');
  await p.getByRole('tab', { name: /Passenger manifest/ }).click();
  const flightSelect = p.locator('.admin-manifest-filters label').filter({ hasText: /^Flight/ }).locator('select');
  await expect(flightSelect.locator('option', { hasText: 'RO301' })).toHaveCount(1); // recent past flights stay reachable
  await flightSelect.selectOption('50');
  const segmentSelect = p.locator('.admin-manifest-filters label').filter({ hasText: /^Operated segment/ }).locator('select');
  await expect(segmentSelect.locator('option')).toHaveText(['All segments', 'RO651 · OTP → CDG']);
  await segmentSelect.selectOption('501');
  await p.locator('.admin-manifest-filters').getByRole('button', { name: /Apply/ }).click();
  await expect.poll(() => calls.some(c => c.url.startsWith('/airline-admin/manifest?') && c.url.includes('flightId=50') && c.url.includes('segmentId=501'))).toBe(true);
  expect(heavyReads(calls)).toEqual([]);
});

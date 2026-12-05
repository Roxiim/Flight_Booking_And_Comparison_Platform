import type { Page, Route } from '@playwright/test';

// A stateful mock of the check-in API (docs/features/checkin-design.md §7), modelled on the demo bookings
// DEMO-CHECKIN-1…4 of database/demo_checkin.sql. Prices, windows and validation results come from here, as they
// would from the backend: the UI only shows them.

export const user = { id: 1, firstName: 'Demo', lastName: 'Customer', email: 'customer.demo@example.com', role: 'CUSTOMER', phoneNumber: '+40100000001' };

/** Local wall time ("2026-12-05T17:00:00") of a moment, like the backend's LocalDateTime values. */
export function localIso(date: Date): string {
  const p = (n: number) => String(n).padStart(2, '0');
  return `${date.getFullYear()}-${p(date.getMonth() + 1)}-${p(date.getDate())}T${p(date.getHours())}:${p(date.getMinutes())}:${p(date.getSeconds())}`;
}
const inHours = (hours: number) => new Date(Date.now() + hours * 3_600_000);

type Passenger = { id: number; firstName: string; lastName: string; dateOfBirth: string; priority: boolean; confirmed: boolean;
  document: null | { type: string; number: string | null; nationality: string | null; issuingCountry: string | null; expiryDate: string | null } };
type Direction = { bookingFlightId: number; direction: 'OUTBOUND' | 'RETURN'; origin: string; destination: string; flightNumber: string; segmentId: number;
  departure: Date; status: string; blockedReason: string | null; opensAt: Date; closesAt: Date; checkinId: number | null; international: boolean };
type Booking = { id: number; reference: string; total: number; passengers: Passenger[]; directions: Direction[]; cancellable: boolean; blockedReason: string | null };

const pax = (id: number, firstName: string, lastName: string, dob: string, priority = false, passport: string | null = null): Passenger =>
  ({ id, firstName, lastName, dateOfBirth: dob, priority, confirmed: false,
    document: passport === undefined ? null : { type: 'PASSPORT', number: passport, nationality: 'RO', issuingCountry: null, expiryDate: null } });

function direction(bookingFlightId: number, dir: 'OUTBOUND' | 'RETURN', origin: string, destination: string, flightNumber: string, hours: number,
                   status: string, blockedReason: string | null, international: boolean, opensBeforeHours = 24): Direction {
  const departure = inHours(hours);
  return { bookingFlightId, direction: dir, origin, destination, flightNumber, segmentId: bookingFlightId * 10 + 1, departure, status, blockedReason,
    opensAt: new Date(departure.getTime() - opensBeforeHours * 3_600_000), closesAt: new Date(departure.getTime() - 3_600_000), checkinId: null, international };
}

export function demoBookings(): Booking[] {
  return [
    { id: 101, reference: 'DEMO-CHECKIN-1', total: 190, cancellable: false, blockedReason: 'DEADLINE_PASSED',
      passengers: [pax(1011, 'Ana', 'Popescu', '1990-04-12'), pax(1012, 'Mihai', 'Popescu', '1988-09-03')],
      directions: [direction(1001, 'OUTBOUND', 'OTP', 'CLJ', 'RO951', 20, 'OPEN', null, false)] },
    { id: 102, reference: 'DEMO-CHECKIN-2', total: 360, cancellable: true, blockedReason: null,
      passengers: [pax(1021, 'Elena', 'Ionescu', '1985-02-20', true, 'RO1234567'), pax(1022, 'Andrei', 'Ionescu', '1983-11-30', true, 'RO7654321')],
      directions: [direction(1002, 'OUTBOUND', 'OTP', 'CDG', 'RO955', 240, 'OPEN', null, true, 720)] },
    { id: 103, reference: 'DEMO-CHECKIN-3', total: 690, cancellable: false, blockedReason: 'DEADLINE_PASSED',
      passengers: [pax(1031, 'Maria', 'Dumitrescu', '1992-06-15', true, 'RO2345678'), pax(1032, 'Paul', 'Dumitrescu', '1991-01-25', false, null)],
      directions: [direction(1003, 'OUTBOUND', 'OTP', 'CDG', 'RO953', 21, 'OPEN', null, true),
        direction(1004, 'RETURN', 'CDG', 'OTP', 'RO956', 360, 'NOT_OPEN', 'NOT_OPEN_YET', true)] },
    { id: 104, reference: 'DEMO-CHECKIN-4', total: 190, cancellable: false, blockedReason: 'CHECKED_IN',
      passengers: [pax(1041, 'Ioana', 'Stan', '1995-03-08'), pax(1042, 'Victor', 'Stan', '1994-12-01')],
      directions: [{ ...direction(1005, 'OUTBOUND', 'OTP', 'CLJ', 'RO951', 20, 'COMPLETED', 'ALREADY_CHECKED_IN', false), checkinId: 504 }] },
    { id: 105, reference: 'DEMO-CLOSED', total: 95, cancellable: false, blockedReason: 'DEADLINE_PASSED',
      passengers: [pax(1051, 'Dan', 'Marin', '1980-01-01')],
      directions: [direction(1006, 'OUTBOUND', 'OTP', 'CLJ', 'RO957', 0.5, 'CLOSED', 'CLOSED', false)] },
  ];
}

const PRIORITY = { addonId: 7, name: 'Priority boarding', type: 'SERVICE', code: 'PRIORITY_BOARDING', price: 15, currency: 'EUR', maxQuantity: 1 };
const BAG = { addonId: 1, name: 'Extra checked bag', type: 'BAGGAGE', code: null, price: 35, currency: 'EUR', maxQuantity: 3 };

const seat = (id: number, number: string, row: number, column: string, category: string, surcharge: number, available = true) =>
  ({ aircraftSeatId: id, seatNumber: number, cabinClass: 'ECONOMY', seatType: column === 'A' || column === 'F' ? 'WINDOW' : column === 'C' || column === 'D' ? 'AISLE' : 'MIDDLE',
    category, rowNumber: row, seatColumn: column, price: 8 + surcharge, surcharge, priorityPrice: surcharge, available, heldByThisCheckin: false });
const SEATS = [seat(1, '01A', 1, 'A', 'FRONT_ROW', 12), seat(2, '01B', 1, 'B', 'FRONT_ROW', 12), seat(3, '04A', 4, 'A', 'STANDARD', 0),
  seat(4, '04B', 4, 'B', 'STANDARD', 0), seat(5, '04C', 4, 'C', 'STANDARD', 0), seat(6, '12A', 12, 'A', 'STANDARD', 0, false)];

export type MockOptions = { paymentFails?: boolean; holdSeconds?: number; payHoldExpired?: boolean; startConfirmed?: boolean; startWithCart?: boolean; startFails?: string; seatTakenOnSave?: number };
export type Spy = { cartBodies: any[]; payments: any[]; confirmations: any[]; seatMapCalls: number; completes: any[]; deletes: number; starts: number };

export async function mockCheckin(page: Page, options: MockOptions = {}): Promise<{ spy: Spy; bookings: Booking[] }> {
  const bookings = demoBookings();
  const spy: Spy = { cartBodies: [], payments: [], confirmations: [], seatMapCalls: 0, completes: [], deletes: 0, starts: 0 };
  type Session = { id: number; booking: Booking; dir: Direction; status: string; cart: any; passes: any[]; ownedSeats: Record<number, string>; paidPriority: Set<number> };
  const sessions = new Map<number, Session>();
  const completed: Session = { id: 504, booking: bookings[3], dir: bookings[3].directions[0], status: 'COMPLETED', cart: null, passes: [], ownedSeats: {}, paidPriority: new Set() };
  completed.passes = bookings[3].passengers.map((p, i) => pass(completed, p, i === 0 ? '12A' : '12B', i + 1, null));
  sessions.set(504, completed);

  function pass(s: Session, p: Passenger, seatNumber: string, sequence: number, gate: string | null) {
    const priority = p.priority || s.paidPriority.has(p.id);
    return { id: s.id * 10 + sequence, bookingReference: s.booking.reference, passengerId: p.id, passengerName: `${p.firstName} ${p.lastName}`,
      segmentId: s.dir.segmentId, flightNumber: s.dir.flightNumber, origin: s.dir.origin, destination: s.dir.destination,
      date: localIso(s.dir.departure).slice(0, 10), departureLocal: localIso(s.dir.departure), seat: seatNumber,
      boardingTime: localIso(new Date(s.dir.departure.getTime() - 40 * 60_000)), gate, group: priority ? 1 : 2, sequence, status: 'VALID',
      qrPngDataUri: 'data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==' };
  }
  const hasPriority = (s: Session, passengerId: number, cartAddons: any[] = []) =>
    s.booking.passengers.find(p => p.id === passengerId)!.priority || s.paidPriority.has(passengerId)
    || cartAddons.some(a => a.passengerId === passengerId && a.addonId === PRIORITY.addonId);
  const view = (s: Session) => ({
    id: s.id, bookingId: s.booking.id, bookingReference: s.booking.reference, bookingFlightId: s.dir.bookingFlightId, status: s.status,
    expiresAt: localIso(inHours(0.5)), documentRequired: s.dir.international, internationalSegmentIds: s.dir.international ? [s.dir.segmentId] : [],
    allowedDocumentTypes: s.dir.international ? ['PASSPORT', 'NATIONAL_ID'] : [], documentValidUntil: s.dir.international ? localIso(s.dir.departure).slice(0, 10) : null,
    passengers: s.booking.passengers.map(p => ({ ...p, priority: p.priority || s.paidPriority.has(p.id), document: s.dir.international ? p.document : null })),
    segments: [{ id: s.dir.segmentId, flightNumber: s.dir.flightNumber, origin: s.dir.origin, destination: s.dir.destination,
      departureLocal: localIso(s.dir.departure), arrivalLocal: localIso(new Date(s.dir.departure.getTime() + 3_600_000)), cabinClass: 'ECONOMY', international: s.dir.international,
      seats: s.booking.passengers.map(p => ({ passengerId: p.id, seatNumber: s.ownedSeats[p.id] ?? cartSeat(s, p.id) ?? null,
        status: s.ownedSeats[p.id] ? 'ASSIGNED' : cartSeat(s, p.id) ? 'HELD' : null })) }],
    addonOffers: [PRIORITY, BAG].map(o => ({ ...o, alreadyOwned: o.addonId === PRIORITY.addonId
      ? s.booking.passengers.filter(p => p.priority || s.paidPriority.has(p.id)).map(p => ({ passengerId: p.id, quantity: 1 })) : [] })),
    cart: s.cart,
  });
  const cartSeat = (s: Session, passengerId: number) => s.cart?.lines.find((l: any) => l.kind === 'SEAT' && l.passengerId === passengerId)?.label.replace('Seat ', '') ?? null;
  const json = (route: Route, status: number, body?: unknown) => route.fulfill({ status, contentType: 'application/json', body: body === undefined ? '' : JSON.stringify(body) });
  const error = (route: Route, status: number, code: string, message: string) => json(route, status, { status, message: `[${code}] ${message}` });

  await page.addInitScript(u => {
    sessionStorage.setItem('wayfarer_token', 'checkin-token');
    sessionStorage.setItem('wayfarer_user', JSON.stringify(u));
  }, user);
  await page.route('**/api/v1/**', async route => {
    const request = route.request(), url = new URL(request.url()), path = url.pathname.replace(/^.*\/api\/v1/, ''), method = request.method();
    let m: RegExpMatchArray | null;
    if (path === '/airports') return json(route, 200, []);
    if (path === '/bookings' && method === 'GET') return json(route, 200, bookings.map(b => ({
      id: b.id, userId: 1, bookingReference: b.reference, status: 'CONFIRMED', totalPrice: b.total, currency: 'EUR', createdAt: '2026-12-01T10:00:00', expiresAt: null,
      cancellable: b.cancellable, cancellationBlockedReason: b.blockedReason, originIataCode: b.directions[0].origin, destinationIataCode: b.directions[0].destination,
      firstDepartureTime: localIso(b.directions[0].departure), roundTrip: b.directions.length === 2, cancelledByAirline: false,
      checkin: b.directions.map(d => ({ bookingFlightId: d.bookingFlightId, direction: d.direction, checkinId: d.checkinId, origin: d.origin, destination: d.destination,
        departureLocal: localIso(d.departure), status: d.status, opensAt: d.opensAt.toISOString(), closesAt: d.closesAt.toISOString(),
        opensAtLocal: localIso(d.opensAt), closesAtLocal: localIso(d.closesAt), priorityWindow: false, blockedReason: d.blockedReason })) })));
    if ((m = path.match(/^\/bookings\/(\d+)\/checkins$/)) && method === 'POST') {
      spy.starts++;
      const booking = bookings.find(b => b.id === Number(m![1]))!, body = request.postDataJSON();
      const dir = booking.directions.find(d => d.bookingFlightId === body.bookingFlightId)!;
      if (options.startFails) return error(route, 409, options.startFails, 'Check-in has closed for this direction');
      if (dir.status === 'NOT_OPEN') return error(route, 409, 'CHECKIN_NOT_OPEN', 'Check-in is not open yet for this direction');
      if (dir.status === 'CLOSED') return error(route, 409, 'CHECKIN_CLOSED', 'Check-in has closed for this direction');
      const id = 500 + dir.bookingFlightId - 1000;
      let s = sessions.get(id);
      const created = !s;
      if (!s) {
        s = { id, booking, dir, status: 'IN_PROGRESS', cart: null, passes: [], ownedSeats: {}, paidPriority: new Set() };
        sessions.set(id, s);
        if (options.startConfirmed || options.startWithCart) booking.passengers.forEach(p => { p.confirmed = true; });
        if (options.startWithCart) s.cart = buildCart(s, [{ passengerId: booking.passengers[0].id, segmentId: dir.segmentId, aircraftSeatId: 1 }], []);
      }
      dir.status = 'IN_PROGRESS'; dir.checkinId = id;
      return json(route, created ? 201 : 200, view(s));
    }
    if ((m = path.match(/^\/checkins\/(\d+)$/))) {
      const s = sessions.get(Number(m[1]))!;
      if (method === 'DELETE') { s.status = 'ABANDONED'; return json(route, 204); }
      return json(route, 200, view(s));
    }
    if ((m = path.match(/^\/checkins\/(\d+)\/passengers\/(\d+)$/)) && method === 'PUT') {
      const s = sessions.get(Number(m[1]))!, p = s.booking.passengers.find(x => x.id === Number(m![2]))!, body = request.postDataJSON();
      spy.confirmations.push({ passengerId: p.id, ...body });
      if (s.dir.international) {
        if (!body.document) return error(route, 422, 'DOCUMENT_REQUIRED', 'A travel document is required for this international trip');
        if (String(body.document.number).startsWith('EXP')) return error(route, 422, 'DOCUMENT_EXPIRED', 'The document expires before the end of the trip');
        if (body.document.expiryDate < localIso(s.dir.departure).slice(0, 10)) return error(route, 422, 'DOCUMENT_EXPIRED', 'The document expires before the end of the trip');
        p.document = { ...body.document };
      }
      p.confirmed = true;
      return json(route, 200, { ...p, document: s.dir.international ? p.document : null });
    }
    if ((m = path.match(/^\/checkins\/(\d+)\/segments\/(\d+)\/seats$/))) {
      spy.seatMapCalls++;
      const s = sessions.get(Number(m[1]))!, held = (s.cart?.lines ?? []).filter((l: any) => l.kind === 'SEAT').map((l: any) => l.aircraftSeatId);
      return json(route, 200, { segmentId: s.dir.segmentId, aircraftId: 30, aircraftModel: 'Airbus A320-200', aisleAfterColumns: 'C', cabinClass: 'ECONOMY',
        seats: SEATS.map(x => ({ ...x, heldByThisCheckin: held.includes(x.aircraftSeatId) })) });
    }
    if ((m = path.match(/^\/checkins\/(\d+)\/cart$/))) {
      const s = sessions.get(Number(m[1]))!;
      if (method === 'DELETE') { spy.deletes++; s.cart = null; return json(route, 204); }
      const body = request.postDataJSON();
      spy.cartBodies.push(body);
      if ((body.seats ?? []).some((x: any) => x.aircraftSeatId === 6 || x.aircraftSeatId === options.seatTakenOnSave)) return error(route, 409, 'SEAT_TAKEN', 'Seat 12A is no longer available');
      s.cart = (body.seats ?? []).length || (body.addons ?? []).length ? buildCart(s, body.seats ?? [], body.addons ?? []) : null;
      return json(route, 200, s.cart ?? { orderId: null, status: null, lines: [], total: 0, currency: 'EUR', holdsExpireAt: null });
    }
    if ((m = path.match(/^\/checkins\/(\d+)\/payment$/))) {
      const s = sessions.get(Number(m[1]))!, body = request.postDataJSON();
      spy.payments.push(body);
      if (options.payHoldExpired) return error(route, 409, 'HOLD_EXPIRED', 'The seats in this cart are no longer held');
      if (options.paymentFails) {
        s.cart = null;
        return json(route, 200, { orderId: body.orderId, orderStatus: 'FAILED', paymentId: 900, paymentStatus: 'FAILED', transactionReference: 'SIM-CI-FAIL', amount: 23, currency: 'EUR' });
      }
      for (const line of s.cart.lines) {
        if (line.kind === 'SEAT') s.ownedSeats[line.passengerId] = line.label.replace('Seat ', '');
        if (line.kind === 'ADDON' && line.addonId === PRIORITY.addonId) s.paidPriority.add(line.passengerId);
      }
      const amount = s.cart.total;
      s.cart = null;
      return json(route, 200, { orderId: body.orderId, orderStatus: 'PAID', paymentId: 901, paymentStatus: 'COMPLETED', transactionReference: 'SIM-CI-OK', amount, currency: 'EUR' });
    }
    if ((m = path.match(/^\/checkins\/(\d+)\/complete$/))) {
      const s = sessions.get(Number(m[1]))!, body = request.postDataJSON();
      spy.completes.push(body);
      if (!body.dangerousGoodsDeclared || !body.termsAccepted || !body.noRefundAcknowledged) return error(route, 422, 'DECLARATIONS_REQUIRED', 'All declarations are required');
      if (s.cart && s.cart.total > 0) return error(route, 422, 'UNPAID_EXTRAS', 'Pay or remove the extras first');
      const free = ['04B', '04C', '04A'];
      s.passes = s.booking.passengers.map((p, i) => pass(s, p, s.ownedSeats[p.id] ?? free.find(n => !Object.values(s.ownedSeats).includes(n) && (free.indexOf(n) >= i))!, i + 3, i === 0 ? 'B12' : 'B12'));
      s.status = 'COMPLETED'; s.dir.status = 'COMPLETED';
      s.booking.cancellable = false; s.booking.blockedReason = 'CHECKED_IN';
      return json(route, 200, { checkinId: s.id, status: 'COMPLETED', boardingPasses: s.passes });
    }
    if ((m = path.match(/^\/checkins\/(\d+)\/boarding-passes$/))) return json(route, 200, sessions.get(Number(m[1]))!.passes);
    if ((m = path.match(/^\/bookings\/(\d+)$/))) {
      const b = bookings.find(x => x.id === Number(m![1]))!;
      return json(route, 200, { booking: { id: b.id, bookingReference: b.reference, status: 'CONFIRMED', totalPrice: b.total, currency: 'EUR', createdAt: '2026-12-01T10:00:00', expiresAt: null },
        passengers: b.passengers, flights: [], payments: [], tickets: [] });
    }
    return json(route, 404, { message: `No mock for ${method} ${path}` });
  });

  function buildCart(s: Session, seats: any[], addons: any[]) {
    const lines = [
      ...seats.map(x => {
        const def = SEATS.find(y => y.aircraftSeatId === x.aircraftSeatId)!, price = hasPriority(s, x.passengerId, addons) ? def.priorityPrice : def.price;
        return { kind: 'SEAT', passengerId: x.passengerId, segmentId: x.segmentId, aircraftSeatId: x.aircraftSeatId, addonId: null, label: `Seat ${def.seatNumber}`, quantity: 1, unitPrice: price, amount: price };
      }),
      ...addons.map(a => {
        const offer = [PRIORITY, BAG].find(o => o.addonId === a.addonId)!;
        return { kind: 'ADDON', passengerId: a.passengerId, segmentId: null, aircraftSeatId: null, addonId: a.addonId, label: offer.name, quantity: a.quantity, unitPrice: offer.price, amount: offer.price * a.quantity };
      }),
    ];
    const seconds = options.holdSeconds ?? 600;
    return { orderId: 700 + spy.cartBodies.length, status: 'DRAFT', lines, total: lines.reduce((t, l) => t + l.amount, 0), currency: 'EUR',
      holdsExpireAt: localIso(new Date(Date.now() + seconds * 1000)) };
  }
  return { spy, bookings };
}

export async function openTrips(page: Page) {
  await page.goto('/');
  await page.getByRole('button', { name: /Trips|My trips/ }).first().click();
  await page.getByText('DEMO-CHECKIN-1').waitFor();
}

/** The trip card of a demo booking. */
export const tripCard = (page: Page, reference: string) => page.locator('.booking-card', { hasText: reference });

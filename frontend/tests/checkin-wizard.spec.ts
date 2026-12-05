import { expect, test, type Page } from '@playwright/test';
import { mockCheckin, openTrips, tripCard, type MockOptions } from './checkin-mock';

// Check-in phase 3: the customer's check-in wizard (docs/features/checkin-design.md §4, §11), on the demo bookings.

async function startCheckin(page: Page, reference: string, bookingFlightId: number, options: MockOptions = {}) {
  const mock = await mockCheckin(page, options);
  await openTrips(page);
  await tripCard(page, reference).getByTestId(`checkin-${bookingFlightId}`).getByRole('button', { name: 'Check-in' }).click();
  return mock;
}

async function confirmTravellers(page: Page) {
  await expect(page.getByRole('heading', { name: 'Confirm travellers' })).toBeVisible();
  for (const box of await page.getByRole('checkbox', { name: /These details are correct/ }).all()) await box.check();
  await page.getByRole('button', { name: 'Continue' }).click();
}

async function declareAndConfirm(page: Page) {
  await expect(page.getByRole('heading', { name: 'Declarations' })).toBeVisible();
  await page.getByRole('checkbox', { name: /no dangerous goods/ }).check();
  await page.getByRole('checkbox', { name: /conditions of carriage/ }).check();
  await page.getByRole('button', { name: 'Continue' }).click();
  await expect(page.getByRole('heading', { name: 'Confirm check-in' })).toBeVisible();
}

const seatButton = (page: Page, traveller: number, seat: string) => page.getByTestId(`seat-map-${traveller}`).getByRole('button', { name: new RegExp(`^${seat},`) });

test('a domestic trip has no documents step, shows the refund warning and ends with boarding passes', async ({ page }) => {
  const { spy } = await startCheckin(page, 'DEMO-CHECKIN-1', 1001);
  await expect(page.getByTestId('checkin-steps')).not.toContainText('Documents');
  // Personal details are only confirmed, never edited.
  await expect(page.getByText('Ana Popescu')).toBeVisible();
  await expect(page.locator('input[name="firstName"]')).toHaveCount(0);
  await expect(page.getByRole('button', { name: 'Continue' })).toBeDisabled();
  await confirmTravellers(page);
  await expect.poll(() => spy.confirmations.map(c => c.document ?? null)).toEqual([null, null]);

  await expect(page.getByRole('heading', { name: 'Seats & extras' })).toBeVisible();
  await page.getByRole('button', { name: 'Continue without extras' }).click();
  await declareAndConfirm(page);

  await expect(page.getByTestId('refund-warning')).toContainText('After check-in you can no longer cancel this booking for a refund.');
  const finish = page.getByRole('button', { name: 'Complete check-in' });
  await expect(finish).toBeDisabled();
  await page.getByRole('checkbox', { name: /I understand/ }).check();
  await finish.click();
  expect(spy.completes.at(-1)).toEqual({ dangerousGoodsDeclared: true, termsAccepted: true, noRefundAcknowledged: true });

  await expect(page.getByRole('heading', { name: 'Your boarding passes' })).toBeVisible();
  const passes = page.getByTestId('boarding-pass');
  await expect(passes).toHaveCount(2);
  const first = passes.first();
  for (const text of ['Ana Popescu', 'RO951', 'OTP', 'CLJ', 'Seat', '04B', 'Boarding', 'Gate', 'B12', 'Group', '2', 'Seq.']) await expect(first).toContainText(text);
  await expect(first.getByRole('img', { name: /QR code/ })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Print boarding passes' })).toBeVisible();
});

test('the boarding passes print alone and a missing gate shows TBA', async ({ page }) => {
  await mockCheckin(page);
  await openTrips(page);
  await tripCard(page, 'DEMO-CHECKIN-4').getByRole('button', { name: 'Checked in · Boarding passes' }).click();
  const pass = page.getByTestId('boarding-pass').first();
  await expect(pass).toContainText('Gate');
  await expect(pass).toContainText('TBA');
  await expect(pass).toContainText('12A');
  await page.emulateMedia({ media: 'print' });
  await expect(page.locator('header.nav')).toBeHidden();
  await expect(page.getByRole('button', { name: 'Print boarding passes' })).toBeHidden();
  await expect(pass).toBeVisible();
});

test('an international trip asks for a document, prefilled from the booking, and explains the rules', async ({ page }) => {
  const { spy } = await startCheckin(page, 'DEMO-CHECKIN-3', 1003);
  await expect(page.getByTestId('checkin-steps')).toContainText('Documents');
  await confirmTravellers(page);

  await expect(page.getByRole('heading', { name: 'Travel documents' })).toBeVisible();
  const maria = page.getByTestId('document-1031'), paul = page.getByTestId('document-1032');
  await expect(maria.getByLabel('Document number')).toHaveValue('RO2345678');
  await expect(maria.getByLabel('Nationality')).toHaveValue('RO');
  await expect(maria.getByLabel('Document type')).toContainText('National ID card');
  await expect(page.getByText(/national ID card is accepted because every flight of this trip stays within the EU, EEA or Switzerland/)).toBeVisible();

  // Client-side checks with clear messages before anything is sent.
  await paul.getByLabel('Document number').fill('ab');
  await page.getByRole('button', { name: 'Continue' }).click();
  await expect(paul).toContainText('Enter 5 to 20 letters or digits');
  expect(spy.confirmations.length).toBe(0);

  for (const [box, number] of [[maria, 'RO2345678'], [paul, 'X1234567']] as const) {
    await box.getByLabel('Document number').fill(number);
    await box.getByLabel('Nationality').fill('RO');
    await box.getByLabel('Issuing country').fill('RO');
    await box.getByLabel('Expiry date').fill('2020-01-01');
  }
  await page.getByRole('button', { name: 'Continue' }).click();
  await expect(maria).toContainText('must still be valid');
  expect(spy.confirmations.length).toBe(0);

  await paul.getByLabel('Document type').selectOption('NATIONAL_ID');
  for (const box of [maria, paul]) await box.getByLabel('Expiry date').fill('2035-05-01');
  await page.getByRole('button', { name: 'Continue' }).click();
  await expect(page.getByRole('heading', { name: 'Seats & extras' })).toBeVisible();
  expect(spy.confirmations.map(c => c.document.type)).toEqual(['PASSPORT', 'NATIONAL_ID']);
  expect(spy.confirmations[1].document).toEqual({ type: 'NATIONAL_ID', number: 'X1234567', nationality: 'RO', issuingCountry: 'RO', expiryDate: '2035-05-01' });
});

test('a document rejected by the server shows a clear message, not a code', async ({ page }) => {
  await startCheckin(page, 'DEMO-CHECKIN-2', 1002);
  await confirmTravellers(page);
  for (const [id, number] of [[1021, 'EXP12345'], [1022, 'RO7654321']] as const) {
    const box = page.getByTestId(`document-${id}`);
    await box.getByLabel('Document number').fill(number);
    await box.getByLabel('Issuing country').fill('RO');
    await box.getByLabel('Expiry date').fill('2035-05-01');
  }
  // The mock backend refuses document numbers starting with EXP as expired (the server has the final word).
  await page.getByRole('button', { name: 'Continue' }).click();
  await expect(page.getByRole('alert')).toContainText('expires before the end of the trip');
  await expect(page.getByRole('alert')).not.toContainText('DOCUMENT_EXPIRED');
  await expect(page.getByRole('heading', { name: 'Travel documents' })).toBeVisible();
});

test('the cart is saved in the backend, Priority Boarding makes the standard seat free and one payment is made', async ({ page }) => {
  const { spy } = await startCheckin(page, 'DEMO-CHECKIN-1', 1001);
  await confirmTravellers(page);
  const notice = page.getByTestId('priority-notice-1011');
  await expect(notice).toContainText('Seat selection is paid. With Priority Boarding, standard seats are free (you only pay the surcharge for special seats).');
  await expect(seatButton(page, 0, '04A')).toHaveAttribute('aria-label', /€8(\.00)?,/);
  await expect(seatButton(page, 0, '12A')).toBeDisabled();

  await seatButton(page, 0, '04A').click();
  await expect.poll(() => spy.cartBodies.length).toBe(1);
  expect(spy.cartBodies[0].seats).toEqual([{ passengerId: 1011, segmentId: 10011, aircraftSeatId: 3 }]);
  await expect(page.getByTestId('checkin-cart')).toContainText('Seat 04A');
  await expect(page.getByTestId('checkin-cart-total')).toContainText('€8');
  await expect(page.getByTestId('hold-countdown')).toContainText(/Seats held for \d+:\d\d/);

  const mapsBefore = spy.seatMapCalls;
  await notice.getByRole('button', { name: 'Add Priority Boarding' }).click();
  await expect.poll(() => spy.cartBodies.at(-1)?.addons).toEqual([{ passengerId: 1011, addonId: 7, quantity: 1 }]);
  await expect.poll(() => spy.seatMapCalls).toBeGreaterThan(mapsBefore);
  await expect(page.getByTestId('priority-notice-1011')).toContainText('Priority Boarding: standard seats included');
  await expect(seatButton(page, 0, '04B')).toHaveAttribute('aria-label', /Included,/);
  await expect(seatButton(page, 0, '01A')).toHaveAttribute('aria-label', /€12(\.00)?,/);
  // The other traveller still pays the full price.
  await expect(seatButton(page, 1, '04B')).toHaveAttribute('aria-label', /€8(\.00)?,/);
  await expect(page.getByTestId('checkin-cart-total')).toContainText('€15');

  await page.getByRole('button', { name: 'Continue to payment' }).click();
  await expect(page.getByRole('heading', { name: 'Payment' })).toBeVisible();
  await page.getByRole('button', { name: /Simulate successful payment/ }).dblclick();
  await expect(page.getByRole('heading', { name: 'Declarations' })).toBeVisible();
  expect(spy.payments.length).toBe(1);
  expect(spy.payments[0].idempotencyKey).toMatch(/.{8,}/);
});

test('a failed payment says so clearly and the traveller can continue without extras', async ({ page }) => {
  const { spy } = await startCheckin(page, 'DEMO-CHECKIN-1', 1001, { paymentFails: true });
  await confirmTravellers(page);
  await seatButton(page, 0, '01A').click();
  await expect(page.getByTestId('checkin-cart-total')).toContainText('€20');
  await page.getByRole('button', { name: 'Continue to payment' }).click();
  await page.getByRole('button', { name: /Simulate failed payment/ }).click();
  await expect(page.getByRole('alert')).toContainText('The payment did not go through. Nothing was charged.');
  await page.getByRole('button', { name: /Continue without extras/ }).click();
  await expect(page.getByRole('heading', { name: 'Declarations' })).toBeVisible();
  await expect(page.getByText(/a free seat will be assigned automatically/i)).toBeVisible();
  expect(spy.payments.length).toBe(1);
});

test('when the 10-minute hold runs out the seats are released and the cart can be rebuilt', async ({ page }) => {
  const { spy } = await startCheckin(page, 'DEMO-CHECKIN-1', 1001, { holdSeconds: 2 });
  await confirmTravellers(page);
  await seatButton(page, 0, '04C').click();
  await expect(page.getByTestId('hold-countdown')).toContainText('Seats held for');
  await expect(page.getByRole('alert')).toContainText('Your seats were held for 10 minutes and have been released.', { timeout: 10_000 });
  await expect(page.getByRole('button', { name: 'Continue to payment' })).toBeDisabled();
  const before = spy.cartBodies.length;
  await page.getByRole('button', { name: 'Rebuild cart' }).click();
  await expect.poll(() => spy.cartBodies.length).toBe(before + 1);
  expect(spy.cartBodies.at(-1).seats).toEqual([{ passengerId: 1011, segmentId: 10011, aircraftSeatId: 5 }]);
});

test('a hold that expired on the server is explained at payment and the cart can be rebuilt', async ({ page }) => {
  await startCheckin(page, 'DEMO-CHECKIN-1', 1001, { payHoldExpired: true });
  await confirmTravellers(page);
  await seatButton(page, 0, '01B').click();
  await page.getByRole('button', { name: 'Continue to payment' }).click();
  await page.getByRole('button', { name: /Simulate successful payment/ }).click();
  await expect(page.getByRole('alert')).toContainText('Your seats were held for 10 minutes and have been released.');
  await expect(page.getByRole('alert')).not.toContainText('HOLD_EXPIRED');
  await expect(page.getByRole('button', { name: 'Rebuild cart' })).toBeVisible();
});

test('a seat taken by someone else is explained and the map is reloaded', async ({ page }) => {
  // 04C looks free on the map, but another traveller takes it before this cart is saved.
  const { spy } = await startCheckin(page, 'DEMO-CHECKIN-1', 1001, { seatTakenOnSave: 5 });
  await confirmTravellers(page);
  const maps = spy.seatMapCalls;
  await seatButton(page, 0, '04C').click();
  await expect(page.getByRole('alert')).toContainText('That seat was just taken by another traveller. Please choose another seat.');
  await expect(page.getByRole('alert')).not.toContainText('SEAT_TAKEN');
  await expect.poll(() => spy.seatMapCalls).toBeGreaterThan(maps);
  await expect(page.getByTestId('checkin-cart')).toContainText('Nothing chosen yet.');
});

test('a session that was left resumes at the step it reached, with the saved cart', async ({ page }) => {
  await startCheckin(page, 'DEMO-CHECKIN-1', 1001, { startWithCart: true });
  await expect(page.getByRole('heading', { name: 'Seats & extras' })).toBeVisible();
  await expect(page.getByTestId('checkin-cart')).toContainText('Seat 01A');
  await expect(page.getByTestId('hold-countdown')).toBeVisible();
});

test('a window that closed in the meantime shows a clear message instead of a code', async ({ page }) => {
  await startCheckin(page, 'DEMO-CHECKIN-1', 1001, { startFails: 'CHECKIN_CLOSED' });
  await expect(page.getByRole('alert')).toContainText('Check-in for this flight has closed.');
  await expect(page.getByRole('alert')).not.toContainText('CHECKIN_CLOSED');
  await expect(page.getByRole('button', { name: 'Back to my trips' })).toBeVisible();
});

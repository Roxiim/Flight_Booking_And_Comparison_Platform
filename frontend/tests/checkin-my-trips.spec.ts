import { expect, test } from '@playwright/test';
import { mockCheckin, openTrips, tripCard } from './checkin-mock';

// Check-in phase 3: "My trips" shows the check-in of every direction from the booking list (no call per booking),
// and hides the cancel button after check-in with the CHECKED_IN reason explained.

test('an open window shows the Check-in button on that direction', async ({ page }) => {
  await mockCheckin(page);
  await openTrips(page);
  const card = tripCard(page, 'DEMO-CHECKIN-1');
  await expect(card.getByTestId('checkin-1001')).toContainText('OTP → CLJ');
  await expect(card.getByTestId('checkin-1001').getByRole('button', { name: 'Check-in' })).toBeEnabled();
});

test('a window that is not open yet says when it opens in the airport local time', async ({ page }) => {
  const { bookings } = await mockCheckin(page);
  await openTrips(page);
  const card = tripCard(page, 'DEMO-CHECKIN-3');
  // Outbound open, return not open yet: only one traveller has Priority Boarding.
  await expect(card.getByTestId('checkin-1003').getByRole('button', { name: 'Check-in' })).toBeEnabled();
  const back = card.getByTestId('checkin-1004');
  await expect(back.getByRole('button', { name: 'Check-in' })).toHaveCount(0);
  await expect(back).toContainText('Check-in opens in 14 days');
  const opens = bookings[2].directions[1].opensAt;
  const hhmm = `${String(opens.getHours()).padStart(2, '0')}:${String(opens.getMinutes()).padStart(2, '0')}`;
  await expect(back).toContainText(hhmm);
  await expect(back).toContainText('CDG local time');
});

test('after the window closes the direction says Check-in closed', async ({ page }) => {
  await mockCheckin(page);
  await openTrips(page);
  const row = tripCard(page, 'DEMO-CLOSED').getByTestId('checkin-1006');
  await expect(row).toContainText('Check-in closed');
  await expect(row.getByRole('button', { name: 'Check-in' })).toHaveCount(0);
});

test('after check-in the trip shows Checked in · Boarding passes, no cancel button and the reason', async ({ page }) => {
  await mockCheckin(page);
  await openTrips(page);
  const card = tripCard(page, 'DEMO-CHECKIN-4');
  const row = card.getByTestId('checkin-1005');
  await expect(row.getByRole('button', { name: 'Checked in · Boarding passes' })).toBeVisible();
  await expect(card.getByRole('button', { name: 'Cancel' })).toHaveCount(0);
  await expect(card).toContainText('Checked in');
  await expect(card.getByTestId('cancel-reason')).toContainText('After online check-in this booking can no longer be cancelled for a refund.');
  // A refundable trip that is not checked in keeps its cancel button.
  await expect(tripCard(page, 'DEMO-CHECKIN-2').getByRole('button', { name: 'Cancel' })).toBeVisible();

  await row.getByRole('button', { name: 'Checked in · Boarding passes' }).click();
  await expect(page.getByRole('heading', { name: 'Your boarding passes' })).toBeVisible();
  await expect(page.getByTestId('boarding-pass')).toHaveCount(2);
});

test('the trips page uses the summaries of the booking list, without a check-in call per booking', async ({ page }) => {
  await mockCheckin(page);
  const perBooking: string[] = [];
  page.on('request', request => { if (/\/bookings\/\d+\/checkin$/.test(request.url())) perBooking.push(request.url()); });
  await openTrips(page);
  await expect(tripCard(page, 'DEMO-CHECKIN-4').getByTestId('checkin-1005')).toBeVisible();
  expect(perBooking).toEqual([]);
});

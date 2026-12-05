// Online check-in (phase 3): types mirroring backend CheckinDtos, the API calls and clear messages for the error codes.
// The interface never computes prices or check-in windows: it shows what the backend returns.
import { api, ApiError } from './api';

export type CheckinDocument = { type:'PASSPORT'|'NATIONAL_ID'|null; number:string|null; nationality:string|null; issuingCountry:string|null; expiryDate:string|null };
export type CheckinPassenger = { id:number; firstName:string; lastName:string; dateOfBirth:string; priority:boolean; confirmed:boolean; document:CheckinDocument|null };
export type CheckinPassengerSeat = { passengerId:number; seatNumber:string|null; status:'ASSIGNED'|'HELD'|null };
export type CheckinSegment = { id:number; flightNumber:string; origin:string; destination:string; departureLocal:string; arrivalLocal:string; cabinClass:string; international:boolean; seats:CheckinPassengerSeat[] };
export type CheckinAddonOffer = { addonId:number; name:string; type:string; code:string|null; price:number; currency:string; maxQuantity:number; alreadyOwned:{passengerId:number;quantity:number}[] };
export type CartLine = { kind:'SEAT'|'ADDON'; passengerId:number; segmentId:number|null; aircraftSeatId:number|null; addonId:number|null; label:string; quantity:number; unitPrice:number; amount:number };
export type CheckinCart = { orderId:number|null; status:string|null; lines:CartLine[]; total:number; currency:string; holdsExpireAt:string|null };
export type CheckinSession = { id:number; bookingId:number; bookingReference:string; bookingFlightId:number; status:string; expiresAt:string;
  documentRequired:boolean; internationalSegmentIds:number[]; allowedDocumentTypes:('PASSPORT'|'NATIONAL_ID')[]; documentValidUntil:string|null;
  passengers:CheckinPassenger[]; segments:CheckinSegment[]; addonOffers:CheckinAddonOffer[]; cart:CheckinCart|null };
export type CheckinSeat = { aircraftSeatId:number; seatNumber:string; cabinClass:string; seatType:string|null; category:'STANDARD'|'FRONT_ROW'|'EXTRA_LEGROOM'|'EXIT_ROW';
  rowNumber:number; seatColumn:string; price:number; surcharge:number; priorityPrice:number; available:boolean; heldByThisCheckin:boolean };
export type CheckinSeatMap = { segmentId:number; aircraftId:number; aircraftModel:string; aisleAfterColumns:string; cabinClass:string; seats:CheckinSeat[] };
export type SeatItem = { passengerId:number; segmentId:number; aircraftSeatId:number };
export type AddonItem = { passengerId:number; addonId:number; quantity:number };
export type PaymentResult = { orderId:number; orderStatus:string; paymentId:number|null; paymentStatus:string|null; transactionReference:string|null; amount:number; currency:string };
export type BoardingPass = { id:number; bookingReference:string; passengerId:number; passengerName:string; segmentId:number; flightNumber:string; origin:string; destination:string;
  date:string; departureLocal:string; seat:string; boardingTime:string; gate:string|null; group:number; sequence:number; status:'VALID'|'VOID'; qrPngDataUri:string|null };
export type CheckinCompleted = { checkinId:number; status:string; boardingPasses:BoardingPass[] };

const json = (body:unknown):RequestInit => ({ body: JSON.stringify(body) });
export const checkinApi = {
  start: (bookingId:number, bookingFlightId:number) => api<CheckinSession>(`/bookings/${bookingId}/checkins`, { method:'POST', ...json({ bookingFlightId }) }),
  session: (id:number) => api<CheckinSession>(`/checkins/${id}`),
  confirm: (id:number, passengerId:number, document:Omit<CheckinDocument,'type'>&{type:string}|null) =>
    api<CheckinPassenger>(`/checkins/${id}/passengers/${passengerId}`, { method:'PUT', ...json(document ? { confirmed:true, document } : { confirmed:true }) }),
  seatMap: (id:number, segmentId:number) => api<CheckinSeatMap>(`/checkins/${id}/segments/${segmentId}/seats`),
  saveCart: (id:number, seats:SeatItem[], addons:AddonItem[]) => api<CheckinCart>(`/checkins/${id}/cart`, { method:'PUT', ...json({ seats, addons }) }),
  clearCart: (id:number) => api<void>(`/checkins/${id}/cart`, { method:'DELETE' }),
  pay: (id:number, orderId:number, successful:boolean, idempotencyKey:string) =>
    api<PaymentResult>(`/checkins/${id}/payment`, { method:'POST', ...json({ orderId, paymentMethod:'CARD', successful, idempotencyKey }) }),
  complete: (id:number) => api<CheckinCompleted>(`/checkins/${id}/complete`, { method:'POST', ...json({ dangerousGoodsDeclared:true, termsAccepted:true, noRefundAcknowledged:true }) }),
  boardingPasses: (id:number) => api<BoardingPass[]>(`/checkins/${id}/boarding-passes`),
};

/** Error codes of the check-in API ("[CODE] message") turned into messages for travellers. */
const MESSAGES:Record<string,string> = {
  CHECKIN_NOT_OPEN: 'Check-in is not open yet for this flight.',
  CHECKIN_CLOSED: 'Check-in for this flight has closed.',
  BOOKING_NOT_CONFIRMED: 'Check-in is available once the booking is paid and confirmed.',
  ALREADY_CHECKED_IN: 'You have already checked in for this flight. Your boarding passes are ready.',
  SESSION_EXPIRED: 'Your check-in session timed out after a period of inactivity. Start check-in again; what you confirmed is kept.',
  SEAT_TAKEN: 'That seat was just taken by another traveller. Please choose another seat.',
  SEAT_ALREADY_ASSIGNED: 'This traveller already has a seat on this flight; it cannot be changed at check-in.',
  SEAT_ALREADY_IN_CART: 'That seat is already chosen for another traveller.',
  SEAT_NOT_ON_SEGMENT: 'That seat does not exist on this aircraft. Please choose another seat.',
  HOLD_EXPIRED: 'Your seats were held for 10 minutes and have been released. Rebuild your cart to hold them again.',
  ORDER_NOT_DRAFT: 'This cart has already been paid or closed. Your check-in was refreshed.',
  UNPAID_EXTRAS: 'Some extras in your cart are not paid yet. Pay for them or continue without extras.',
  ADDON_LIMIT: 'That is more than the allowed quantity of this extra for one traveller.',
  ADDON_NOT_OFFERED: 'This extra is not available on this flight.',
  DOCUMENT_REQUIRED: 'A travel document is required for every traveller on this international trip.',
  DOCUMENT_EXPIRED: 'The travel document expires before the end of the trip. Use a document that is still valid on the return date.',
  DOCUMENT_TYPE_NOT_ALLOWED: 'A national ID card is accepted only when every flight stays within the EU, EEA or Switzerland. Please use a passport.',
  INVALID_DOCUMENT_NUMBER: 'The document number should have 5 to 20 letters or digits.',
  INVALID_COUNTRY: 'Use a valid two-letter country code, for example RO, FR or DE.',
  PASSENGERS_NOT_CONFIRMED: 'Please confirm the details of every traveller first.',
  DECLARATIONS_REQUIRED: 'Please accept both declarations before completing check-in.',
  NO_SEAT_AVAILABLE: 'There is no free seat left in your cabin. Please contact the airline.',
};

export function errorCode(error:unknown):string|null {
  const match = error instanceof Error ? /^\[([A-Z_]+)\]/.exec(error.message) : null;
  return match ? match[1] : null;
}

export function checkinMessage(error:unknown):string {
  const code = errorCode(error);
  if (code && MESSAGES[code]) return MESSAGES[code];
  if (error instanceof ApiError || error instanceof Error) return error.message.replace(/^\[[A-Z_]+\]\s*/, '');
  return 'Something went wrong. Please try again.';
}

export const money = (n:number, currency = 'EUR') => new Intl.NumberFormat('en-US', { style:'currency', currency, maximumFractionDigits:2, minimumFractionDigits:0 }).format(n);

/** A backend local wall time ("2026-12-05T17:00:00") shown as is, without converting it to the browser time zone. */
export function localWallTime(value:string, withDate = true):string {
  const [date, time = '00:00'] = value.split('T');
  const [y, m, d] = date.split('-').map(Number);
  const day = new Date(Date.UTC(y, m - 1, d)).toLocaleDateString('en-GB', { timeZone:'UTC', weekday:'short', day:'numeric', month:'short' });
  return withDate ? `${day}, ${time.slice(0, 5)}` : time.slice(0, 5);
}

/** A backend local date ("2026-12-05" or a local date-time) as "Sat, 5 Dec 2026". */
export function localDate(value:string):string {
  const [y, m, d] = value.slice(0, 10).split('-').map(Number);
  return new Date(Date.UTC(y, m - 1, d)).toLocaleDateString('en-GB', { timeZone:'UTC', weekday:'short', day:'numeric', month:'short', year:'numeric' });
}

/** "in 14 days" / "in 5 h" / "in 20 min" until an instant given by the backend. */
export function untilText(instant:string, now = Date.now()):string {
  const minutes = Math.max(0, (new Date(instant).getTime() - now) / 60_000);
  if (minutes >= 48 * 60) return `in ${Math.round(minutes / 1440)} days`;
  if (minutes >= 90) return `in ${Math.round(minutes / 60)} h`;
  return `in ${Math.max(1, Math.round(minutes))} min`;
}

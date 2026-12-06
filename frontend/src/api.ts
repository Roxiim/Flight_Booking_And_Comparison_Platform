export type User = { id: number; firstName: string; lastName: string; email: string; role: 'CUSTOMER'|'AIRLINE_ADMIN'|'PLATFORM_ADMIN'; airlineId?: number; active?: boolean; phoneNumber?: string|null };
export type Airport = { id: number; name: string; iataCode: string; city: string; country: string; timezone?: string|null; countryCode?: string|null };
export type Airline={id:number;name:string;code:string};
export type Aircraft={id:number;airlineId:number;airlineName:string;model:string;registrationNumber:string;totalSeats:number;aisleAfterColumns:string;standardSeatPrice:number};
export type FlightFareAdmin={id:number;flightId:number;fareName:string;price:number;currency:string;personalItemIncluded:boolean|null;cabinBagIncluded:boolean|null;checkedBagsIncluded:number|null;checkedBagWeightKg:number|null;changesAllowed:boolean|null;refundAllowed:boolean|null;personalItemLengthCm:number;personalItemWidthCm:number;personalItemHeightCm:number;baseTicket:boolean};
export type FlightAirport={id:number;name:string;iataCode:string;city:string;country:string};
export type AdminFlightSegment={id:number;sequenceNumber:number;airlineId:number;airlineName:string;aircraftId:number;aircraftModel:string;flightNumber:string;origin:FlightAirport;destination:FlightAirport;departureTime:string;arrivalTime:string;durationMinutes:number;layoverAfterMinutes:number|null};
export type DescriptiveService={id:number;name:string;description:string|null};
export type AirlineServiceCatalog={sharedServices:DescriptiveService[];airlineServices:DescriptiveService[]};
export type AdminFlight={scheduleGenerated?:boolean;id:number;airlineId:number;airlineName:string;aircraftId:number;aircraftModel:string;flightNumber:string;origin:FlightAirport;destination:FlightAirport;departureTime:string;arrivalTime:string;numberOfStops:number;status:'SCHEDULED'|'DELAYED'|'CANCELLED'|'COMPLETED';itineraryComplete:boolean;totalDurationMinutes:number;segments:AdminFlightSegment[];fares:FlightFareAdmin[];services:DescriptiveService[]};
// Audit 03, group 3 (A-08): server-side pages and lightweight pickers for the airline admin.
export type PageOf<T>={content:T[];page:number;size:number;totalElements:number;totalPages:number;first:boolean;last:boolean};
export type AdminFlightList={flights:PageOf<AdminFlight>;bookedFlightIds:number[]};
export type AdminFlightOption={id:number;flightNumber:string;origin:string;destination:string;departureTime:string;status:AdminFlight['status'];owned:boolean;segments:{id:number;sequenceNumber:number;flightNumber:string;origin:string;destination:string;departureTime:string;operatedByAirline:boolean;gate?:string|null}[]};
export type AdminPricingSummary={flights:number;flightsWithBaseFare:number;configuredFares:number;addonOffers:number;baggageOffers:number};
export type AirlineAdminDashboard={airline:Airline;statistics:{totalFlights:number;upcomingFlights:number;activeFlights:number;cancelledFlights:number;totalBookings:number;passengerCount:number};upcomingDepartures:AdminFlight[]};
export type AirlineAdminSegmentRequest={aircraftId:number;originAirportId:number;destinationAirportId:number;flightNumber:string;departureTime:string;arrivalTime:string};
export type AirlineAdminFlightRequest={segments:AirlineAdminSegmentRequest[];basePrice:number;currency:string};
export type AdminAircraft={id:number;airlineId:number;airlineName:string;model:string;registrationNumber:string;totalSeats:number;aisleAfterColumns:string;standardSeatPrice:number};
export type AdminAircraftSummary={aircraft:AdminAircraft;configuredSeats:number;associatedFlights:number};
export type AdminAircraftSeat={id:number;aircraftId:number;seatNumber:string;cabinClass:'ECONOMY'|'PREMIUM_ECONOMY'|'BUSINESS'|'FIRST';seatType:'WINDOW'|'MIDDLE'|'AISLE'|null;rowNumber:number;seatColumn:string;category:'STANDARD'|'FRONT_ROW'|'EXTRA_LEGROOM'|'EXIT_ROW';additionalPrice:number};
export type AdminAircraftDetails={aircraft:AdminAircraft;seats:AdminAircraftSeat[];associatedFlights:number;categoryCounts:Record<string,number>};
export type AdminSeatRequest={seatNumber:string;cabinClass:'ECONOMY'|'PREMIUM_ECONOMY'|'BUSINESS'|'FIRST';seatType:'WINDOW'|'MIDDLE'|'AISLE'|null;category:'STANDARD'|'FRONT_ROW'|'EXTRA_LEGROOM'|'EXIT_ROW';additionalPrice:number;rowNumber:number;seatColumn:string};
export type AdminFlightSeatConfiguration={flightId:number;segmentId:number;aircraftId:number;aircraftModel:string;aisleAfterColumns:string;route:FlightAirport[];seats:{seat:AdminAircraftSeat;available:boolean}[]};
export type AdminBookingAddon={name:string;type:string;baggageWeightKg:number|null;quantity:number;unitPriceAtBooking:number|null;lineTotalAtBooking:number|null};
export type AdminBookingPassenger={id:number;firstName:string;lastName:string;seats:{flightSegmentId:number;flightNumber:string;seatNumber:string;category:string|null;priceAtBooking:number|null}[];personalItemIncluded:boolean;personalItemDimensions:string|null;addOns:AdminBookingAddon[]};
export type AdminBookingSegment={id:number;sequenceNumber:number;flightNumber:string;airlineName:string;from:{iataCode:string;city:string;name:string};to:{iataCode:string;city:string;name:string};departureTime:string;arrivalTime:string;aircraftModel:string;passengerCount:number;passengers:AdminBookingPassenger[]};
export type AdminBookingLeg={bookingFlightId:number;flightId:number;fareName:string;pricePerPassengerAtBooking:number|null;currency:string|null;segments:AdminBookingSegment[]};
export type AdminBookingSummary={id:number;bookingReference:string;createdAt:string;customerName:string;status:string;paymentStatus:string|null;passengerCount:number;totalAmount:number|null;currency:string|null;amountIsBookingWide:boolean;flights:AdminBookingLeg[]};
export type AdminBookingsPage={content:AdminBookingSummary[];totalElements:number;totalPages:number;page:number;size:number};
export type AdminBookingsResponse={statistics:{totalBookings:number;confirmedBookings:number;cancelledBookings:number;pendingBookings:number;passengerCount:number};bookings:AdminBookingsPage};
export type AdminBookingDetails={booking:AdminBookingSummary;customer:{name:string;email:string};passengers:AdminBookingPassenger[];payments:{status:string;method:string|null;amount:number;currency:string;transactionReference:string|null;paymentDate:string|null}[]};
export type AdminManifestPassenger={passengerName:string;bookingReference:string;bookingStatus:string;flightId:number;segmentId:number;flightNumber:string;fromIata:string;toIata:string;departureTime:string;seatNumber:string|null;seatCategory:string|null;seatPrice:number|null;paymentStatus:string|null;personalItemIncluded:boolean;personalItemDimensions:string|null;baggageAndServices:AdminBookingAddon[];checkedIn:boolean;boardingGroup:number|null;boardingSequence:number|null};
export type AdminManifestPage={content:AdminManifestPassenger[];totalElements:number;totalPages:number;page:number;size:number};
export type Segment = { id: number; sequenceNumber: number; airline: {id:number; name:string; code:string}; flightNumber:string; origin:Airport; destination:Airport; departureTime:string; arrivalTime:string; durationMinutes:number; services?:DescriptiveService[] };
export type Fare = { fareId:number; fareName:string; pricePerPassenger:number; totalPrice:number; currency:string; cabinClass:string|null; personalItemIncluded:boolean|null; personalItemLengthCm?:number; personalItemWidthCm?:number; personalItemHeightCm?:number; cabinBagIncluded:boolean|null; checkedBagsIncluded:number|null; checkedBagWeightKg:number|null; changesAllowed:boolean|null; refundAllowed:boolean|null; includedServices:DescriptiveService[] };
export type Itinerary = { itineraryId:number; airline:{id:number;name:string;code:string}; airlineLogoUrl:string|null; origin:Airport; destination:Airport; departureTime:string; arrivalTime:string; totalDurationMinutes:number; numberOfStops:number; segments:Segment[]; layovers:{airport:Airport;durationMinutes:number}[]; fares:Fare[]; lowestPricePerPassenger:number; lowestTotalPrice:number; currency:string; passengerCount:number; availableSeats:number; cabinAvailability:{cabinClass:string;availableSeats:number}[] };
export type SearchResponse = { outbound:{content:Itinerary[];totalElements:number;totalPages:number;number:number;size:number}; returnFlights?:{content:Itinerary[];totalElements:number;totalPages:number;number:number;size:number}; facets:{airlines:{id:number;name:string;code:string}[];stops:number[];cabinClasses:string[];baggageIncludedAvailable:boolean}; recommendations?:{cheapest?:Itinerary;shortest?:Itinerary;bestValue?:Itinerary;bestValueFormula?:string} };
export type Recommendation = { itineraryId:number; rank:number; score:number; categories:string[]; flight:Itinerary; selectedFare:{fare:Fare}; normalizedCriteria:{price:number;duration:number;stops:number;baggage:number}; explanation:{text:string;source:'JAVA'|'LLM_ASSISTED'} };
export type RecommendationResponse = { recommendations:Recommendation[]; scoringFormula:string };
export type BookingSummary = { id:number;userId:number;bookingReference:string;status:string;totalPrice:number;currency:string;createdAt:string;expiresAt:string|null;cancellable?:boolean|null;cancellationBlockedReason?:string|null;originIataCode?:string|null;destinationIataCode?:string|null;firstDepartureTime?:string|null;roundTrip?:boolean|null;cancelledByAirline?:boolean|null;/** check-in phase 3: one entry per direction, computed by the backend */checkin?:CheckinDirectionSummary[]|null };
/** Check-in window of one direction (backend CheckinWindow). status: NOT_OPEN, OPEN, IN_PROGRESS, COMPLETED, CLOSED or VOID. */
export type CheckinDirectionSummary = { bookingFlightId:number; direction:'OUTBOUND'|'RETURN'; checkinId:number|null; origin:string; destination:string; departureLocal:string; status:string; opensAt:string; closesAt:string; opensAtLocal:string; closesAtLocal:string; priorityWindow:boolean; blockedReason:string|null };
export type BookingQuote = { currency:string; total:number; lines:{kind:string;label:string;flightId:number;passengerIndex:number|null;amount:number}[] };
export type BookingDetails = { booking:BookingSummary; passengers:{id:number;firstName:string;lastName:string;dateOfBirth:string;passportNumber:string|null;nationality:string|null}[]; flights:{bookingFlightId:number;flightId:number;flightNumber:string;originIataCode:string;destinationIataCode:string;departureTime:string;arrivalTime:string;fareId:number;fareName:string;priceAtBooking:number;personalItemIncluded:boolean|null;personalItemLengthCm:number;personalItemWidthCm:number;personalItemHeightCm:number;checkedBagsIncluded:number|null;segments:Segment[];seats:{id:number;seatNumber:string;passengerName:string;seatPrice:number;seatType:string|null;category:string|null}[];addons:{addonName:string;quantity:number;lineTotal:number}[]}[];payments:{id:number;amount:number;currency:string;status:string;transactionReference:string|null}[];tickets:{ticketId:string;passengerId:number;passengerName:string;flightSegmentId:number;flightNumber:string;status:string;qrImageDataUri:string|null}[] };
export type SeatOption={aircraftSeatId:number;aircraftId:number;seatNumber:string;cabinClass:string;seatType:string;available:boolean;rowNumber:number;seatColumn:string;category:'STANDARD'|'FRONT_ROW'|'EXTRA_LEGROOM'|'EXIT_ROW';additionalPrice:number;/** check-in phase 1: standard price of the aircraft + surcharge */price:number;surcharge:number;priorityPrice:number};
export type SeatMap={aircraftId:number;aircraftModel:string;aisleAfterColumns:string;seats:SeatOption[]};
export type Addon={id:number;name:string;description:string;price:number;currency:string;type:'BAGGAGE'|'SERVICE'|'SPORTS_EQUIPMENT'|'OTHER';baggageWeightKg:number|null;/** system add-on (e.g. PRIORITY_BOARDING): cannot be deleted */code?:string|null;system?:boolean};
export type FlightAddonOffer={addonId:number;name:string;description:string;type:string;baggageWeightKg:number|null;price:number;currency:string;/** system code, e.g. PRIORITY_BOARDING; null for ordinary add-ons */code?:string|null};
export type AdminFlightAddonOffer=FlightAddonOffer&{flightId:number};
export type CalendarDay={date:string;cheapestPrice:number|null;currency:string|null;availableItineraries:number};
export type FlightCalendar={origin:string;destination:string;month:string;passengers:number;cabinClass:string|null;cheapestDate:string|null;days:CalendarDay[]};
export type FlightAlternatives={origin:string;destination:string;requestedDate:string;passengers:number;alternatives:(CalendarDay&{itineraries:Itinerary[]})[]};
const base = import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080/api/v1';
export class ApiError extends Error { constructor(message:string, public status:number) { super(message); } }
export async function api<T>(path:string, init:RequestInit = {}):Promise<T> {
  const token = sessionStorage.getItem('wayfarer_token');
  const headers = new Headers(init.headers);
  if (init.body && !headers.has('Content-Type')) headers.set('Content-Type','application/json');
  if (token) headers.set('Authorization',`Bearer ${token}`);
  let response:Response;
  try { response = await fetch(`${base}${path}`,{...init,headers}); }
  catch { throw new ApiError('Could not connect to the flight service. Check that the backend is running.',0); }
  if (response.status === 401) { sessionStorage.removeItem('wayfarer_token'); sessionStorage.removeItem('wayfarer_user'); window.dispatchEvent(new Event('auth-expired')); }
  if (!response.ok) {
    let message = `Request failed (${response.status})`;
    try { const body = await response.json() as {message?:string;detail?:string}; message = body.message || body.detail || message; } catch { /* response may have no JSON body */ }
    throw new ApiError(message,response.status);
  }
  if (response.status === 204) return undefined as T;
  return response.json() as Promise<T>;
}
export async function downloadApi(path:string, fileName:string):Promise<void> {
  const token=sessionStorage.getItem('wayfarer_token');
  const headers=new Headers(); if(token)headers.set('Authorization',`Bearer ${token}`);
  let response:Response;
  try{response=await fetch(`${base}${path}`,{headers});}catch{throw new ApiError('Could not connect to the flight service. Check that the backend is running.',0);}
  if(!response.ok){let message=`Request failed (${response.status})`;try{const body=await response.json() as {message?:string;detail?:string};message=body.message||body.detail||message;}catch{/* non JSON error */}throw new ApiError(message,response.status);}
  const url=URL.createObjectURL(await response.blob());const link=document.createElement('a');link.href=url;link.download=fileName;document.body.appendChild(link);link.click();link.remove();URL.revokeObjectURL(url);
}
export const query = (values:Record<string,string|number|boolean|undefined|null>) => { const p=new URLSearchParams(); Object.entries(values).forEach(([k,v])=>{if(v!==undefined&&v!==null&&v!=='')p.set(k,String(v));}); return p.toString(); };

// Audit 03, M-3 (D12): recurring schedules managed by the airline admin.
export type Weekday='MONDAY'|'TUESDAY'|'WEDNESDAY'|'THURSDAY'|'FRIDAY'|'SATURDAY'|'SUNDAY';
export type ScheduleRecurrence='DAILY'|'WEEKLY'|'INTERVAL';
export type ScheduleAirport={id:number;iataCode:string;city:string;timezone?:string|null};
export type ScheduleAircraft={id:number;model:string;registrationNumber:string};
export type AdminSchedule={id:number;flightNumber:string;connectionFlightNumber:string|null;aircraft:ScheduleAircraft;connectionAircraft:ScheduleAircraft|null;origin:ScheduleAirport;connection:ScheduleAirport|null;destination:ScheduleAirport;departureTime:string;firstLegDurationMinutes:number;layoverMinutes:number;secondLegDurationMinutes:number;totalDurationMinutes:number;recurrenceType:ScheduleRecurrence;operatingDays:Weekday[];recurrenceIntervalDays:number|null;effectiveStartDate:string;effectiveEndDate:string|null;active:boolean;baseFarePrice:number;currency:string;priceVariationPercent:number;refundAllowed:boolean;version:number;createdBy:string|null;updatedAt:string|null;upcomingFlights:number;bookedFlights:number;editable:boolean;readOnlyReason:string|null};
export type AdminScheduleDetail={schedule:AdminSchedule;nextDates:string[]};
export type ScheduleImpact={created:number;updated:number;removed:number;kept:number;unchanged:number;nextDates:string[]};
export type ScheduleResult={schedule:AdminScheduleDetail;impact:ScheduleImpact};
export type ScheduleRequest={aircraftId:number;originAirportId:number;destinationAirportId:number;flightNumber:string;connectionAirportId:number|null;connectionAircraftId:number|null;connectionFlightNumber:string|null;departureTime:string;firstLegDurationMinutes:number;layoverMinutes:number|null;secondLegDurationMinutes:number|null;recurrenceType:ScheduleRecurrence;operatingDays:Weekday[];recurrenceIntervalDays:number|null;effectiveStartDate:string;effectiveEndDate:string;baseFarePrice:number;currency:'EUR';priceVariationPercent:number;refundAllowed:boolean;version?:number};

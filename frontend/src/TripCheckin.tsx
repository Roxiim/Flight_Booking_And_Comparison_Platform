import { CheckCircle2, Clock3, Ticket } from 'lucide-react';
import type { CheckinDirectionSummary } from './api';
import { localWallTime, untilText } from './checkin-api';

/**
 * Check-in phase 3: the check-in state of every direction of a trip on "My trips", straight from the booking list
 * (BookingSummary.checkin). The window itself is decided by the backend; this only shows it.
 */
export default function TripCheckin({ directions, onCheckin, onBoardingPasses }:{
  directions:CheckinDirectionSummary[];
  onCheckin:(direction:CheckinDirectionSummary)=>void;
  onBoardingPasses:(direction:CheckinDirectionSummary)=>void;
}) {
  if (!directions.length) return null;
  return <div className="trip-checkin" aria-label="Online check-in">
    {directions.map(direction => <div className={`trip-checkin-row status-${direction.status.toLowerCase()}`} key={direction.bookingFlightId} data-testid={`checkin-${direction.bookingFlightId}`}>
      <span className="trip-checkin-route"><small>{direction.direction === 'RETURN' ? 'Return' : 'Outbound'}</small>{direction.origin} → {direction.destination}</span>
      <DirectionState direction={direction} onCheckin={onCheckin} onBoardingPasses={onBoardingPasses}/>
    </div>)}
  </div>;
}

function DirectionState({ direction, onCheckin, onBoardingPasses }:{ direction:CheckinDirectionSummary; onCheckin:(d:CheckinDirectionSummary)=>void; onBoardingPasses:(d:CheckinDirectionSummary)=>void }) {
  switch (direction.status) {
    case 'OPEN':
    case 'IN_PROGRESS':
      return <span className="trip-checkin-state">
        <span className="trip-checkin-note">{direction.status === 'IN_PROGRESS' ? 'Check-in started' : 'Check-in open'} · closes {localWallTime(direction.closesAtLocal)} ({direction.origin} local time)</span>
        <button className="primary-button compact" onClick={() => onCheckin(direction)}>Check-in</button>
      </span>;
    case 'COMPLETED':
      return <span className="trip-checkin-state">
        <span className="trip-checkin-note done"><CheckCircle2 size={14}/> Checked in</span>
        <button className="secondary-button compact" onClick={() => onBoardingPasses(direction)}><Ticket size={14}/> Checked in · Boarding passes</button>
      </span>;
    case 'NOT_OPEN':
      return <span className="trip-checkin-note"><Clock3 size={14}/> Check-in opens {untilText(direction.opensAt)} · {localWallTime(direction.opensAtLocal)} ({direction.origin} local time){direction.priorityWindow ? ' · early check-in with Priority Boarding' : ''}</span>;
    case 'VOID':
      return <span className="trip-checkin-note muted">Check-in cancelled · the flight is not operating</span>;
    default:
      if (direction.blockedReason === 'BOOKING_NOT_CONFIRMED') return <span className="trip-checkin-note muted">Check-in opens after payment</span>;
      if (direction.blockedReason === 'FLIGHT_NOT_OPERATING') return <span className="trip-checkin-note muted">Check-in unavailable · the flight is not operating</span>;
      return <span className="trip-checkin-note muted">Check-in closed</span>;
  }
}

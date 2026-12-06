import { Plane, Printer } from 'lucide-react';
import type { BoardingPass } from './checkin-api';
import { localDate, localWallTime } from './checkin-api';

/**
 * Check-in phase 3: the saved boarding passes, one per traveller and flight segment, with the signed QR code from the
 * backend. Printable: the print style sheet (checkin.css) shows only the passes.
 */
export default function BoardingPasses({ passes, printable = true, showQr = true }:{ passes:BoardingPass[]; printable?:boolean; showQr?:boolean }) {
  return <section className="boarding-passes" aria-label="Boarding passes">
    {printable && <div className="boarding-passes-actions no-print">
      <button className="primary-button" onClick={() => window.print()}><Printer size={15}/> Print boarding passes</button>
    </div>}
    {passes.length === 0 && <p className="checkin-muted">No boarding passes yet.</p>}
    {passes.map(pass => <article className={`boarding-pass ${pass.status === 'VOID' ? 'void' : ''}`} key={pass.id} data-testid="boarding-pass">
      <header className="boarding-pass-head">
        <span className="boarding-pass-brand"><Plane size={16}/> Boarding pass</span>
        <span>Booking <strong>{pass.bookingReference}</strong></span>
        {pass.status === 'VOID' && <span className="boarding-pass-void">VOID · not valid for travel</span>}
      </header>
      <div className="boarding-pass-body">
        <div className="boarding-pass-main">
          <div className="boarding-pass-name">{pass.passengerName}</div>
          <div className="boarding-pass-route"><strong>{pass.origin}</strong><Plane size={18}/><strong>{pass.destination}</strong></div>
          <dl className="boarding-pass-grid">
            <div><dt>Flight</dt><dd>{pass.flightNumber}</dd></div>
            <div><dt>Date</dt><dd>{localDate(pass.date || pass.departureLocal)}</dd></div>
            <div><dt>Departure</dt><dd>{localWallTime(pass.departureLocal, false)}</dd></div>
            <div><dt>Boarding</dt><dd>{localWallTime(pass.boardingTime, false)}</dd></div>
            <div><dt>Gate</dt><dd>{pass.gate || 'TBA'}</dd></div>
            <div><dt>Seat</dt><dd>{pass.seat}</dd></div>
            <div><dt>Group</dt><dd>{pass.group}</dd></div>
            <div><dt>Seq.</dt><dd>{pass.sequence}</dd></div>
          </dl>
          <small className="checkin-muted">Times are local at {pass.origin}. Gate may change; check the airport screens.</small>
        </div>
        {showQr && <div className="boarding-pass-qr">
          {pass.qrPngDataUri
            ? <img src={pass.qrPngDataUri} alt={`QR code for ${pass.passengerName}, ${pass.flightNumber}`}/>
            : <span className="checkin-muted">No QR code</span>}
        </div>}
      </div>
    </article>)}
  </section>;
}

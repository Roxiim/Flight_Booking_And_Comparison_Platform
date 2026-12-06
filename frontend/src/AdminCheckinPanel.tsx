import { useEffect, useState } from 'react';
import { api } from './api';
import type { BoardingPass } from './checkin-api';
import { localWallTime } from './checkin-api';
import BoardingPasses from './BoardingPasses';

type Direction = { bookingFlightId: number; direction: string; origin: string; destination: string; departureLocal: string;
  closesAtLocal: string | null; opensAtLocal: string | null; status: string; blockedReason: string | null; checkinId: number | null };

const STATUS: Record<string, string> = {
  COMPLETED: 'Checked in', IN_PROGRESS: 'Check-in started, not completed', OPEN: 'Check-in open, not started',
  NOT_OPEN: 'Not open yet', CLOSED: 'Check-in closed', VOID: 'Cancelled by the airline',
};

/**
 * Check-in phase 4: the platform admin sees the check-in of each direction and the saved boarding passes of a booking.
 * Read-only: GET requests only, no actions, no QR code (the API does not send it to the platform admin, §19 4.6) and no travel document data.
 */
export default function AdminCheckinPanel({ bookingId }: { bookingId: number }) {
  const [directions, setDirections] = useState<Direction[] | null>(null);
  const [passes, setPasses] = useState<BoardingPass[]>([]);
  const [error, setError] = useState('');
  useEffect(() => {
    let alive = true;
    (async () => {
      try {
        const list = await api<Direction[]>(`/bookings/${bookingId}/checkin`);
        // §19 (4.6): the platform admin's passes come without the QR field.
        const issued = await Promise.all(list.filter(d => d.checkinId && (d.status === 'COMPLETED' || d.status === 'VOID'))
          .map(d => api<Omit<BoardingPass, 'qrPngDataUri'>[]>(`/checkins/${d.checkinId}/boarding-passes`)));
        if (alive) { setDirections(list); setPasses(issued.flat().map(pass => ({ ...pass, qrPngDataUri: null }))); }
      } catch { if (alive) setError('The check-in status could not be loaded.'); }
    })();
    return () => { alive = false; };
  }, [bookingId]);

  return <section className="admin-checkin" data-testid="admin-checkin">
    <h3>Online check-in</h3>
    <p className="admin-checkin-readonly">Read-only. Travel document details are not shown.</p>
    {error && <div className="admin-empty">{error}</div>}
    {!error && !directions && <div className="admin-empty">Loading check-in…</div>}
    {directions && !directions.length && <div className="admin-empty">No check-in for this booking.</div>}
    {directions?.map(d => <div className={`admin-segment-row admin-checkin-row status-${d.status.toLowerCase()}`} key={d.bookingFlightId} data-testid={`admin-checkin-${d.bookingFlightId}`}>
      <strong>{d.direction} · {d.origin} → {d.destination}</strong>
      <span>{STATUS[d.status] || d.status}</span>
      <small>Departs {localWallTime(d.departureLocal, true)} ({d.origin} local time)
        {d.status === 'NOT_OPEN' && d.opensAtLocal ? ` · opens ${localWallTime(d.opensAtLocal, true)}` : ''}
        {(d.status === 'OPEN' || d.status === 'IN_PROGRESS') && d.closesAtLocal ? ` · closes ${localWallTime(d.closesAtLocal, true)}` : ''}</small>
    </div>)}
    {passes.length > 0 && <BoardingPasses passes={passes} printable={false} showQr={false}/>}
  </section>;
}

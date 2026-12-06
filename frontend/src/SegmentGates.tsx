import { useState } from 'react';
import { DoorOpen } from 'lucide-react';
import { api, type ApiError, type AdminFlightOption } from './api';

type Segment = AdminFlightOption['segments'][number];
const GATE = /^[A-Z0-9]{1,8}$/;

/** API errors as sentences: 403/404 mean the segment is not operated by this airline; "[CODE] text" loses its code. */
function gateError(error: Error): string {
  const status = (error as ApiError).status;
  if (status === 403 || status === 404) return 'You can only change the gate of flights your airline operates.';
  return (error.message || '').replace(/^\[[A-Z_]+\]\s*/, '') || 'The gate could not be saved. Please try again.';
}

function GateRow({ flightId, segment, onSaved }: { flightId: number; segment: Segment; onSaved: (segmentId: number, gate: string | null) => void }) {
  const [value, setValue] = useState(segment.gate || '');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  async function save() {
    setError(''); setNotice('');
    const gate = value.trim();
    if (gate && !GATE.test(gate)) { setError('Use 1 to 8 capital letters or digits, for example B12.'); return; }
    setBusy(true);
    try {
      const result = await api<{ segmentId: number; gate: string | null }>(`/airline-admin/flights/${flightId}/segments/${segment.id}/gate`, { method: 'PUT', body: JSON.stringify({ gate: gate || null }) });
      onSaved(segment.id, result.gate ?? null);
      setNotice(result.gate ? `Gate ${result.gate} saved. Boarding passes show it now.` : 'Gate cleared. Boarding passes show a provisional gate.');
    } catch (e) { setError(gateError(e as Error)); } finally { setBusy(false); }
  }
  return <div className="segment-gate-row">
    <div className="segment-gate-route"><strong>{segment.flightNumber} · {segment.origin} → {segment.destination}</strong><small>Current: {segment.gate || 'Not set'}</small></div>
    <label className="segment-gate-input">Gate<input aria-label={`Gate for ${segment.flightNumber}`} value={value} maxLength={8} placeholder="e.g. B12" onChange={e => setValue(e.target.value.toUpperCase())} onKeyDown={e => e.key === 'Enter' && void save()}/></label>
    <button className="admin-secondary" disabled={busy} onClick={() => void save()}>{busy ? 'Saving…' : 'Save gate'}</button>
    {error && <p className="segment-gate-error" role="alert">{error}</p>}
    {notice && <p className="segment-gate-notice" role="status">{notice}</p>}
  </div>;
}

/** Check-in phase 4: the departure gate of each segment the airline operates on the selected flight. */
export default function SegmentGates({ flight, onSaved }: { flight: AdminFlightOption; onSaved: (segmentId: number, gate: string | null) => void }) {
  const own = flight.segments.filter(segment => segment.operatedByAirline);
  if (!own.length) return null;
  return <section className="admin-panel segment-gates" data-testid="segment-gates">
    <header className="admin-panel-head"><div><div className="admin-eyebrow">BOARDING</div><h2><DoorOpen size={17}/> Departure gates</h2></div></header>
    <p className="segment-gate-help">Capital letters and digits, up to 8 characters. Boarding passes already issued show the new gate. Leave empty to clear it.</p>
    {own.map(segment => <GateRow key={segment.id} flightId={flight.id} segment={segment} onSaved={onSaved}/>)}
  </section>;
}

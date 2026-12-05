import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { AlertTriangle, ArrowLeft, Check, Clock3, CreditCard, ShieldCheck } from 'lucide-react';
import SeatMapPicker from './SeatMapPicker';
import BoardingPasses from './BoardingPasses';
import type { SeatOption } from './api';
import { checkinApi, checkinMessage, errorCode, localDate, money,
  type AddonItem, type BoardingPass, type CheckinCart, type CheckinPassenger, type CheckinSeatMap, type CheckinSession, type SeatItem } from './checkin-api';

/**
 * Check-in phase 3: the customer's online check-in of one direction (docs/features/checkin-design.md §4, §11).
 * Every price, total, window and validation result comes from the backend; the wizard only collects choices,
 * keeps the cart in the backend and shows what it returns. A session is resumed at the step it reached.
 */
type Step = 'travellers'|'documents'|'extras'|'payment'|'declarations'|'confirm'|'passes';
type DocForm = { type:string; number:string; nationality:string; issuingCountry:string; expiryDate:string };
const STEP_LABEL:Record<Step,string> = { travellers:'Travellers', documents:'Documents', extras:'Seats & extras', payment:'Payment', declarations:'Declarations', confirm:'Confirm', passes:'Boarding passes' };
const PRIORITY_CODE = 'PRIORITY_BOARDING';
const stepKey = (checkinId:number) => `wayfarer_checkin_step_${checkinId}`;
const seatKey = (segmentId:number, passengerId:number) => `${segmentId}-${passengerId}`;
const addonKey = (passengerId:number, addonId:number) => `${passengerId}-${addonId}`;
const newKey = () => (globalThis.crypto?.randomUUID?.() ?? `${Date.now()}-${Math.random().toString(36).slice(2)}`);

export type CheckinTarget = { bookingId:number; bookingFlightId:number; checkinId?:number|null; passesOnly?:boolean };

export default function CheckinWizard({ target, onExit }:{ target:CheckinTarget; onExit:()=>void }) {
  const [session, setSession] = useState<CheckinSession|null>(null);
  const [step, setStep] = useState<Step|null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [blocked, setBlocked] = useState(false);
  const [sessionExpired, setSessionExpired] = useState(false);
  const [accepted, setAccepted] = useState<Record<number, boolean>>({});
  const [documents, setDocuments] = useState<Record<number, DocForm>>({});
  const [documentErrors, setDocumentErrors] = useState<Record<number, string[]>>({});
  const [seats, setSeats] = useState<Record<string, number>>({});
  const [addons, setAddons] = useState<Record<string, number>>({});
  const [cart, setCart] = useState<CheckinCart|null>(null);
  const [maps, setMaps] = useState<Record<number, CheckinSeatMap>>({});
  const [holdExpired, setHoldExpired] = useState(false);
  const [paymentFailed, setPaymentFailed] = useState(false);
  const [declared, setDeclared] = useState({ dangerousGoods:false, terms:false });
  const [refundAcknowledged, setRefundAcknowledged] = useState(false);
  const [passes, setPasses] = useState<BoardingPass[]>([]);
  const paying = useRef(false);
  const idempotencyKeys = useRef<Record<number, string>>({});

  const fail = useCallback((e:unknown) => {
    const code = errorCode(e);
    setError(checkinMessage(e));
    if (code === 'HOLD_EXPIRED') setHoldExpired(true);
    if (code === 'SESSION_EXPIRED') setSessionExpired(true);
    if (code === 'CHECKIN_CLOSED' || code === 'CHECKIN_NOT_OPEN' || code === 'BOOKING_NOT_CONFIRMED') setBlocked(true);
    return code;
  }, []);

  /** Restores the local choices from the cart saved in the backend. */
  const adoptCart = useCallback((saved:CheckinCart|null) => {
    setCart(saved && saved.lines.length ? saved : null);
    if (!saved) return;
    const nextSeats:Record<string, number> = {}, nextAddons:Record<string, number> = {};
    for (const line of saved.lines) {
      if (line.kind === 'SEAT' && line.segmentId && line.aircraftSeatId) nextSeats[seatKey(line.segmentId, line.passengerId)] = line.aircraftSeatId;
      if (line.kind === 'ADDON' && line.addonId) nextAddons[addonKey(line.passengerId, line.addonId)] = line.quantity;
    }
    setSeats(nextSeats); setAddons(nextAddons);
  }, []);

  const loadMaps = useCallback(async (current:CheckinSession) => {
    const loaded = await Promise.all(current.segments.map(segment => checkinApi.seatMap(current.id, segment.id)));
    setMaps(Object.fromEntries(loaded.map(map => [map.segmentId, map])));
  }, []);

  const begin = useCallback(async () => {
    setBusy(true); setError(''); setSessionExpired(false); setBlocked(false);
    try {
      if (target.passesOnly && target.checkinId) {
        setPasses(await checkinApi.boardingPasses(target.checkinId));
        setStep('passes');
        return;
      }
      const started = await checkinApi.start(target.bookingId, target.bookingFlightId);
      setSession(started);
      setAccepted(Object.fromEntries(started.passengers.map(p => [p.id, p.confirmed])));
      setDocuments(Object.fromEntries(started.passengers.map(p => [p.id, documentForm(p, started)])));
      adoptCart(started.cart);
      const allConfirmed = started.passengers.every(p => p.confirmed);
      const saved = sessionStorage.getItem(stepKey(started.id)) as Step|null;
      const unpaid = !!started.cart && started.cart.total > 0;
      let resume:Step = 'extras';
      if (!allConfirmed) resume = 'travellers';
      else if (saved === 'payment' || saved === 'declarations' || saved === 'confirm') resume = unpaid ? 'payment' : saved === 'payment' ? 'declarations' : saved;
      if (resume === 'extras') await loadMaps(started);
      setStep(resume);
    } catch (e) {
      if (fail(e) === 'ALREADY_CHECKED_IN' && target.checkinId) { setPasses(await checkinApi.boardingPasses(target.checkinId)); setStep('passes'); setError(''); }
    } finally { setBusy(false); }
  }, [target, adoptCart, loadMaps, fail]);

  useEffect(() => { void begin(); }, [begin]);
  useEffect(() => { if (session && step && step !== 'passes') sessionStorage.setItem(stepKey(session.id), step); }, [session, step]);

  const steps = useMemo<Step[]>(() => {
    if (!session) return ['passes'];
    return ['travellers', ...(session.documentRequired ? ['documents' as Step] : []), 'extras', ...((cart && cart.total > 0) || step === 'payment' ? ['payment' as Step] : []), 'declarations', 'confirm', 'passes'];
  }, [session, cart, step]);

  async function refreshSession() {
    if (!session) return null;
    const fresh = await checkinApi.session(session.id);
    setSession(fresh);
    return fresh;
  }

  // ---------- step 1 and 2: travellers and documents

  async function confirmTravellers() {
    if (!session) return;
    if (session.documentRequired) { setError(''); setStep('documents'); return; }
    setBusy(true); setError('');
    try {
      for (const p of session.passengers) await checkinApi.confirm(session.id, p.id, null);
      const fresh = await refreshSession();
      if (fresh) await loadMaps(fresh);
      setStep('extras');
    } catch (e) { fail(e); } finally { setBusy(false); }
  }

  async function confirmDocuments() {
    if (!session) return;
    const problems = Object.fromEntries(session.passengers.map(p => [p.id, documentProblems(documents[p.id], session)]));
    setDocumentErrors(problems);
    if (Object.values(problems).some(list => list.length)) { setError('Please check the highlighted travel documents.'); return; }
    setBusy(true); setError('');
    try {
      for (const p of session.passengers) {
        const form = documents[p.id];
        await checkinApi.confirm(session.id, p.id, { type:form.type, number:form.number.trim().toUpperCase(), nationality:form.nationality.trim().toUpperCase(),
          issuingCountry:form.issuingCountry.trim().toUpperCase(), expiryDate:form.expiryDate });
      }
      const fresh = await refreshSession();
      if (fresh) await loadMaps(fresh);
      setStep('extras');
    } catch (e) { fail(e); } finally { setBusy(false); }
  }

  // ---------- step 3: seats and add-ons, saved as the backend cart

  const priorityOffer = session?.addonOffers.find(offer => offer.code === PRIORITY_CODE) ?? null;
  const hasPriority = (p:CheckinPassenger, chosen = addons) => p.priority || (!!priorityOffer && (chosen[addonKey(p.id, priorityOffer.addonId)] ?? 0) > 0);
  const assignedSeat = (segmentId:number, passengerId:number) =>
    session?.segments.find(s => s.id === segmentId)?.seats.find(s => s.passengerId === passengerId && s.status === 'ASSIGNED')?.seatNumber ?? null;

  async function saveCart(nextSeats:Record<string, number>, nextAddons:Record<string, number>) {
    if (!session) return;
    const previous = { seats, addons };
    setSeats(nextSeats); setAddons(nextAddons); setBusy(true); setError(''); setHoldExpired(false); setPaymentFailed(false);
    const seatItems:SeatItem[] = Object.entries(nextSeats).map(([key, aircraftSeatId]) => { const [segmentId, passengerId] = key.split('-').map(Number); return { passengerId, segmentId, aircraftSeatId }; });
    const addonItems:AddonItem[] = Object.entries(nextAddons).filter(([, quantity]) => quantity > 0)
      .map(([key, quantity]) => { const [passengerId, addonId] = key.split('-').map(Number); return { passengerId, addonId, quantity }; });
    try {
      if (!seatItems.length && !addonItems.length) { await checkinApi.clearCart(session.id); setCart(null); }
      else setCart(await checkinApi.saveCart(session.id, seatItems, addonItems));
    } catch (e) {
      fail(e);
      setSeats(previous.seats); setAddons(previous.addons);
    } finally {
      try { await loadMaps(session); } catch { /* the message above is enough */ }
      setBusy(false);
    }
  }

  function chooseSeat(segmentId:number, passengerId:number, aircraftSeatId:number) {
    const key = seatKey(segmentId, passengerId), next = { ...seats };
    if (next[key] === aircraftSeatId) delete next[key]; else next[key] = aircraftSeatId;
    void saveCart(next, addons);
  }

  function setAddon(passengerId:number, addonId:number, quantity:number) {
    void saveCart(seats, { ...addons, [addonKey(passengerId, addonId)]: quantity });
  }

  async function continueWithoutExtras() {
    if (!session) return;
    setBusy(true); setError('');
    try {
      await checkinApi.clearCart(session.id);
      setSeats({}); setAddons({}); setCart(null); setHoldExpired(false); setPaymentFailed(false);
      await refreshSession();
      setStep('declarations');
    } catch (e) { fail(e); } finally { setBusy(false); }
  }

  // ---------- step 4: simulated payment (idempotent: one key per order, a double click sends one request)

  async function pay(successful:boolean) {
    if (!session || !cart?.orderId || paying.current) return;
    paying.current = true; setBusy(true); setError('');
    const orderId = cart.orderId;
    idempotencyKeys.current[orderId] ??= newKey();
    try {
      const result = await checkinApi.pay(session.id, orderId, successful, idempotencyKeys.current[orderId]);
      if (result.orderStatus === 'PAID') {
        setCart(null); setSeats({}); setAddons({}); setPaymentFailed(false);
        await refreshSession();
        setStep('declarations');
      } else {
        setPaymentFailed(true); setCart(null);
        setError('The payment did not go through. Nothing was charged. Try again, or continue without extras: a free seat is assigned automatically.');
      }
    } catch (e) { fail(e); } finally { paying.current = false; setBusy(false); }
  }

  async function rebuildCart() {
    await saveCart(seats, addons);
  }

  // ---------- steps 5–7

  async function complete() {
    if (!session) return;
    setBusy(true); setError('');
    try {
      const done = await checkinApi.complete(session.id);
      setPasses(done.boardingPasses);
      sessionStorage.removeItem(stepKey(session.id));
      setStep('passes');
    } catch (e) {
      if (fail(e) === 'UNPAID_EXTRAS') setStep('extras');
    } finally { setBusy(false); }
  }

  // ---------- rendering

  const passengersWithoutSeat = session ? session.passengers.filter(p => session.segments.some(segment => !assignedSeat(segment.id, p.id))) : [];
  const routeTitle = session ? `${session.segments[0]?.origin} → ${session.segments[session.segments.length - 1]?.destination}` : '';

  return <main className="page-wrap checkin-page">
    <div className="eyebrow">ONLINE CHECK-IN{session ? ` · BOOKING ${session.bookingReference}` : ''}</div>
    <h1 className="checkin-title">Online check-in {routeTitle && <em>{routeTitle}</em>}</h1>
    {step && step !== 'passes' && session && <ol className="checkin-steps" data-testid="checkin-steps">
      {steps.map((s, index) => <li key={s} className={s === step ? 'active' : steps.indexOf(step) > index ? 'done' : ''}><span>{index + 1}</span>{STEP_LABEL[s]}</li>)}
    </ol>}
    {error && <div className="notice error checkin-alert" role="alert"><AlertTriangle size={16}/> <span>{error}</span>
      {holdExpired && <button className="secondary-button compact" onClick={() => void rebuildCart()} disabled={busy}>Rebuild cart</button>}
      {sessionExpired && <button className="secondary-button compact" onClick={() => void begin()} disabled={busy}>Start check-in again</button>}
    </div>}
    {!step && busy && <p className="checkin-muted">Loading your check-in…</p>}
    {!step && !busy && <div className="checkin-actions">
      <button className="secondary-button" onClick={onExit}><ArrowLeft size={14}/> Back to my trips</button>
      {!blocked && <button className="primary-button" onClick={() => void begin()}>Try again</button>}
    </div>}

    {session && step === 'travellers' && <section className="checkin-card">
      <h2>Confirm travellers</h2>
      <p className="checkin-muted">Check the name and date of birth of every traveller. They cannot be changed at check-in; if something is wrong, contact the airline before you continue.</p>
      {session.passengers.map(p => <label className="checkin-traveller" key={p.id}>
        <span><strong>{p.firstName} {p.lastName}</strong><small>Date of birth: {formatDate(p.dateOfBirth)}</small></span>
        <span className="checkin-check"><input type="checkbox" checked={!!accepted[p.id]} onChange={e => setAccepted({ ...accepted, [p.id]: e.target.checked })}/> These details are correct</span>
      </label>)}
      <div className="checkin-actions">
        <button className="secondary-button" onClick={onExit}><ArrowLeft size={14}/> Back to my trips</button>
        <button className="primary-button" disabled={busy || !session.passengers.every(p => accepted[p.id])} onClick={() => void confirmTravellers()}>Continue</button>
      </div>
    </section>}

    {session && step === 'documents' && <section className="checkin-card">
      <h2>Travel documents</h2>
      <p className="checkin-muted">This trip is international, so every traveller needs a valid travel document.
        {session.allowedDocumentTypes.includes('NATIONAL_ID')
          ? ' A passport or a national ID card is accepted because every flight of this trip stays within the EU, EEA or Switzerland.'
          : ' This trip leaves the EU, EEA or Switzerland, so a passport is required (a national ID card is not accepted).'}
        {session.documentValidUntil && ` The document must be valid until at least ${formatDate(session.documentValidUntil)}.`}</p>
      {session.passengers.map(p => {
        const form = documents[p.id], problems = documentErrors[p.id] ?? [];
        const update = (patch:Partial<DocForm>) => setDocuments({ ...documents, [p.id]: { ...form, ...patch } });
        return <fieldset className={`checkin-document ${problems.length ? 'invalid' : ''}`} key={p.id} data-testid={`document-${p.id}`}>
          <legend>{p.firstName} {p.lastName}</legend>
          <label>Document type<select value={form.type} onChange={e => update({ type:e.target.value })}>
            {session.allowedDocumentTypes.map(type => <option key={type} value={type}>{type === 'PASSPORT' ? 'Passport' : 'National ID card'}</option>)}
          </select></label>
          <label>Document number<input value={form.number} onChange={e => update({ number:e.target.value.toUpperCase() })} autoComplete="off"/></label>
          <label>Nationality<input value={form.nationality} maxLength={2} placeholder="RO" onChange={e => update({ nationality:e.target.value.toUpperCase() })}/></label>
          <label>Issuing country<input value={form.issuingCountry} maxLength={2} placeholder="RO" onChange={e => update({ issuingCountry:e.target.value.toUpperCase() })}/></label>
          <label>Expiry date<input type="date" value={form.expiryDate} onChange={e => update({ expiryDate:e.target.value })}/></label>
          {problems.length > 0 && <ul className="checkin-field-errors">{problems.map(problem => <li key={problem}>{problem}</li>)}</ul>}
        </fieldset>;
      })}
      <div className="checkin-actions">
        <button className="secondary-button" onClick={() => setStep('travellers')}><ArrowLeft size={14}/> Back</button>
        <button className="primary-button" disabled={busy} onClick={() => void confirmDocuments()}>Continue</button>
      </div>
    </section>}

    {session && step === 'extras' && <section className="checkin-card">
      <h2>Seats & extras</h2>
      <p className="checkin-muted">Choosing a seat or an extra is optional. Travellers without a seat get a free seat automatically when check-in is completed.</p>
      <div className="checkin-extras">
        <div className="checkin-extras-travellers">
          {session.passengers.map((p, index) => {
            const priority = hasPriority(p);
            return <article className="checkin-traveller-extras seat-passenger" key={p.id}>
              <h3>{p.firstName} {p.lastName}</h3>
              <div className={`priority-notice ${priority ? 'included' : ''}`} data-testid={`priority-notice-${p.id}`} role="status">
                {priority
                  ? <p><strong>Priority Boarding: standard seats included</strong>. Special seats cost only their surcharge.</p>
                  : <><p><strong>Seat selection is paid.</strong> {priorityOffer ? 'With Priority Boarding, standard seats are free (you only pay the surcharge for special seats).' : 'Priority Boarding is not offered on this flight.'}</p>
                    {priorityOffer && <div className="priority-notice-action"><button type="button" className="secondary-button compact" disabled={busy}
                      onClick={() => setAddon(p.id, priorityOffer.addonId, 1)}>Add Priority Boarding</button><small>{money(priorityOffer.price, priorityOffer.currency)}</small></div>}</>}
                {!p.priority && priority && priorityOffer && <button type="button" className="link-button" disabled={busy} onClick={() => setAddon(p.id, priorityOffer.addonId, 0)}>Remove Priority Boarding</button>}
              </div>
              <div data-testid={`seat-map-${index}`}>
                {session.segments.map(segment => {
                  const owned = assignedSeat(segment.id, p.id), map = maps[segment.id];
                  if (owned) return <p className="checkin-owned-seat" key={segment.id}>{segment.flightNumber}: seat <strong>{owned}</strong> (already assigned)</p>;
                  if (!map) return <p className="checkin-muted" key={segment.id}>Loading the seat map…</p>;
                  const others = session.passengers.filter(other => other.id !== p.id).map(other => seats[seatKey(segment.id, other.id)]).filter(Boolean);
                  return <div key={segment.id} className="checkin-seat-map">
                    {session.segments.length > 1 && <h4>{segment.flightNumber} · {segment.origin} → {segment.destination}</h4>}
                    <SeatMapPicker seats={map.seats.map(seat => seatOption(seat, map))} aircraftModel={map.aircraftModel} aisleAfterColumns={map.aisleAfterColumns}
                      selectedSeatId={seats[seatKey(segment.id, p.id)] ?? null} blockedSeatIds={others} priority={priority}
                      onSelect={id => chooseSeat(segment.id, p.id, id)}/>
                  </div>;
                })}
              </div>
              <div className="checkin-addons">
                {session.addonOffers.filter(offer => offer.code !== PRIORITY_CODE).map(offer => {
                  const owned = offer.alreadyOwned.find(o => o.passengerId === p.id)?.quantity ?? 0, max = Math.max(0, offer.maxQuantity - owned);
                  const value = addons[addonKey(p.id, offer.addonId)] ?? 0;
                  return <label key={offer.addonId} className="checkin-addon">
                    <span>{offer.name} <small>{money(offer.price, offer.currency)} each{owned ? ` · ${owned} already booked` : ''}</small></span>
                    <select value={value} disabled={busy || max === 0} aria-label={`${offer.name} for ${p.firstName}`} onChange={e => setAddon(p.id, offer.addonId, Number(e.target.value))}>
                      {Array.from({ length:max + 1 }, (_, n) => <option key={n} value={n}>{n}</option>)}
                    </select>
                  </label>;
                })}
              </div>
            </article>;
          })}
        </div>
        <CartPanel cart={cart} holdExpired={holdExpired} onExpired={() => { setHoldExpired(true); setError('Your seats were held for 10 minutes and have been released. Rebuild your cart to hold them again.'); }}/>
      </div>
      <div className="checkin-actions">
        <button className="secondary-button" onClick={() => setStep(session.documentRequired ? 'documents' : 'travellers')}><ArrowLeft size={14}/> Back</button>
        {!cart && <button className="primary-button" disabled={busy} onClick={() => void continueWithoutExtras()}>Continue without extras</button>}
        {cart && cart.total > 0 && <>
          <button className="secondary-button" disabled={busy} onClick={() => void continueWithoutExtras()}>Remove extras and continue</button>
          <button className="primary-button" disabled={busy || holdExpired} onClick={() => { setError(''); setStep('payment'); }}>Continue to payment</button>
        </>}
        {cart && cart.total <= 0 && <button className="primary-button" disabled={busy || holdExpired} onClick={() => setStep('declarations')}>Continue</button>}
      </div>
    </section>}

    {session && step === 'payment' && <section className="checkin-card">
      <h2>Payment</h2>
      <p className="checkin-muted">Simulated payment for the extras chosen at check-in. We never collect card numbers or CVV.</p>
      {cart && <CartPanel cart={cart} holdExpired={holdExpired} onExpired={() => { setHoldExpired(true); setError('Your seats were held for 10 minutes and have been released. Rebuild your cart to hold them again.'); }}/>}
      <div className="checkin-actions">
        <button className="secondary-button" disabled={busy} onClick={() => setStep('extras')}><ArrowLeft size={14}/> Back to extras</button>
        {cart && !holdExpired && <>
          <button className="primary-button" disabled={busy} onClick={() => void pay(true)}><CreditCard size={14}/> Simulate successful payment ({money(cart.total, cart.currency)})</button>
          <button className="secondary-button" disabled={busy} onClick={() => void pay(false)}>Simulate failed payment</button>
        </>}
        {paymentFailed && <>
          <button className="secondary-button" disabled={busy} onClick={() => void rebuildCart()}>Try again</button>
          <button className="primary-button" disabled={busy} onClick={() => void continueWithoutExtras()}>Continue without extras</button>
        </>}
      </div>
    </section>}

    {session && step === 'declarations' && <section className="checkin-card">
      <h2>Declarations</h2>
      {passengersWithoutSeat.length > 0 && <p className="checkin-info"><Check size={14}/> {passengersWithoutSeat.map(p => p.firstName).join(', ')}: a free seat will be assigned automatically when you complete check-in.</p>}
      <label className="checkin-check block"><input type="checkbox" checked={declared.dangerousGoods} onChange={e => setDeclared({ ...declared, dangerousGoods:e.target.checked })}/>
        I confirm that my baggage contains no dangerous goods (explosives, flammable liquids or gases, spare lithium batteries in checked bags).</label>
      <label className="checkin-check block"><input type="checkbox" checked={declared.terms} onChange={e => setDeclared({ ...declared, terms:e.target.checked })}/>
        I accept the conditions of carriage and the online check-in terms for all travellers in this booking.</label>
      <div className="checkin-actions">
        <button className="secondary-button" onClick={() => setStep('extras')}><ArrowLeft size={14}/> Back</button>
        <button className="primary-button" disabled={!declared.dangerousGoods || !declared.terms} onClick={() => setStep('confirm')}>Continue</button>
      </div>
    </section>}

    {session && step === 'confirm' && <section className="checkin-card">
      <h2>Confirm check-in</h2>
      <ul className="checkin-summary">
        {session.passengers.map(p => <li key={p.id}><strong>{p.firstName} {p.lastName}</strong>
          {session.segments.map(segment => <span key={segment.id}> · {segment.flightNumber}: {assignedSeat(segment.id, p.id) ?? 'seat assigned at completion'}</span>)}</li>)}
      </ul>
      <div className="refund-warning" data-testid="refund-warning" role="note"><ShieldCheck size={18}/>
        <p><strong>After check-in you can no longer cancel this booking for a refund.</strong> This applies to the whole booking, unless the airline cancels the flight.</p></div>
      <label className="checkin-check block"><input type="checkbox" checked={refundAcknowledged} onChange={e => setRefundAcknowledged(e.target.checked)}/>
        I understand that after check-in this booking cannot be cancelled for a refund.</label>
      <div className="checkin-actions">
        <button className="secondary-button" onClick={() => setStep('declarations')}><ArrowLeft size={14}/> Back</button>
        <button className="primary-button" disabled={busy || !refundAcknowledged || !declared.dangerousGoods || !declared.terms} onClick={() => void complete()}>Complete check-in</button>
      </div>
    </section>}

    {step === 'passes' && <section className="checkin-card checkin-passes">
      <h2>Your boarding passes</h2>
      <BoardingPasses passes={passes}/>
      <div className="checkin-actions no-print"><button className="secondary-button" onClick={onExit}><ArrowLeft size={14}/> Back to my trips</button></div>
    </section>}
  </main>;
}

function CartPanel({ cart, holdExpired, onExpired }:{ cart:CheckinCart|null; holdExpired:boolean; onExpired:()=>void }) {
  return <aside className="checkin-cart" data-testid="checkin-cart" aria-label="Your check-in cart">
    <h3>Your extras</h3>
    {!cart || cart.lines.length === 0 ? <p className="checkin-muted">Nothing chosen yet.</p> : <>
      <ul>{cart.lines.map((line, index) => <li key={index}><span>{line.label}{line.quantity > 1 ? ` × ${line.quantity}` : ''}</span><strong>{line.amount > 0 ? money(line.amount, cart.currency) : 'Included'}</strong></li>)}</ul>
      <p className="checkin-cart-total" data-testid="checkin-cart-total"><span>Total</span><strong>{money(cart.total, cart.currency)}</strong></p>
      {cart.holdsExpireAt && !holdExpired && cart.lines.some(line => line.kind === 'SEAT') && <HoldTimer until={cart.holdsExpireAt} onExpired={onExpired}/>}
      {holdExpired && <p className="hold-countdown expired" data-testid="hold-countdown"><Clock3 size={14}/> Hold expired</p>}
    </>}
  </aside>;
}

/** Counts down the 10 minutes in which the backend holds the seats of the cart (holdsExpireAt). */
function HoldTimer({ until, onExpired }:{ until:string; onExpired:()=>void }) {
  const [now, setNow] = useState(() => Date.now());
  const fired = useRef(false), end = new Date(until).getTime();
  useEffect(() => { const timer = window.setInterval(() => setNow(Date.now()), 1000); return () => window.clearInterval(timer); }, []);
  useEffect(() => { fired.current = false; }, [until]);
  const left = Math.max(0, Math.floor((end - now) / 1000));
  useEffect(() => { if (left === 0 && !fired.current) { fired.current = true; onExpired(); } }, [left, onExpired]);
  return <p className="hold-countdown" data-testid="hold-countdown"><Clock3 size={14}/> Seats held for <strong role="timer">{Math.floor(left / 60)}:{String(left % 60).padStart(2, '0')}</strong></p>;
}

function documentForm(p:CheckinPassenger, session:CheckinSession):DocForm {
  const d = p.document;
  const type = d?.type && session.allowedDocumentTypes.includes(d.type) ? d.type : session.allowedDocumentTypes[0] ?? 'PASSPORT';
  return { type, number:d?.number ?? '', nationality:d?.nationality ?? '', issuingCountry:d?.issuingCountry ?? '', expiryDate:d?.expiryDate ?? '' };
}

/** Form checks before sending; the backend repeats them and has the final word. */
function documentProblems(form:DocForm, session:CheckinSession):string[] {
  const problems:string[] = [];
  if (!/^[A-Z0-9]{5,20}$/.test(form.number.trim().toUpperCase())) problems.push('Enter 5 to 20 letters or digits for the document number, without spaces.');
  if (!/^[A-Z]{2}$/.test(form.nationality.trim().toUpperCase())) problems.push('Nationality: use a two-letter country code, for example RO.');
  if (!/^[A-Z]{2}$/.test(form.issuingCountry.trim().toUpperCase())) problems.push('Issuing country: use a two-letter country code, for example RO.');
  if (!form.expiryDate) problems.push('Expiry date: required.');
  else if (session.documentValidUntil && form.expiryDate < session.documentValidUntil) problems.push(`Expiry date: the document must still be valid on ${formatDate(session.documentValidUntil)}, the last day of this trip.`);
  if (!session.allowedDocumentTypes.includes(form.type as 'PASSPORT'|'NATIONAL_ID')) problems.push('Document type: a national ID card is not accepted on this trip; please use a passport.');
  return problems;
}

function seatOption(seat:CheckinSeatMap['seats'][number], map:CheckinSeatMap):SeatOption {
  return { aircraftSeatId:seat.aircraftSeatId, aircraftId:map.aircraftId, seatNumber:seat.seatNumber, cabinClass:seat.cabinClass, seatType:seat.seatType ?? '',
    available:seat.available, rowNumber:seat.rowNumber, seatColumn:seat.seatColumn, category:seat.category, additionalPrice:seat.surcharge,
    price:seat.price, surcharge:seat.surcharge, priorityPrice:seat.priorityPrice };
}

const formatDate = (value:string) => localDate(value);

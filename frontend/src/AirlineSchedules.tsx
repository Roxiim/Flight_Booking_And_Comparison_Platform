import { useCallback, useEffect, useState, type FormEvent } from 'react';
import { ArrowRight, CalendarDays, Check, ChevronLeft, ChevronRight, Pencil, Plus, Power, Search, X } from 'lucide-react';
import './airline-schedules.css';
import { api, query, type Aircraft, type AdminSchedule, type Airport, type PageOf, type ScheduleImpact, type ScheduleRecurrence, type ScheduleRequest, type ScheduleResult, type Weekday } from './api';

// Audit 03, M-3 (D12): recurring schedules. Every save, activation and deactivation is previewed on the
// server first; the confirmation shows what happens to the generated flights. Route and flight numbers are
// fixed after creation. The UI never computes prices or dates itself.
const WEEKDAYS:{key:Weekday;label:string}[]=[{key:'MONDAY',label:'Mon'},{key:'TUESDAY',label:'Tue'},{key:'WEDNESDAY',label:'Wed'},{key:'THURSDAY',label:'Thu'},{key:'FRIDAY',label:'Fri'},{key:'SATURDAY',label:'Sat'},{key:'SUNDAY',label:'Sun'}];
type Draft={aircraftId:string;originAirportId:string;destinationAirportId:string;flightNumber:string;connecting:boolean;connectionAirportId:string;connectionAircraftId:string;connectionFlightNumber:string;departureTime:string;firstLeg:string;layover:string;secondLeg:string;recurrenceType:ScheduleRecurrence;operatingDays:Weekday[];interval:string;start:string;end:string;price:string;variation:string;refundAllowed:boolean};
type Pending={title:string;confirmLabel:string;done:string;impact:ScheduleImpact;run:()=>Promise<ScheduleResult>};
const money=(amount:number)=>new Intl.NumberFormat('en-GB',{style:'currency',currency:'EUR',minimumFractionDigits:2,maximumFractionDigits:2}).format(amount);
const day=(value:string)=>new Intl.DateTimeFormat('en-GB',{weekday:'short',day:'numeric',month:'short',year:'numeric'}).format(new Date(value+'T12:00:00'));
const hours=(minutes:number)=>Math.floor(minutes/60)+'h '+String(minutes%60).padStart(2,'0')+'m';
const isoDate=(d:Date)=>d.getFullYear()+'-'+String(d.getMonth()+1).padStart(2,'0')+'-'+String(d.getDate()).padStart(2,'0');
const addDays=(days:number,from=new Date())=>{const d=new Date(from);d.setDate(d.getDate()+days);return isoDate(d);};
const recurrence=(s:AdminSchedule)=>s.recurrenceType==='DAILY'?'Daily':s.recurrenceType==='INTERVAL'?`Every ${s.recurrenceIntervalDays} days`:WEEKDAYS.filter(d=>s.operatingDays.includes(d.key)).map(d=>d.label).join(', ');
const emptyDraft=():Draft=>({aircraftId:'',originAirportId:'',destinationAirportId:'',flightNumber:'',connecting:false,connectionAirportId:'',connectionAircraftId:'',connectionFlightNumber:'',departureTime:'09:00',firstLeg:'120',layover:'60',secondLeg:'90',recurrenceType:'WEEKLY',operatingDays:['MONDAY','THURSDAY'],interval:'2',start:addDays(1),end:addDays(90),price:'120.00',variation:'20',refundAllowed:false});
const draftOf=(s:AdminSchedule):Draft=>({aircraftId:String(s.aircraft.id),originAirportId:String(s.origin.id),destinationAirportId:String(s.destination.id),flightNumber:s.flightNumber,connecting:!!s.connection,connectionAirportId:s.connection?String(s.connection.id):'',connectionAircraftId:s.connectionAircraft?String(s.connectionAircraft.id):'',connectionFlightNumber:s.connectionFlightNumber||'',departureTime:s.departureTime.slice(0,5),firstLeg:String(s.firstLegDurationMinutes),layover:String(s.layoverMinutes||60),secondLeg:String(s.secondLegDurationMinutes||90),recurrenceType:s.recurrenceType,operatingDays:s.operatingDays,interval:String(s.recurrenceIntervalDays||2),start:s.effectiveStartDate,end:s.effectiveEndDate||addDays(365,new Date(Math.max(Date.now(),new Date(s.effectiveStartDate+'T12:00:00').getTime()))),price:Number(s.baseFarePrice).toFixed(2),variation:String(Number(s.priceVariationPercent)),refundAllowed:s.refundAllowed});
const requestOf=(d:Draft,version?:number):ScheduleRequest=>({aircraftId:Number(d.aircraftId),originAirportId:Number(d.originAirportId),destinationAirportId:Number(d.destinationAirportId),flightNumber:d.flightNumber.trim().toUpperCase(),connectionAirportId:d.connecting?Number(d.connectionAirportId):null,connectionAircraftId:d.connecting?Number(d.connectionAircraftId):null,connectionFlightNumber:d.connecting?d.connectionFlightNumber.trim().toUpperCase():null,departureTime:d.departureTime,firstLegDurationMinutes:Number(d.firstLeg),layoverMinutes:d.connecting?Number(d.layover):null,secondLegDurationMinutes:d.connecting?Number(d.secondLeg):null,recurrenceType:d.recurrenceType,operatingDays:d.recurrenceType==='WEEKLY'?d.operatingDays:[],recurrenceIntervalDays:d.recurrenceType==='INTERVAL'?Number(d.interval):null,effectiveStartDate:d.start,effectiveEndDate:d.end,baseFarePrice:Number(d.price),currency:'EUR',priceVariationPercent:Number(d.variation),refundAllowed:d.refundAllowed,version});

export default function AirlineSchedules(){
 const [page,setPage]=useState<PageOf<AdminSchedule>|null>(null);
 const [search,setSearch]=useState(''); const [active,setActive]=useState<''|'true'|'false'>('');
 const [airports,setAirports]=useState<Airport[]>([]); const [fleet,setFleet]=useState<Aircraft[]>([]);
 const [loading,setLoading]=useState(true); const [busy,setBusy]=useState(false); const [error,setError]=useState(''); const [notice,setNotice]=useState('');
 const [editor,setEditor]=useState<{schedule:AdminSchedule|null}|null>(null); const [draft,setDraft]=useState<Draft>(emptyDraft());
 const [pending,setPending]=useState<Pending|null>(null);

 const load=useCallback(async(next=0)=>{setLoading(true);setError('');
  try{setPage(await api<PageOf<AdminSchedule>>('/airline-admin/schedules?'+query({search:search.trim()||undefined,active:active||undefined,page:next,size:10})));}
  catch(e){setError((e as Error).message);}finally{setLoading(false);}},[search,active]);
 useEffect(()=>{void load(0);},[active]); // eslint-disable-line react-hooks/exhaustive-deps
 useEffect(()=>{void api<Airport[]>('/airports').then(setAirports).catch(()=>setAirports([]));void api<Aircraft[]>('/aircraft').then(setFleet).catch(()=>setFleet([]));},[]);

 const set=(patch:Partial<Draft>)=>setDraft(current=>({...current,...patch}));
 const openEditor=(schedule:AdminSchedule|null)=>{setError('');setNotice('');setDraft(schedule?draftOf(schedule):emptyDraft());setEditor({schedule});};
 const afterRun=async(result:ScheduleResult,message:string)=>{const i=result.impact;setPending(null);setEditor(null);
  setNotice(`${message} ${i.created} created, ${i.updated} updated, ${i.removed} removed, ${i.kept} kept.`);await load(page?.page??0);};
 const confirm=async()=>{if(!pending)return;setBusy(true);setError('');try{const result=await pending.run();await afterRun(result,pending.done);}catch(e){setPending(null);setError((e as Error).message);}finally{setBusy(false);}};

 async function save(e:FormEvent){e.preventDefault();if(!editor)return;
  if(draft.recurrenceType==='WEEKLY'&&!draft.operatingDays.length){setError('Choose at least one operating day.');return;}
  const existing=editor.schedule;const request=requestOf(draft,existing?.version);
  setBusy(true);setError('');
  try{const impact=await api<ScheduleImpact>('/airline-admin/schedules/preview',{method:'POST',body:JSON.stringify({scheduleId:existing?.id??null,action:'SAVE',schedule:request})});
   setPending({title:existing?`Save ${existing.flightNumber}`:`Create ${request.flightNumber}`,confirmLabel:existing?'Save changes':'Create schedule',done:existing?'Schedule saved:':'Schedule created:',impact,
    run:()=>api<ScheduleResult>(existing?'/airline-admin/schedules/'+existing.id:'/airline-admin/schedules',{method:existing?'PUT':'POST',body:JSON.stringify(request)})});}
  catch(err){setError((err as Error).message);}finally{setBusy(false);}}

 async function toggle(schedule:AdminSchedule){const action=schedule.active?'DEACTIVATE':'ACTIVATE';setBusy(true);setError('');setNotice('');
  try{const impact=await api<ScheduleImpact>('/airline-admin/schedules/preview',{method:'POST',body:JSON.stringify({scheduleId:schedule.id,action})});
   setPending({title:`${schedule.active?'Deactivate':'Activate'} ${schedule.flightNumber}`,confirmLabel:schedule.active?'Deactivate schedule':'Activate schedule',done:schedule.active?'Schedule deactivated:':'Schedule activated:',impact,
    run:()=>api<ScheduleResult>(`/airline-admin/schedules/${schedule.id}/${schedule.active?'deactivate':'activate'}`,{method:'POST'})});}
  catch(e){setError((e as Error).message);}finally{setBusy(false);}}

 const rows=page?.content??[]; const locked=!!editor?.schedule;
 const airportOptions=airports.map(a=><option key={a.id} value={a.id}>{a.iataCode} · {a.city}</option>);
 const fleetOptions=fleet.map(a=><option key={a.id} value={a.id}>{a.registrationNumber} · {a.model}</option>);
 return <section className="admin-pricing-page admin-schedules-page">
  {error&&<div className="admin-alert error" role="alert"><X size={16}/>{error}<button onClick={()=>setError('')} aria-label="Dismiss">×</button></div>}
  {notice&&<div className="admin-alert success" role="status"><Check size={16}/>{notice}<button onClick={()=>setNotice('')} aria-label="Dismiss">×</button></div>}
  <section className="admin-panel admin-flight-panel">
   <header className="admin-panel-head"><div><div className="admin-eyebrow">RECURRING OPERATIONS</div><h2>Schedules</h2><p>Recurring schedules generate bookable flights for the coming months. Changes are previewed before they are applied; flights with bookings or edited by hand are never changed.</p></div><button className="admin-primary" onClick={()=>openEditor(null)}><Plus size={15}/> New schedule</button></header>
   <div className="admin-filter-panel" style={{gridTemplateColumns:'minmax(220px,1.4fr) minmax(140px,.5fr)'}}><label className="admin-search"><Search size={16}/><input value={search} onChange={e=>setSearch(e.target.value)} onKeyDown={e=>e.key==='Enter'&&void load(0)} placeholder="Flight number, airport or city (Enter)"/></label><label>Status<select aria-label="Schedule status" value={active} onChange={e=>setActive(e.target.value as typeof active)}><option value="">All</option><option value="true">Active</option><option value="false">Inactive</option></select></label></div>
   {loading?<div className="admin-empty">Loading schedules…</div>:rows.length?<><div className="admin-table-wrap"><table className="admin-table admin-schedule-table"><thead><tr><th>Flight</th><th>Route</th><th>Departs</th><th>Operates</th><th>Valid</th><th>Base price</th><th>Upcoming flights</th><th>Status</th><th/></tr></thead><tbody>{rows.map(s=><tr key={s.id}>
    <td><strong>{s.flightNumber}</strong>{s.connectionFlightNumber&&<small> + {s.connectionFlightNumber}</small>}</td>
    <td>{s.origin.iataCode} <ArrowRight size={12}/> {s.connection&&<>{s.connection.iataCode} <ArrowRight size={12}/> </>}{s.destination.iataCode}</td>
    <td>{s.departureTime.slice(0,5)} <small>local · {hours(s.totalDurationMinutes)}</small></td>
    <td>{recurrence(s)}</td>
    <td>{day(s.effectiveStartDate)} – {s.effectiveEndDate?day(s.effectiveEndDate):'open-ended'}</td>
    <td>{money(Number(s.baseFarePrice))}<small> ±{Number(s.priceVariationPercent)}%</small></td>
    <td>{s.upcomingFlights}{s.bookedFlights>0&&<small> · {s.bookedFlights} booked</small>}</td>
    <td><span className={'admin-status '+(s.active?'scheduled':'cancelled')}>{s.active?'Active':'Inactive'}</span></td>
    <td><div className="admin-row-actions"><button className="admin-secondary" disabled={busy||!s.editable} title={s.readOnlyReason||'Edit schedule'} aria-label={'Edit '+s.flightNumber} onClick={()=>openEditor(s)}><Pencil size={14}/> Edit</button><button className="admin-secondary" disabled={busy||(!s.active&&!s.editable)} title={!s.active&&!s.editable?s.readOnlyReason||'':''} aria-label={(s.active?'Deactivate ':'Activate ')+s.flightNumber} onClick={()=>void toggle(s)}><Power size={14}/> {s.active?'Deactivate':'Activate'}</button></div></td>
   </tr>)}</tbody></table></div>
   {page&&<div className="admin-pagination"><span>{page.totalElements.toLocaleString('en-GB')} schedules · Page {page.page+1} of {Math.max(1,page.totalPages)}</span><div><button className="admin-secondary" disabled={page.first||loading} onClick={()=>void load(page.page-1)}><ChevronLeft size={14}/> Previous</button><button className="admin-secondary" disabled={page.last||loading} onClick={()=>void load(page.page+1)}>Next <ChevronRight size={14}/></button></div></div>}</>
   :<div className="admin-empty"><CalendarDays size={24}/><strong>No schedules found</strong><span>Create a schedule to generate recurring flights.</span></div>}
  </section>

  {editor&&<div className="admin-editor-backdrop" onMouseDown={e=>e.target===e.currentTarget&&setEditor(null)}><form className="admin-editor admin-schedule-editor" onSubmit={save} aria-label="Schedule editor">
   <header><div><div className="admin-eyebrow">{locked?'EDIT SCHEDULE':'NEW SCHEDULE'}</div><h2>{locked?editor.schedule!.flightNumber:'Recurring flight'}</h2><p>{locked?'Route and flight numbers are fixed; to change them, deactivate this schedule and create a new one.':'Times are local to the departure airport of each leg.'}</p></div><button type="button" className="admin-icon-button" onClick={()=>setEditor(null)} aria-label="Close"><X size={18}/></button></header>
   <div className="admin-form-grid">
    <label>Flight number<input required value={draft.flightNumber} disabled={locked} onChange={e=>set({flightNumber:e.target.value})} placeholder="RO123"/></label>
    <label>Aircraft<select required value={draft.aircraftId} onChange={e=>set({aircraftId:e.target.value})}><option value="">Select aircraft</option>{fleetOptions}</select></label>
    <label>Origin<select required value={draft.originAirportId} disabled={locked} onChange={e=>set({originAirportId:e.target.value})}><option value="">Select airport</option>{airportOptions}</select></label>
    <label>Destination<select required value={draft.destinationAirportId} disabled={locked} onChange={e=>set({destinationAirportId:e.target.value})}><option value="">Select airport</option>{airportOptions}</select></label>
    <label>Departure (local)<input required type="time" value={draft.departureTime} onChange={e=>set({departureTime:e.target.value})}/></label>
    <label>{draft.connecting?'First leg (minutes)':'Duration (minutes)'}<input required type="number" min="20" max="1200" value={draft.firstLeg} onChange={e=>set({firstLeg:e.target.value})}/></label>
    <label className="admin-pricing-check"><input type="checkbox" checked={draft.connecting} disabled={locked} onChange={e=>set({connecting:e.target.checked})}/> Connection operated by your airline</label>
    {draft.connecting&&<>
     <label>Connection airport<select required value={draft.connectionAirportId} disabled={locked} onChange={e=>set({connectionAirportId:e.target.value})}><option value="">Select airport</option>{airportOptions}</select></label>
     <label>Connecting flight number<input required value={draft.connectionFlightNumber} disabled={locked} onChange={e=>set({connectionFlightNumber:e.target.value})} placeholder="RO124"/></label>
     <label>Connecting aircraft<select required value={draft.connectionAircraftId} onChange={e=>set({connectionAircraftId:e.target.value})}><option value="">Select aircraft</option>{fleetOptions}</select></label>
     <label>Layover (minutes)<input required type="number" min="30" max="1440" value={draft.layover} onChange={e=>set({layover:e.target.value})}/></label>
     <label>Second leg (minutes)<input required type="number" min="20" max="1200" value={draft.secondLeg} onChange={e=>set({secondLeg:e.target.value})}/></label>
    </>}
    <label>Repeats<select value={draft.recurrenceType} onChange={e=>set({recurrenceType:e.target.value as ScheduleRecurrence})}><option value="DAILY">Every day</option><option value="WEEKLY">On selected weekdays</option><option value="INTERVAL">Every N days</option></select></label>
    {draft.recurrenceType==='INTERVAL'&&<label>Every (days)<input required type="number" min="1" max="30" value={draft.interval} onChange={e=>set({interval:e.target.value})}/></label>}
    {draft.recurrenceType==='WEEKLY'&&<fieldset className="admin-weekdays"><legend>Operating days</legend>{WEEKDAYS.map(d=><label key={d.key} className="admin-pricing-check"><input type="checkbox" checked={draft.operatingDays.includes(d.key)} onChange={e=>set({operatingDays:e.target.checked?[...draft.operatingDays,d.key]:draft.operatingDays.filter(x=>x!==d.key)})}/> {d.label}</label>)}</fieldset>}
    <label>Valid from<input required type="date" value={draft.start} onChange={e=>set({start:e.target.value})}/></label>
    <label>Valid until<input required type="date" value={draft.end} onChange={e=>set({end:e.target.value})}/></label>
    <label>Base price (EUR)<input required type="number" min="0.01" step="0.01" value={draft.price} onChange={e=>set({price:e.target.value})}/></label>
    <label>Price variation (%)<input required type="number" min="0" max="50" step="0.01" value={draft.variation} onChange={e=>set({variation:e.target.value})}/></label>
    <label className="admin-pricing-check"><input type="checkbox" checked={draft.refundAllowed} onChange={e=>set({refundAllowed:e.target.checked})}/> Refundable base tickets</label>
   </div>
   <div className="admin-pricing-fixed">A schedule is valid for at most one year and is priced in EUR. The daily price of each flight is computed by the platform from the base price and the variation.</div>
   <footer><button type="button" className="admin-secondary" onClick={()=>setEditor(null)}>Cancel</button><button className="admin-primary" disabled={busy}>{busy?'Checking…':'Review changes'}</button></footer>
  </form></div>}

  {pending&&<div className="admin-editor-backdrop"><section className="admin-editor admin-schedule-confirm" role="dialog" aria-modal="true" aria-label="Confirm schedule change">
   <header><div><div className="admin-eyebrow">CONFIRM</div><h2>{pending.title}</h2><p>Computed by the server from the flights generated so far.</p></div><button type="button" className="admin-icon-button" onClick={()=>setPending(null)} aria-label="Close"><X size={18}/></button></header>
   <ul className="admin-impact-list">
    <li><strong data-testid="impact-created">{pending.impact.created}</strong> new flights generated</li>
    <li><strong data-testid="impact-updated">{pending.impact.updated}</strong> flights updated in place</li>
    <li><strong data-testid="impact-removed">{pending.impact.removed}</strong> flights removed</li>
    <li><strong data-testid="impact-kept">{pending.impact.kept}</strong> flights kept as they are (bookings, manual edits or not scheduled)</li>
    <li><strong>{pending.impact.unchanged}</strong> flights unaffected</li>
   </ul>
   {pending.impact.nextDates.length>0&&<p className="admin-impact-dates">Next dates: {pending.impact.nextDates.slice(0,6).map(day).join(' · ')}</p>}
   <footer><button type="button" className="admin-secondary" onClick={()=>setPending(null)}>Back</button><button className="admin-primary" disabled={busy} onClick={()=>void confirm()}>{busy?'Applying…':pending.confirmLabel}</button></footer>
  </section></div>}
 </section>;
}

import { useCallback, useEffect, useRef, useState } from 'react';
import { Activity, AlertTriangle, Clock3, Cpu, Database, Gauge, RefreshCw, Server, Tag, X } from 'lucide-react';
import { api } from './api';

/** Mirrors SystemStatusDtos.SystemStatus: aggregated Actuator/Micrometer data, without configuration or secrets. */
export type SystemStatus = {
  status: string; database: string; measuredAt: string; uptimeSeconds: number;
  memory: { usedBytes: number | null; maxBytes: number | null };
  databasePool: { active: number | null; max: number | null } | null;
  httpRequests: { total: number; meanMs: number | null; maxMs: number | null; clientErrors: number; serverErrors: number };
  version: string;
};

const AUTO_REFRESH_MS = 10_000;
const number = (value: number) => value.toLocaleString('en-GB');
const ms = (value: number | null) => value == null ? '—' : `${value.toLocaleString('en-GB', { maximumFractionDigits: 1 })} ms`;
const mb = (bytes: number) => number(Math.round(bytes / 1048576));
export function uptime(seconds: number) {
  const d = Math.floor(seconds / 86400), h = Math.floor(seconds % 86400 / 3600), m = Math.floor(seconds % 3600 / 60);
  if (d > 0) return `${d} d ${h} h`;
  if (h > 0) return `${h} h ${m} min`;
  if (m > 0) return `${m} min`;
  return `${Math.max(0, Math.floor(seconds))} s`;
}
const health = (code: string) => code === 'UP' ? 'up' : code === 'DOWN' || code === 'OUT_OF_SERVICE' ? 'down' : 'unknown';

/** Platform admin "System status" page. Auto-refresh lives in this component, so leaving the page stops it. */
export default function SystemStatusPage() {
  const [data, setData] = useState<SystemStatus | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [auto, setAuto] = useState(false);
  const inFlight = useRef(false);

  const load = useCallback(async () => {
    if (inFlight.current) return;
    inFlight.current = true; setLoading(true);
    try { setData(await api<SystemStatus>('/platform-admin/system-status')); setError(''); }
    catch (e) { setError((e as Error).message); }
    finally { inFlight.current = false; setLoading(false); }
  }, []);

  useEffect(() => { void load(); }, [load]);
  useEffect(() => {
    if (!auto) return;
    const id = setInterval(() => { void load(); }, AUTO_REFRESH_MS);
    return () => clearInterval(id);
  }, [auto, load]);

  const mem = data?.memory, pool = data?.databasePool, req = data?.httpRequests;
  const memPercent = mem?.usedBytes != null && mem.maxBytes ? Math.round(mem.usedBytes / mem.maxBytes * 100) : null;

  return <section className="system-status" data-testid="system-status">
    <div className="admin-welcome">
      <div><div className="admin-eyebrow">OPERATIONS</div><h1>System status</h1><p>Health and runtime metrics of the backend. Values are counted since the last start.</p></div>
      <div className="system-status-actions">
        <label className="system-status-toggle"><input type="checkbox" checked={auto} onChange={e => setAuto(e.target.checked)} /> Auto-refresh every 10 s</label>
        <button className="admin-primary" onClick={() => void load()} disabled={loading}><RefreshCw size={15} className={loading ? 'spinning' : ''} /> Refresh</button>
      </div>
    </div>
    {error && <div className="admin-alert error" role="alert"><X size={16} />System status could not be loaded: {error}{data && ' Showing the last successful measurement.'}</div>}
    {!data ? (loading ? <div className="admin-loading">Loading system status…</div> : !error && <div className="admin-empty"><AlertTriangle size={21} /><strong>No status data.</strong></div>) : <>
      <p className="system-status-measured">Measured at {new Intl.DateTimeFormat('en-GB', { dateStyle: 'medium', timeStyle: 'medium' }).format(new Date(data.measuredAt))}{auto && ' · auto-refresh on'}</p>
      <div className="admin-stat-grid platform-stat-grid system-status-grid">
        <Card id="status-application" icon={Server} label="Application" tone={health(data.status)} value={data.status} note="Overall health" />
        <Card id="status-database" icon={Database} label="Database" tone={health(data.database)} value={data.database} note="Database health check" />
        <Card id="status-uptime" icon={Clock3} label="Uptime" value={uptime(data.uptimeSeconds)} note="Since the last start" />
        <Card id="status-memory" icon={Cpu} label="JVM heap memory" value={mem?.usedBytes != null ? `${mb(mem.usedBytes)} MB` : '—'}
          note={mem?.usedBytes != null && mem.maxBytes != null ? `${mb(mem.usedBytes)} MB of ${mb(mem.maxBytes)} MB · ${memPercent}% used` : 'Maximum not reported'} />
        <Card id="status-pool" icon={Gauge} label="Database connections" value={pool?.active != null && pool.max != null ? `${pool.active} of ${pool.max}` : '—'}
          note={pool ? 'Active connections in the pool' : 'Pool metrics not available'} />
        <Card id="status-requests" icon={Activity} label="HTTP requests" value={req ? number(req.total) : '0'}
          note={req && req.total > 0 ? `Mean ${ms(req.meanMs)} · max ${ms(req.maxMs)} (recent)` : 'No requests recorded yet'} />
        <Card id="status-errors" icon={AlertTriangle} label="HTTP errors" tone={req && req.serverErrors > 0 ? 'warn' : ''} value={req ? `${number(req.clientErrors)} / ${number(req.serverErrors)}` : '0 / 0'}
          note={req ? `${number(req.clientErrors)} client errors (4xx) · ${number(req.serverErrors)} server errors (5xx)` : '4xx / 5xx'} />
        <Card id="status-version" icon={Tag} label="Version" value={data.version} note="Backend build" />
      </div>
    </>}
  </section>;
}

function Card({ id, icon: Icon, label, value, note, tone = '' }: { id: string; icon: typeof Server; label: string; value: string; note: string; tone?: string }) {
  return <article className={'admin-stat-card system-card ' + tone} data-testid={id}>
    <span className="admin-stat-icon"><Icon size={17} /></span>
    <div><small>{label}</small><strong>{value}</strong><span className="system-card-note">{note}</span></div>
  </article>;
}

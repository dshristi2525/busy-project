import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { Bar, BarChart, CartesianGrid, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts';
import { api, ApiError } from '../api';
import { StatusBadge } from '../components/Badges';
import { ErrorBanner, Spinner } from '../components/common';
import { formatDate } from '../format';
import { STATUSES, type Dashboard } from '../types';

function Stat({ label, value, tone, to }: { label: string; value: number; tone?: string; to?: string }) {
  const body = (
    <>
      <div className="stat-value">{value}</div>
      <div className="stat-label">{label}</div>
    </>
  );
  return to ? <Link to={to} className={`card stat ${tone ?? ''}`}>{body}</Link>
    : <div className={`card stat ${tone ?? ''}`}>{body}</div>;
}

export default function DashboardPage() {
  const [data, setData] = useState<Dashboard | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    api.get<Dashboard>('/api/dashboard')
      .then(setData)
      .catch((e) => setError(e instanceof ApiError ? e.message : 'Could not load the dashboard.'));
  }, []);

  if (error) return <ErrorBanner error={error} />;
  if (!data) return <Spinner />;
  const h = data.headline;
  const maxStatus = Math.max(1, ...Object.values(data.byStatus));
  const weeks = data.resolvedPerWeek.map((w) => ({ week: formatDate(w.weekStart), resolved: w.resolved }));

  return (
    <div className="stack">
      <h1>Dashboard</h1>
      <div className="stats">
        <Stat label="Open (new + open)" value={h.open} to="/queue?status=OPEN" />
        <Stat label="Pending on customer" value={h.pending} to="/queue?status=PENDING" />
        <Stat label="Resolved this week" value={h.resolvedThisWeek} />
        <Stat label="Breaching response time" value={h.breaching} tone={h.breaching ? 'stat-danger' : ''} to="/alerts" />
        <Stat label="At risk (within 30 min)" value={h.atRisk} tone={h.atRisk ? 'stat-warning' : ''} to="/alerts" />
        <Stat label="Unassigned & active" value={h.unassigned} to="/queue?assignee=unassigned" />
      </div>

      <div className="grid-2">
        <section className="card">
          <h2>Tickets by status</h2>
          <div className="bars">
            {STATUSES.map((s) => (
              <Link key={s} to={`/queue?status=${s}`} className="bar-row">
                <span className="bar-label"><StatusBadge status={s} /></span>
                <span className="bar-track">
                  <span className={`bar-fill status-fill-${s.toLowerCase()}`}
                    style={{ width: `${(data.byStatus[s] / maxStatus) * 100}%` }} />
                </span>
                <span className="bar-value">{data.byStatus[s]}</span>
              </Link>
            ))}
          </div>
        </section>

        <section className="card">
          <h2>Resolved per week (last 8 weeks)</h2>
          <div style={{ width: '100%', height: 220 }}>
            <ResponsiveContainer>
              <BarChart data={weeks} margin={{ top: 8, right: 8, bottom: 0, left: -20 }}>
                <CartesianGrid strokeDasharray="3 3" vertical={false} stroke="var(--border)" />
                <XAxis dataKey="week" tick={{ fontSize: 12, fill: 'var(--muted)' }} />
                <YAxis allowDecimals={false} tick={{ fontSize: 12, fill: 'var(--muted)' }} />
                <Tooltip cursor={{ fill: 'var(--hover)' }} formatter={(v) => [v, 'Resolved']}
                  labelFormatter={(l) => `Week of ${l}`} />
                <Bar dataKey="resolved" fill="var(--accent)" radius={[4, 4, 0, 0]} />
              </BarChart>
            </ResponsiveContainer>
          </div>
        </section>
      </div>

      <section className="card">
        <h2>Workload by agent</h2>
        <div className="table-wrap">
          <table className="table">
            <thead>
              <tr><th>Agent</th><th className="num">Open</th><th className="num">Pending</th>
                <th className="num">Resolved / closed</th><th className="num">Breaching</th></tr>
            </thead>
            <tbody>
              {data.byAgent.map((a) => (
                <tr key={a.userId}>
                  <td><Link to={`/queue?assignee=${a.userId}`}>{a.name}</Link></td>
                  <td className="num">{a.open}</td>
                  <td className="num">{a.pending}</td>
                  <td className="num">{a.resolved}</td>
                  <td className={`num ${a.breaching ? 'text-danger' : ''}`}>{a.breaching}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>
    </div>
  );
}

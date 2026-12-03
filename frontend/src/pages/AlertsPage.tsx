import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { api, ApiError } from '../api';
import { notifyAlertsChanged } from '../App';
import { PriorityBadge, SlaBadge, StatusBadge } from '../components/Badges';
import { ErrorBanner, Spinner } from '../components/common';
import type { AlertItem } from '../types';

export default function AlertsPage() {
  const [items, setItems] = useState<AlertItem[] | null>(null);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(() => {
    api.get<AlertItem[]>('/api/alerts')
      .then(setItems)
      .catch((e) => setError(e instanceof ApiError ? e.message : 'Could not load alerts.'));
  }, []);
  useEffect(load, [load]);

  async function acknowledge(ticketId: number) {
    try {
      await api.post(`/api/alerts/${ticketId}/acknowledge`);
      load();
      notifyAlertsChanged();
    } catch (e) {
      setError(e instanceof ApiError ? e.message : 'Could not acknowledge.');
    }
  }

  if (!items) return error ? <ErrorBanner error={error} /> : <Spinner />;
  const breached = items.filter((i) => i.ticket.sla.breached);
  const atRisk = items.filter((i) => !i.ticket.sla.breached);

  return (
    <div className="stack">
      <div className="page-head">
        <h1>SLA alerts</h1>
        <p className="muted">
          Tickets whose response clock has passed its target, or will within 30 minutes. Acknowledging clears
          an alert; if the ticket is later reopened and breaches again, it comes back.
        </p>
      </div>
      <ErrorBanner error={error} onClose={() => setError(null)} />
      {items.length === 0 && <div className="card pad center muted">Nothing at risk right now.</div>}
      {[{ title: 'Breached', list: breached }, { title: 'At risk', list: atRisk }].map(({ title, list }) =>
        list.length > 0 && (
          <section key={title} className="card table-wrap">
            <h2>{title} ({list.length})</h2>
            <table className="table">
              <thead>
                <tr><th>#</th><th>Subject</th><th>Status</th><th>Priority</th><th>Assignee</th><th>Response clock</th><th /></tr>
              </thead>
              <tbody>
                {list.map(({ ticket: t, canAcknowledge }) => (
                  <tr key={t.id}>
                    <td className="muted">{t.id}</td>
                    <td><Link to={`/tickets/${t.id}`} className="subject">{t.subject}</Link></td>
                    <td><StatusBadge status={t.status} /></td>
                    <td><PriorityBadge priority={t.priority} /></td>
                    <td>{t.assignee?.fullName ?? <span className="muted">Unassigned</span>}</td>
                    <td><SlaBadge sla={t.sla} /></td>
                    <td className="right">
                      {canAcknowledge
                        ? <button className="secondary small" onClick={() => acknowledge(t.id)}>Acknowledge</button>
                        : <span className="muted small">{t.assignee ? 'Assignee acknowledges' : 'Claim to acknowledge'}</span>}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </section>
        ))}
    </div>
  );
}

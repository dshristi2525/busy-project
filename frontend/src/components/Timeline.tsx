import { useEffect, useState } from 'react';
import { api, ApiError } from '../api';
import { formatDateTime, label } from '../format';
import type { TimelineEntry } from '../types';
import { ErrorBanner, Spinner } from './common';

function describe(e: TimelineEntry): string {
  switch (e.type) {
    case 'CREATED':
      return 'created the ticket';
    case 'STATUS_CHANGED':
      return `changed status ${label(e.oldValue ?? '')} → ${label(e.newValue ?? '')}`;
    case 'REASSIGNED':
      if (!e.oldValue) return `assigned to ${e.newValue}`;
      if (!e.newValue) return `unassigned ${e.oldValue}`;
      return `reassigned ${e.oldValue} → ${e.newValue}`;
    case 'REPLY_ADDED':
      return `added a ${e.newValue}`;
    case 'EDITED':
      return `edited ${e.oldValue} → ${e.newValue?.replace(/^[^:]+: /, '')}`;
    case 'COLLABORATOR_ADDED':
      return `added ${e.newValue} as collaborator`;
    case 'COLLABORATOR_REMOVED':
      return `removed collaborator ${e.oldValue}`;
    case 'ARCHIVED':
      return 'archived the ticket';
    case 'RESTORED':
      return 'restored the ticket from the archive';
    case 'SLA_ACKNOWLEDGED':
      return `acknowledged the SLA alert (${e.newValue})`;
  }
}

/** Read-only by design: the API has no endpoint to edit or delete any of these entries. */
export default function Timeline({ ticketId, refreshKey }: { ticketId: number; refreshKey: number }) {
  const [entries, setEntries] = useState<TimelineEntry[] | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    api.get<TimelineEntry[]>(`/api/tickets/${ticketId}/timeline`)
      .then(setEntries)
      .catch((e) => setError(e instanceof ApiError ? e.message : 'Could not load the timeline.'));
  }, [ticketId, refreshKey]);

  if (error) return <ErrorBanner error={error} />;
  if (!entries) return <Spinner />;
  return (
    <section className="card">
      <p className="muted small">Permanent record. Entries cannot be edited or deleted by anyone, including supervisors.</p>
      <ol className="timeline">
        {entries.map((e) => (
          <li key={e.id} className={`tl tl-${e.type.toLowerCase()}`}>
            <span className="tl-dot" />
            <div>
              <strong>{e.actor.fullName}</strong> {describe(e)}
              {e.replyInternal && <span className="tag">internal</span>}
              <div className="muted small">{formatDateTime(e.createdAt)}</div>
            </div>
          </li>
        ))}
      </ol>
    </section>
  );
}

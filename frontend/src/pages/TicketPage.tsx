import { useCallback, useEffect, useState, type FormEvent } from 'react';
import { Link, useParams } from 'react-router-dom';
import { api, ApiError } from '../api';
import { notifyAlertsChanged } from '../App';
import { useUser } from '../auth';
import { PriorityBadge, SlaBadge, StatusBadge } from '../components/Badges';
import { ErrorBanner, Spinner, useUsers } from '../components/common';
import Timeline from '../components/Timeline';
import { formatDateTime, label } from '../format';
import {
  CATEGORIES, PRIORITIES, STATUSES,
  type Category, type Priority, type TicketDetail, type TicketStatus,
} from '../types';

type ReplyMode = 'public' | 'internal' | 'customer';

export default function TicketPage() {
  const { id } = useParams();
  const me = useUser();
  const users = useUsers();
  const [ticket, setTicket] = useState<TicketDetail | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [tab, setTab] = useState<'conversation' | 'timeline'>('conversation');
  const [timelineKey, setTimelineKey] = useState(0);

  const load = useCallback(() => {
    api.get<TicketDetail>(`/api/tickets/${id}`)
      .then((t) => { setTicket(t); setError(null); })
      .catch((e) => setError(e instanceof ApiError ? e.message : 'Could not load the ticket.'));
  }, [id]);
  useEffect(load, [load]);

  /** Runs a mutation that returns the updated ticket, surfacing the server's reason on refusal. */
  async function act(fn: () => Promise<TicketDetail | void>, success?: string) {
    setError(null);
    setNotice(null);
    try {
      const updated = await fn();
      if (updated) setTicket(updated);
      else load();
      if (success) setNotice(success);
      setTimelineKey((k) => k + 1);
      notifyAlertsChanged();
      return true;
    } catch (e) {
      setError(e instanceof ApiError ? e.message : 'Something went wrong.');
      return false;
    }
  }

  if (!ticket) return error ? <ErrorBanner error={error} /> : <Spinner />;
  const t = ticket;
  const a = t.actions;

  return (
    <div className="stack">
      <div className="crumbs"><Link to="/queue">← Queue</Link></div>
      <div className="ticket-head">
        <div>
          <h1>
            <span className="muted">#{t.id}</span> {t.subject}
          </h1>
          <div className="meta-row">
            <StatusBadge status={t.status} />
            <PriorityBadge priority={t.priority} />
            <span className="badge">{label(t.category)}</span>
            <SlaBadge sla={t.sla} />
            {t.archivedAt && <span className="badge badge-archived">Archived {formatDateTime(t.archivedAt)}</span>}
          </div>
        </div>
      </div>

      {t.alertActive && !t.alertAcknowledged && (
        <div className={`banner ${t.sla.breached ? 'banner-error' : 'banner-warning'}`}>
          <span>
            {t.sla.breached ? 'This ticket has breached its response target.' : 'This ticket is about to breach its response target.'}
          </span>
          {a.canAcknowledgeAlert && (
            <button className="secondary small"
              onClick={() => act(() => api.post(`/api/alerts/${t.id}/acknowledge`), 'Alert acknowledged.')}>
              Acknowledge
            </button>
          )}
        </div>
      )}
      {t.alertActive && t.alertAcknowledged && (
        <div className="banner banner-muted">SLA alert acknowledged for this cycle.</div>
      )}

      <ErrorBanner error={error} onClose={() => setError(null)} />
      {notice && <div className="banner banner-ok">{notice}</div>}

      <div className="ticket-layout">
        <div className="stack">
          <div className="tabs">
            <button className={tab === 'conversation' ? 'tab tab-on' : 'tab'} onClick={() => setTab('conversation')}>
              Conversation ({t.replies.length})
            </button>
            <button className={tab === 'timeline' ? 'tab tab-on' : 'tab'} onClick={() => setTab('timeline')}>
              Timeline
            </button>
          </div>

          {tab === 'conversation' ? (
            <>
              <section className="card">
                <div className="message-head">
                  <strong>{t.requesterName}</strong>
                  <span className="muted small">{t.requesterEmail} · {formatDateTime(t.createdAt)}</span>
                </div>
                <p className="pre">{t.description}</p>
              </section>

              {t.replies.map((r) => (
                <section key={r.id}
                  className={`card message ${r.internal ? 'message-internal' : r.authorKind === 'CUSTOMER' ? 'message-customer' : ''}`}>
                  <div className="message-head">
                    <strong>{r.authorKind === 'CUSTOMER' ? t.requesterName : r.recordedBy.fullName}</strong>
                    <span className="tag">
                      {r.internal ? 'Internal note' : r.authorKind === 'CUSTOMER' ? 'Customer' : 'Reply to customer'}
                    </span>
                    <span className="muted small">
                      {formatDateTime(r.createdAt)}
                      {r.authorKind === 'CUSTOMER' && ` · logged by ${r.recordedBy.fullName}`}
                    </span>
                  </div>
                  <p className="pre">{r.body}</p>
                </section>
              ))}

              {a.canReply && <ReplyForm ticket={t} onSubmit={(body) => act(() => api.post<TicketDetail>(`/api/tickets/${t.id}/replies`, body))} />}
            </>
          ) : (
            <Timeline ticketId={t.id} refreshKey={timelineKey} />
          )}
        </div>

        <aside className="stack">
          <StatusPanel ticket={t}
            onMove={(status) => act(() => api.post<TicketDetail>(`/api/tickets/${t.id}/status`, { status }),
              `Moved to ${label(status)}.`)} />

          <section className="card">
            <h3>Assignee</h3>
            <p>{t.assignee?.fullName ?? <span className="muted">Unassigned</span>}</p>
            {a.canAssign && (
              <select value={t.assignee?.id ?? ''} aria-label="Assign to"
                onChange={(e) => act(() => api.put<TicketDetail>(`/api/tickets/${t.id}/assignee`,
                  { assigneeId: e.target.value ? Number(e.target.value) : null }), 'Reassigned.')}>
                <option value="">Unassigned</option>
                {users.map((u) => <option key={u.id} value={u.id}>{u.fullName}</option>)}
              </select>
            )}
            {a.canClaim && (
              <button className="primary"
                onClick={() => act(() => api.post<TicketDetail>(`/api/tickets/${t.id}/claim`), 'Ticket is yours.')}>
                Claim this ticket
              </button>
            )}
            {!a.canAssign && !a.canClaim && me.role === 'AGENT' && (
              <p className="muted small">Only a supervisor can reassign this ticket.</p>
            )}
          </section>

          <section className="card">
            <h3>Collaborators</h3>
            {t.collaborators.length === 0 && <p className="muted small">None yet.</p>}
            <ul className="plain">
              {t.collaborators.map((c) => (
                <li key={c.id} className="row-between">
                  <span>{c.fullName}</span>
                  {a.canManageCollaborators && (
                    <button className="link small"
                      onClick={() => act(() => api.del<TicketDetail>(`/api/tickets/${t.id}/collaborators/${c.id}`))}>
                      Remove
                    </button>
                  )}
                </li>
              ))}
            </ul>
            {a.canManageCollaborators && (
              <select value="" aria-label="Add collaborator"
                onChange={(e) => e.target.value && act(() => api.post<TicketDetail>(
                  `/api/tickets/${t.id}/collaborators`, { userId: Number(e.target.value) }))}>
                <option value="">Add collaborator…</option>
                {users
                  .filter((u) => u.id !== t.assignee?.id && !t.collaborators.some((c) => c.id === u.id))
                  .map((u) => <option key={u.id} value={u.id}>{u.fullName}</option>)}
              </select>
            )}
          </section>

          <DetailsPanel ticket={t}
            onSave={(changes) => act(() => api.patch<TicketDetail>(`/api/tickets/${t.id}`, changes), 'Saved.')} />

          {a.canArchive && (
            <section className="card">
              <h3>Archive</h3>
              <p className="muted small">
                Archived tickets leave every default view but keep their full history.
              </p>
              {t.archivedAt
                ? <button className="secondary" onClick={() => act(() => api.post<TicketDetail>(`/api/tickets/${t.id}/restore`), 'Restored.')}>Restore</button>
                : <button className="secondary" onClick={() => act(() => api.post<TicketDetail>(`/api/tickets/${t.id}/archive`), 'Archived.')}>Archive</button>}
            </section>
          )}
        </aside>
      </div>
    </div>
  );
}

function StatusPanel({ ticket, onMove }: { ticket: TicketDetail; onMove: (s: TicketStatus) => void }) {
  const [other, setOther] = useState('');
  const allowed = ticket.transitions.filter((x) => x.allowed);
  const blocked = ticket.transitions.filter((x) => !x.allowed);
  return (
    <section className="card">
      <h3>Status</h3>
      <div className="button-col">
        {allowed.map((x) => (
          <button key={x.status} className="secondary" onClick={() => onMove(x.status)}>
            {verb(ticket.status, x.status)}
          </button>
        ))}
      </div>
      {blocked.map((x) => (
        <p key={x.status} className="muted small">{label(x.status)}: {x.reason}</p>
      ))}
      {ticket.actions.canEdit && (
        // Lets you attempt any move; the server decides and explains a refusal.
        <div className="row small-gap">
          <select value={other} onChange={(e) => setOther(e.target.value)} aria-label="Move to status">
            <option value="">Move to any status…</option>
            {STATUSES.filter((s) => s !== ticket.status).map((s) => <option key={s} value={s}>{label(s)}</option>)}
          </select>
          <button className="secondary small" disabled={!other}
            onClick={() => { onMove(other as TicketStatus); setOther(''); }}>
            Go
          </button>
        </div>
      )}
      <p className="muted small">
        Pending pauses the response clock while we wait on the customer. Closed tickets can be reopened for 7 days.
      </p>
    </section>
  );
}

function verb(from: TicketStatus, to: TicketStatus): string {
  if (to === 'OPEN') return from === 'NEW' ? 'Start work (Open)' : from === 'PENDING' ? 'Back to Open' : 'Reopen';
  if (to === 'PENDING') return 'Wait on customer (Pending)';
  if (to === 'RESOLVED') return 'Resolve';
  if (to === 'CLOSED') return 'Close';
  return label(to);
}

function ReplyForm({ ticket, onSubmit }: {
  ticket: TicketDetail;
  onSubmit: (body: { body: string; internal: boolean; authorKind: string; thenStatus: string | null }) => Promise<boolean>;
}) {
  const [body, setBody] = useState('');
  const [mode, setMode] = useState<ReplyMode>('public');
  const [thenStatus, setThenStatus] = useState('');
  const [busy, setBusy] = useState(false);
  const statusChoices = ticket.transitions.filter((x) => x.allowed && x.status !== 'CLOSED');

  async function submit(e: FormEvent) {
    e.preventDefault();
    if (!body.trim()) return;
    setBusy(true);
    const ok = await onSubmit({
      body,
      internal: mode === 'internal',
      authorKind: mode === 'customer' ? 'CUSTOMER' : 'AGENT',
      thenStatus: mode === 'customer' || !thenStatus ? null : thenStatus,
    });
    setBusy(false);
    if (ok) {
      setBody('');
      setThenStatus('');
    }
  }

  return (
    <form className={`card reply-form ${mode === 'internal' ? 'message-internal' : ''}`} onSubmit={submit}>
      <div className="tabs small">
        <button type="button" className={mode === 'public' ? 'tab tab-on' : 'tab'} onClick={() => setMode('public')}>Reply to customer</button>
        <button type="button" className={mode === 'internal' ? 'tab tab-on' : 'tab'} onClick={() => setMode('internal')}>Internal note</button>
        <button type="button" className={mode === 'customer' ? 'tab tab-on' : 'tab'} onClick={() => setMode('customer')}>Log customer reply</button>
      </div>
      <textarea rows={4} value={body} onChange={(e) => setBody(e.target.value)} required
        placeholder={mode === 'internal' ? 'Only visible to the team…'
          : mode === 'customer' ? "Paste what the customer wrote. This reopens Pending/Resolved tickets."
            : 'Write to the customer…'} />
      <div className="row-between">
        {mode !== 'customer' ? (
          <select value={thenStatus} onChange={(e) => setThenStatus(e.target.value)} aria-label="Then set status">
            <option value="">Keep status ({label(ticket.status)})</option>
            {statusChoices.map((x) => <option key={x.status} value={x.status}>…and set {label(x.status)}</option>)}
          </select>
        ) : <span className="muted small">Customer replies move Pending → Open and reopen resolved tickets.</span>}
        <button className="primary" disabled={busy || !body.trim()}>
          {mode === 'internal' ? 'Add note' : mode === 'customer' ? 'Log reply' : 'Send reply'}
        </button>
      </div>
    </form>
  );
}

function DetailsPanel({ ticket, onSave }: {
  ticket: TicketDetail;
  onSave: (changes: Record<string, string>) => Promise<boolean>;
}) {
  const [editing, setEditing] = useState(false);
  const [form, setForm] = useState({
    subject: ticket.subject, description: ticket.description, requesterName: ticket.requesterName,
    requesterEmail: ticket.requesterEmail, priority: ticket.priority as Priority, category: ticket.category as Category,
  });
  useEffect(() => {
    setForm({
      subject: ticket.subject, description: ticket.description, requesterName: ticket.requesterName,
      requesterEmail: ticket.requesterEmail, priority: ticket.priority, category: ticket.category,
    });
  }, [ticket]);

  async function save(e: FormEvent) {
    e.preventDefault();
    if (await onSave(form)) setEditing(false);
  }

  if (!editing) {
    return (
      <section className="card">
        <div className="row-between">
          <h3>Details</h3>
          {ticket.actions.canEdit && <button className="link small" onClick={() => setEditing(true)}>Edit</button>}
        </div>
        <dl className="details">
          <dt>Requester</dt><dd>{ticket.requesterName}<br /><span className="muted small">{ticket.requesterEmail}</span></dd>
          <dt>Priority</dt><dd>{label(ticket.priority)} · {ticket.sla.targetMinutes / 60}h target</dd>
          <dt>Category</dt><dd>{label(ticket.category)}</dd>
          <dt>Created</dt><dd>{formatDateTime(ticket.createdAt)} by {ticket.createdBy.fullName}</dd>
          <dt>Updated</dt><dd>{formatDateTime(ticket.updatedAt)}</dd>
          {ticket.resolvedAt && <><dt>Resolved</dt><dd>{formatDateTime(ticket.resolvedAt)}</dd></>}
          {ticket.closedAt && <><dt>Closed</dt><dd>{formatDateTime(ticket.closedAt)}</dd></>}
        </dl>
      </section>
    );
  }

  return (
    <form className="card form" onSubmit={save}>
      <h3>Edit details</h3>
      <label>Subject<input value={form.subject} maxLength={200} required onChange={(e) => setForm({ ...form, subject: e.target.value })} /></label>
      <label>Description<textarea rows={4} value={form.description} required onChange={(e) => setForm({ ...form, description: e.target.value })} /></label>
      <label>Requester name<input value={form.requesterName} required onChange={(e) => setForm({ ...form, requesterName: e.target.value })} /></label>
      <label>Requester email<input type="email" value={form.requesterEmail} required onChange={(e) => setForm({ ...form, requesterEmail: e.target.value })} /></label>
      <label>Priority
        <select value={form.priority} onChange={(e) => setForm({ ...form, priority: e.target.value as Priority })}>
          {PRIORITIES.map((p) => <option key={p} value={p}>{label(p)}</option>)}
        </select>
      </label>
      <label>Category
        <select value={form.category} onChange={(e) => setForm({ ...form, category: e.target.value as Category })}>
          {CATEGORIES.map((c) => <option key={c} value={c}>{label(c)}</option>)}
        </select>
      </label>
      <div className="row">
        <button className="primary">Save</button>
        <button type="button" className="secondary" onClick={() => setEditing(false)}>Cancel</button>
      </div>
    </form>
  );
}

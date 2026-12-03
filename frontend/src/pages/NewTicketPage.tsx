import { useState, type FormEvent } from 'react';
import { useNavigate } from 'react-router-dom';
import { api, ApiError } from '../api';
import { useUser } from '../auth';
import { ErrorBanner, useUsers } from '../components/common';
import { label } from '../format';
import { CATEGORIES, PRIORITIES, type TicketDetail } from '../types';

export default function NewTicketPage() {
  const me = useUser();
  const users = useUsers();
  const navigate = useNavigate();
  const [error, setError] = useState<string | null>(null);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [busy, setBusy] = useState(false);
  const [form, setForm] = useState({
    subject: '', description: '', requesterName: '', requesterEmail: '',
    priority: 'MEDIUM', category: 'HOW_TO',
    assigneeId: me.role === 'AGENT' ? String(me.id) : '',
  });
  const set = (k: keyof typeof form) => (e: { target: { value: string } }) => setForm({ ...form, [k]: e.target.value });

  async function submit(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    setError(null);
    setFieldErrors({});
    try {
      const created = await api.post<TicketDetail>('/api/tickets', {
        ...form,
        assigneeId: form.assigneeId ? Number(form.assigneeId) : null,
      });
      navigate(`/tickets/${created.id}`);
    } catch (err) {
      if (err instanceof ApiError) {
        setError(err.message);
        setFieldErrors(err.fieldErrors ?? {});
      } else setError('Could not create the ticket.');
    } finally {
      setBusy(false);
    }
  }

  // Agents can leave a ticket unassigned or take it themselves; supervisors can pick anyone.
  const assigneeOptions = me.role === 'SUPERVISOR' ? users : users.filter((u) => u.id === me.id);

  return (
    <form className="card form narrow" onSubmit={submit}>
      <h1>New ticket</h1>
      <ErrorBanner error={error} />
      <label>Subject
        <input value={form.subject} onChange={set('subject')} maxLength={200} required />
        {fieldErrors.subject && <span className="field-error">{fieldErrors.subject}</span>}
      </label>
      <label>Description
        <textarea rows={6} value={form.description} onChange={set('description')} required />
      </label>
      <div className="grid-2">
        <label>Requester name<input value={form.requesterName} onChange={set('requesterName')} required /></label>
        <label>Requester email
          <input type="email" value={form.requesterEmail} onChange={set('requesterEmail')} required />
          {fieldErrors.requesterEmail && <span className="field-error">{fieldErrors.requesterEmail}</span>}
        </label>
      </div>
      <div className="grid-3">
        <label>Priority
          <select value={form.priority} onChange={set('priority')}>
            {PRIORITIES.map((p) => <option key={p} value={p}>{label(p)}</option>)}
          </select>
        </label>
        <label>Category
          <select value={form.category} onChange={set('category')}>
            {CATEGORIES.map((c) => <option key={c} value={c}>{label(c)}</option>)}
          </select>
        </label>
        <label>Assignee
          <select value={form.assigneeId} onChange={set('assigneeId')}>
            <option value="">Unassigned</option>
            {assigneeOptions.map((u) => <option key={u.id} value={u.id}>{u.fullName}</option>)}
          </select>
        </label>
      </div>
      <div className="row">
        <button className="primary" disabled={busy}>{busy ? 'Creating…' : 'Create ticket'}</button>
        <button type="button" className="secondary" onClick={() => navigate(-1)}>Cancel</button>
      </div>
    </form>
  );
}

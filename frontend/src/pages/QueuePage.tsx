import { useEffect, useMemo, useState, type FormEvent } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { api, ApiError, download } from '../api';
import { notifyAlertsChanged } from '../App';
import { useUser } from '../auth';
import { PriorityBadge, SlaBadge, StatusBadge } from '../components/Badges';
import { ErrorBanner, useUsers } from '../components/common';
import { formatDateTime, label, relative } from '../format';
import { CATEGORIES, PRIORITIES, STATUSES, type BulkResult, type Page, type TicketListItem } from '../types';

const PAGE_SIZE = 20;

/**
 * The queue. All filter state lives in the URL query string, which is passed straight through
 * to the API: filtering, sorting and paging all happen on the server. The URL is also shareable
 * and survives a refresh, and Export uses exactly the same parameters.
 */
export default function QueuePage({ scope }: { scope: 'all' | 'mine' }) {
  const me = useUser();
  const users = useUsers();
  const [params, setParams] = useSearchParams();
  const [data, setData] = useState<Page<TicketListItem> | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);
  const [selected, setSelected] = useState<Set<number>>(new Set());
  const [bulkAssignee, setBulkAssignee] = useState('');
  const [bulkResult, setBulkResult] = useState<BulkResult | null>(null);
  const [reloadKey, setReloadKey] = useState(0);
  const [searchText, setSearchText] = useState(params.get('q') ?? '');

  const statuses = params.getAll('status');
  const page = Number(params.get('page') ?? '0');
  const sort = params.get('sort') ?? 'created';
  const dir = params.get('dir') ?? 'desc';

  const apiQuery = useMemo(() => {
    const q = new URLSearchParams(params);
    q.set('scope', scope);
    q.set('size', String(PAGE_SIZE));
    if (!q.has('page')) q.set('page', '0');
    return q.toString();
  }, [params, scope]);

  useEffect(() => {
    let cancelled = false;
    setLoading(true);
    api.get<Page<TicketListItem>>(`/api/tickets?${apiQuery}`)
      .then((d) => { if (!cancelled) { setData(d); setError(null); } })
      .catch((e) => { if (!cancelled) setError(e instanceof ApiError ? e.message : 'Could not load tickets.'); })
      .finally(() => { if (!cancelled) setLoading(false); });
    return () => { cancelled = true; };
  }, [apiQuery, reloadKey]);

  // Selection is per result set; changing filters or page clears it.
  useEffect(() => setSelected(new Set()), [apiQuery]);

  function update(changes: Record<string, string | string[] | null>, keepPage = false) {
    const next = new URLSearchParams(params);
    for (const [key, value] of Object.entries(changes)) {
      next.delete(key);
      if (Array.isArray(value)) value.forEach((v) => next.append(key, v));
      else if (value !== null && value !== '') next.set(key, value);
    }
    if (!keepPage) next.delete('page');
    setParams(next);
  }

  function toggleStatus(s: string) {
    update({ status: statuses.includes(s) ? statuses.filter((x) => x !== s) : [...statuses, s] });
  }

  function onSearch(e: FormEvent) {
    e.preventDefault();
    update({ q: searchText.trim() || null });
  }

  function toggleSort(field: string) {
    if (sort === field) update({ dir: dir === 'desc' ? 'asc' : 'desc' }, true);
    else update({ sort: field, dir: 'desc' }, true);
  }

  const items = data?.items ?? [];
  const allOnPageSelected = items.length > 0 && items.every((t) => selected.has(t.id));
  function toggleAll() {
    setSelected(allOnPageSelected ? new Set() : new Set(items.map((t) => t.id)));
  }
  function toggleOne(id: number) {
    const next = new Set(selected);
    if (next.has(id)) next.delete(id);
    else next.add(id);
    setSelected(next);
  }

  async function runBulk(kind: 'reassign' | 'close') {
    const ticketIds = [...selected];
    if (kind === 'reassign' && !bulkAssignee) {
      setError('Choose who to reassign the selected tickets to.');
      return;
    }
    try {
      const result = kind === 'reassign'
        ? await api.post<BulkResult>('/api/tickets/bulk/reassign', { ticketIds, assigneeId: Number(bulkAssignee) })
        : await api.post<BulkResult>('/api/tickets/bulk/close', { ticketIds });
      setBulkResult(result);
      setSelected(new Set());
      setReloadKey((k) => k + 1);
      notifyAlertsChanged();
    } catch (e) {
      setError(e instanceof ApiError ? e.message : 'Bulk action failed.');
    }
  }

  async function exportCsv() {
    const q = new URLSearchParams(params);
    q.set('scope', scope);
    q.delete('page');
    try {
      await download(`/api/tickets/export?${q.toString()}`, 'tickets.csv');
    } catch (e) {
      setError(e instanceof ApiError ? e.message : 'Export failed.');
    }
  }

  const sortArrow = (field: string) => (sort === field ? (dir === 'desc' ? ' ↓' : ' ↑') : '');
  const archived = params.get('archived') === 'true';
  const hasFilters = [...params.keys()].some((k) => !['page', 'sort', 'dir'].includes(k));

  return (
    <div className="stack">
      <div className="page-head">
        <h1>{scope === 'mine' ? 'My tickets' : archived ? 'Archived tickets' : 'Queue'}</h1>
        <p className="muted">
          {scope === 'mine'
            ? 'Every ticket where you are the primary assignee or a collaborator.'
            : me.role === 'SUPERVISOR'
              ? 'The whole queue.'
              : 'Your tickets plus unassigned ones you can pick up.'}
        </p>
      </div>

      <section className="card filters">
        <form onSubmit={onSearch} className="search-row">
          <input type="search" placeholder="Search subject and description…" value={searchText}
            onChange={(e) => setSearchText(e.target.value)} aria-label="Search" />
          <button className="primary">Search</button>
        </form>
        <div className="filter-row">
          <div className="chips" role="group" aria-label="Status">
            {STATUSES.map((s) => (
              <button key={s} type="button" className={`chip ${statuses.includes(s) ? 'chip-on' : ''}`}
                onClick={() => toggleStatus(s)}>
                {label(s)}
              </button>
            ))}
          </div>
          <select value={params.get('priority') ?? ''} onChange={(e) => update({ priority: e.target.value })}
            aria-label="Priority">
            <option value="">Any priority</option>
            {PRIORITIES.map((p) => <option key={p} value={p}>{label(p)}</option>)}
          </select>
          <select value={params.get('category') ?? ''} onChange={(e) => update({ category: e.target.value })}
            aria-label="Category">
            <option value="">Any category</option>
            {CATEGORIES.map((c) => <option key={c} value={c}>{label(c)}</option>)}
          </select>
          <select value={params.get('assignee') ?? ''} onChange={(e) => update({ assignee: e.target.value })}
            aria-label="Assignee">
            <option value="">Any assignee</option>
            <option value="me">Me</option>
            <option value="unassigned">Unassigned</option>
            {users.map((u) => <option key={u.id} value={u.id}>{u.fullName}</option>)}
          </select>
          <label className="inline">
            <input type="checkbox" checked={archived}
              onChange={(e) => update({ archived: e.target.checked ? 'true' : null })} />
            Archived
          </label>
          {hasFilters && (
            <button className="link" onClick={() => { setSearchText(''); setParams(new URLSearchParams()); }}>
              Clear filters
            </button>
          )}
        </div>
      </section>

      <ErrorBanner error={error} onClose={() => setError(null)} />

      {bulkResult && (
        <section className="card bulk-result">
          <div className="row-between">
            <strong>
              Bulk action: {bulkResult.succeeded} succeeded, {bulkResult.refused} refused
            </strong>
            <button className="link" onClick={() => setBulkResult(null)}>Dismiss</button>
          </div>
          <ul>
            {bulkResult.results.map((r) => (
              <li key={r.ticketId} className={r.success ? 'text-ok' : 'text-danger'}>
                <Link to={`/tickets/${r.ticketId}`}>#{r.ticketId}</Link>: {r.success ? '✓ ' : '✗ '}{r.message}
              </li>
            ))}
          </ul>
        </section>
      )}

      <div className="toolbar">
        <span className="muted">
          {data ? `${data.total} ticket${data.total === 1 ? '' : 's'}` : ''}
          {loading && ' · loading…'}
        </span>
        <div className="toolbar-actions">
          {selected.size > 0 && me.role === 'SUPERVISOR' && (
            <>
              <span>{selected.size} selected:</span>
              <select value={bulkAssignee} onChange={(e) => setBulkAssignee(e.target.value)} aria-label="Reassign to">
                <option value="">Reassign to…</option>
                {users.map((u) => <option key={u.id} value={u.id}>{u.fullName}</option>)}
              </select>
              <button className="secondary" onClick={() => runBulk('reassign')}>Reassign</button>
              <button className="secondary" onClick={() => runBulk('close')}>Close</button>
            </>
          )}
          {selected.size > 0 && me.role !== 'SUPERVISOR' && (
            <span className="muted">Bulk reassign and close are for supervisors.</span>
          )}
          <button className="secondary" onClick={exportCsv} disabled={!data?.total}>Export CSV</button>
        </div>
      </div>

      <div className="card table-wrap">
        <table className="table queue">
          <thead>
            <tr>
              <th className="check">
                <input type="checkbox" checked={allOnPageSelected} onChange={toggleAll} aria-label="Select page" />
              </th>
              <th>#</th>
              <th>Subject</th>
              <th>Status</th>
              <th><button className="th-sort" onClick={() => toggleSort('priority')}>Priority{sortArrow('priority')}</button></th>
              <th>Assignee</th>
              <th>Response clock</th>
              <th><button className="th-sort" onClick={() => toggleSort('created')}>Created{sortArrow('created')}</button></th>
              <th><button className="th-sort" onClick={() => toggleSort('updated')}>Updated{sortArrow('updated')}</button></th>
            </tr>
          </thead>
          <tbody>
            {items.map((t) => (
              <tr key={t.id} className={selected.has(t.id) ? 'selected' : ''}>
                <td className="check">
                  <input type="checkbox" checked={selected.has(t.id)} onChange={() => toggleOne(t.id)}
                    aria-label={`Select ticket ${t.id}`} />
                </td>
                <td className="muted">{t.id}</td>
                <td>
                  <Link to={`/tickets/${t.id}`} className="subject">{t.subject}</Link>
                  <div className="muted small">{t.requesterName} · {label(t.category)}</div>
                </td>
                <td><StatusBadge status={t.status} /></td>
                <td><PriorityBadge priority={t.priority} /></td>
                <td>{t.assignee?.fullName ?? <span className="muted">Unassigned</span>}</td>
                <td><SlaBadge sla={t.sla} /></td>
                <td className="nowrap" title={formatDateTime(t.createdAt)}>{relative(t.createdAt)}</td>
                <td className="nowrap" title={formatDateTime(t.updatedAt)}>{relative(t.updatedAt)}</td>
              </tr>
            ))}
            {data && items.length === 0 && (
              <tr><td colSpan={9} className="muted pad center">No tickets match these filters.</td></tr>
            )}
          </tbody>
        </table>
      </div>

      {data && data.totalPages > 1 && (
        <div className="pager">
          <button className="secondary" disabled={page <= 0} onClick={() => update({ page: String(page - 1) }, true)}>
            ← Previous
          </button>
          <span>Page {page + 1} of {data.totalPages} · {data.total} matches</span>
          <button className="secondary" disabled={page + 1 >= data.totalPages}
            onClick={() => update({ page: String(page + 1) }, true)}>
            Next →
          </button>
        </div>
      )}
    </div>
  );
}

import { useEffect, useState } from 'react';
import { api } from '../api';
import type { UserSummary } from '../types';

export function ErrorBanner({ error, onClose }: { error: string | null; onClose?: () => void }) {
  if (!error) return null;
  return (
    <div className="banner banner-error" role="alert">
      <span>{error}</span>
      {onClose && (
        <button className="link" onClick={onClose} aria-label="Dismiss">
          ×
        </button>
      )}
    </div>
  );
}

export function Spinner() {
  return <div className="muted pad">Loading…</div>;
}

/** All active users, fetched once per mount; used by assignee and collaborator pickers. */
export function useUsers(): UserSummary[] {
  const [users, setUsers] = useState<UserSummary[]>([]);
  useEffect(() => {
    api.get<UserSummary[]>('/api/users').then(setUsers).catch(() => setUsers([]));
  }, []);
  return users;
}

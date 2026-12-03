import { useCallback, useEffect, useState } from 'react';
import { NavLink, Navigate, Route, Routes, useLocation } from 'react-router-dom';
import { api } from './api';
import { useAuth } from './auth';
import { Spinner } from './components/common';
import AlertsPage from './pages/AlertsPage';
import DashboardPage from './pages/DashboardPage';
import LoginPage from './pages/LoginPage';
import NewTicketPage from './pages/NewTicketPage';
import QueuePage from './pages/QueuePage';
import TicketPage from './pages/TicketPage';

/** Fired after anything that can change the alert count (acknowledge, status change...). */
export const ALERTS_CHANGED = 'alerts-changed';
export function notifyAlertsChanged() {
  window.dispatchEvent(new Event(ALERTS_CHANGED));
}

function useAlertCount(enabled: boolean): number {
  const [count, setCount] = useState(0);
  const location = useLocation();
  const refresh = useCallback(() => {
    if (!enabled) return;
    api.get<{ count: number }>('/api/alerts/count').then((r) => setCount(r.count)).catch(() => {});
  }, [enabled]);

  useEffect(refresh, [refresh, location.pathname]);
  useEffect(() => {
    // Clocks keep running while the page is open, so re-check every minute.
    const timer = window.setInterval(refresh, 60_000);
    window.addEventListener(ALERTS_CHANGED, refresh);
    return () => {
      window.clearInterval(timer);
      window.removeEventListener(ALERTS_CHANGED, refresh);
    };
  }, [refresh]);
  return count;
}

export default function App() {
  const { user, loading, logout } = useAuth();
  const alertCount = useAlertCount(!!user);

  if (loading) return <Spinner />;
  if (!user) return <LoginPage />;

  return (
    <div className="shell">
      <header className="topbar">
        <div className="brand">Support Queue</div>
        <nav className="nav">
          <NavLink to="/" end>Dashboard</NavLink>
          <NavLink to="/queue">Queue</NavLink>
          <NavLink to="/mine">My tickets</NavLink>
          <NavLink to="/alerts">
            Alerts
            {alertCount > 0 && <span className="count-badge" aria-label={`${alertCount} alerts`}>{alertCount}</span>}
          </NavLink>
          <NavLink to="/tickets/new" className="nav-cta">+ New ticket</NavLink>
        </nav>
        <div className="whoami">
          <span>
            {user.fullName} <span className="role-tag">{user.role === 'SUPERVISOR' ? 'Supervisor' : 'Agent'}</span>
          </span>
          <button className="link" onClick={logout}>Sign out</button>
        </div>
      </header>
      <main className="content">
        <Routes>
          <Route path="/" element={<DashboardPage />} />
          <Route path="/queue" element={<QueuePage scope="all" key="all" />} />
          <Route path="/mine" element={<QueuePage scope="mine" key="mine" />} />
          <Route path="/alerts" element={<AlertsPage />} />
          <Route path="/tickets/new" element={<NewTicketPage />} />
          <Route path="/tickets/:id" element={<TicketPage />} />
          <Route path="*" element={<Navigate to="/" replace />} />
        </Routes>
      </main>
    </div>
  );
}

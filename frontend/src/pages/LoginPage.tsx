import { useState, type FormEvent } from 'react';
import { ApiError } from '../api';
import { useAuth } from '../auth';
import { ErrorBanner } from '../components/common';

const DEMO = [
  { label: 'Supervisor', email: 'supervisor@demo.test' },
  { label: 'Agent', email: 'maya@demo.test' },
];

export default function LoginPage() {
  const { login } = useAuth();
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function submit(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    setError(null);
    try {
      await login(email, password);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Could not reach the server. It may be waking up; try again in a minute.');
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="login-wrap">
      <form className="card login-card" onSubmit={submit}>
        <h1>Support Queue</h1>
        <p className="muted">Sign in to the shared support queue.</p>
        <ErrorBanner error={error} />
        <label>
          Email
          <input type="email" value={email} onChange={(e) => setEmail(e.target.value)} required autoFocus />
        </label>
        <label>
          Password
          <input type="password" value={password} onChange={(e) => setPassword(e.target.value)} required />
        </label>
        <button className="primary" disabled={busy}>{busy ? 'Signing in…' : 'Sign in'}</button>
        <div className="demo-logins">
          <span className="muted">Demo accounts (password <code>Demo1234!</code>):</span>
          {DEMO.map((d) => (
            <button type="button" key={d.email} className="secondary small"
              onClick={() => { setEmail(d.email); setPassword('Demo1234!'); }}>
              {d.label}: {d.email}
            </button>
          ))}
        </div>
      </form>
    </div>
  );
}

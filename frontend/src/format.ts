import type { SlaView } from './types';

export function label(value: string): string {
  return value
    .toLowerCase()
    .split('_')
    .map((w, i) => (i === 0 ? w.charAt(0).toUpperCase() + w.slice(1) : w))
    .join(' ')
    .replace(/^How to$/, 'How-to');
}

const dateTime = new Intl.DateTimeFormat(undefined, {
  day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit',
});
const dateOnly = new Intl.DateTimeFormat(undefined, { day: 'numeric', month: 'short' });

export function formatDateTime(iso: string | null): string {
  return iso ? dateTime.format(new Date(iso)) : '—';
}

export function formatDate(iso: string): string {
  return dateOnly.format(new Date(iso));
}

export function formatDuration(totalSeconds: number): string {
  const s = Math.abs(totalSeconds);
  const days = Math.floor(s / 86400);
  const hours = Math.floor((s % 86400) / 3600);
  const minutes = Math.floor((s % 3600) / 60);
  if (days > 0) return `${days}d ${hours}h`;
  if (hours > 0) return `${hours}h ${minutes}m`;
  return `${minutes}m`;
}

export function relative(iso: string): string {
  const seconds = Math.round((Date.now() - new Date(iso).getTime()) / 1000);
  if (seconds < 60) return 'just now';
  return `${formatDuration(seconds)} ago`;
}

/** One line describing where a ticket stands against its response target. */
export function slaText(sla: SlaView): string {
  const left = formatDuration(sla.remainingSeconds);
  switch (sla.state) {
    case 'RUNNING':
      return sla.breached ? `Overdue by ${left}` : `${left} left`;
    case 'PAUSED':
      return sla.breached ? `Paused, overdue by ${left}` : `Paused, ${left} left`;
    case 'STOPPED':
      return sla.breached ? 'Target missed' : 'Target met';
  }
}

export function slaTone(sla: SlaView): 'danger' | 'warning' | 'muted' | 'ok' {
  if (sla.state === 'RUNNING' && sla.breached) return 'danger';
  if (sla.atRisk) return 'warning';
  if (sla.state !== 'RUNNING') return 'muted';
  return 'ok';
}

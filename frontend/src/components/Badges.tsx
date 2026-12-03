import { label, slaText, slaTone } from '../format';
import type { Priority, SlaView, TicketStatus } from '../types';

export function StatusBadge({ status }: { status: TicketStatus }) {
  return <span className={`badge status-${status.toLowerCase()}`}>{label(status)}</span>;
}

export function PriorityBadge({ priority }: { priority: Priority }) {
  return <span className={`badge priority-${priority.toLowerCase()}`}>{label(priority)}</span>;
}

export function SlaBadge({ sla }: { sla: SlaView }) {
  const tone = slaTone(sla);
  return (
    <span className={`sla sla-${tone}`} title={`Target: ${sla.targetMinutes} min · cycle ${sla.cycle}`}>
      {tone === 'danger' && '● '}
      {slaText(sla)}
    </span>
  );
}

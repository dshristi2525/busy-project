// Mirrors the backend DTOs in TicketDtos.java. Kept by hand: small enough not to need codegen.

export type Role = 'SUPERVISOR' | 'AGENT';
export type TicketStatus = 'NEW' | 'OPEN' | 'PENDING' | 'RESOLVED' | 'CLOSED';
export type Priority = 'LOW' | 'MEDIUM' | 'HIGH' | 'URGENT';
export type Category = 'BUG' | 'BILLING' | 'HOW_TO' | 'FEATURE_REQUEST' | 'ACCOUNT' | 'OTHER';
export type AuthorKind = 'AGENT' | 'CUSTOMER';
export type ClockState = 'RUNNING' | 'PAUSED' | 'STOPPED';

export const STATUSES: TicketStatus[] = ['NEW', 'OPEN', 'PENDING', 'RESOLVED', 'CLOSED'];
export const PRIORITIES: Priority[] = ['LOW', 'MEDIUM', 'HIGH', 'URGENT'];
export const CATEGORIES: Category[] = ['BUG', 'BILLING', 'HOW_TO', 'FEATURE_REQUEST', 'ACCOUNT', 'OTHER'];

export interface UserSummary {
  id: number;
  email: string;
  fullName: string;
  role: Role;
}

export interface SlaView {
  state: ClockState;
  targetMinutes: number;
  dueAt: string | null;
  remainingSeconds: number;
  breached: boolean;
  atRisk: boolean;
  cycle: number;
}

export interface TicketListItem {
  id: number;
  subject: string;
  status: TicketStatus;
  priority: Priority;
  category: Category;
  requesterName: string;
  requesterEmail: string;
  assignee: UserSummary | null;
  createdAt: string;
  updatedAt: string;
  archived: boolean;
  sla: SlaView;
}

export interface Page<T> {
  items: T[];
  total: number;
  page: number;
  size: number;
  totalPages: number;
}

export interface ReplyView {
  id: number;
  body: string;
  internal: boolean;
  authorKind: AuthorKind;
  recordedBy: UserSummary;
  createdAt: string;
}

export interface TransitionOption {
  status: TicketStatus;
  allowed: boolean;
  reason: string | null;
}

export interface TicketDetail {
  id: number;
  subject: string;
  description: string;
  requesterName: string;
  requesterEmail: string;
  status: TicketStatus;
  priority: Priority;
  category: Category;
  assignee: UserSummary | null;
  createdBy: UserSummary;
  collaborators: UserSummary[];
  createdAt: string;
  updatedAt: string;
  resolvedAt: string | null;
  closedAt: string | null;
  archivedAt: string | null;
  sla: SlaView;
  alertActive: boolean;
  alertAcknowledged: boolean;
  replies: ReplyView[];
  transitions: TransitionOption[];
  actions: {
    canEdit: boolean;
    canReply: boolean;
    canAssign: boolean;
    canClaim: boolean;
    canManageCollaborators: boolean;
    canArchive: boolean;
    canAcknowledgeAlert: boolean;
  };
  version: number;
}

export type EventType =
  | 'CREATED' | 'STATUS_CHANGED' | 'REASSIGNED' | 'REPLY_ADDED' | 'EDITED'
  | 'COLLABORATOR_ADDED' | 'COLLABORATOR_REMOVED' | 'ARCHIVED' | 'RESTORED' | 'SLA_ACKNOWLEDGED';

export interface TimelineEntry {
  id: number;
  type: EventType;
  actor: UserSummary;
  oldValue: string | null;
  newValue: string | null;
  replyId: number | null;
  replyInternal: boolean | null;
  createdAt: string;
}

export interface BulkResult {
  requested: number;
  succeeded: number;
  refused: number;
  results: { ticketId: number; success: boolean; message: string }[];
}

export interface AlertItem {
  ticket: TicketListItem;
  canAcknowledge: boolean;
}

export interface Dashboard {
  headline: {
    open: number;
    pending: number;
    resolvedThisWeek: number;
    breaching: number;
    atRisk: number;
    unassigned: number;
  };
  byStatus: Record<TicketStatus, number>;
  byAgent: { userId: number; name: string; open: number; pending: number; resolved: number; breaching: number }[];
  resolvedPerWeek: { weekStart: string; resolved: number }[];
  generatedAt: string;
}

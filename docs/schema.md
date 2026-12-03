# Schema

Source of truth: [`backend/src/main/resources/db/migration/V1__initial_schema.sql`](../backend/src/main/resources/db/migration/V1__initial_schema.sql)
(Flyway). Hibernate runs with `ddl-auto: validate`, so the entities must match the migration, and
Hibernate never changes the schema itself.

## Tables

### `users`
| Column | Type | Notes |
|---|---|---|
| id | bigserial PK | |
| email | varchar(254) | unique on `lower(email)` |
| password_hash | varchar(100) | BCrypt |
| full_name | varchar(120) | |
| role | varchar(20) | CHECK in (`SUPERVISOR`, `AGENT`) |
| active | boolean | inactive users cannot log in or use an existing token |
| created_at | timestamptz | |

### `tickets`
| Column | Type | Notes |
|---|---|---|
| id | bigserial PK | |
| subject | varchar(200) | |
| description | text | |
| requester_name / requester_email | varchar | the customer (not a user account) |
| priority | varchar(10) | CHECK in LOW/MEDIUM/HIGH/URGENT |
| category | varchar(20) | CHECK in BUG/BILLING/HOW_TO/FEATURE_REQUEST/ACCOUNT/OTHER |
| status | varchar(10) | CHECK in NEW/OPEN/PENDING/RESOLVED/CLOSED |
| assignee_id | bigint FK → users, nullable | the **primary** assignee; NULL = unassigned |
| created_by_id | bigint FK → users | |
| created_at, updated_at | timestamptz | `updated_at` drives "sort by last update" |
| resolved_at, closed_at | timestamptz, nullable | `closed_at` anchors the reopen window |
| archived_at | timestamptz, nullable | NULL = active; archived rows are excluded from default views |
| sla_cycle | int | +1 every time a Resolved/Closed ticket is reopened |
| sla_target_minutes | int | from priority (config); changes when priority changes |
| sla_elapsed_seconds | bigint | time already spent "waiting on us" in this cycle, excluding the current running stretch |
| sla_running_since | timestamptz, nullable | set while the clock runs (status NEW or OPEN) |
| sla_due_at | timestamptz, nullable | **denormalised**: `running_since + (target − elapsed)`; NULL while paused |
| version | bigint | optimistic locking (`@Version`) |

### `ticket_collaborators` (join table)
`ticket_id` FK, `user_id` FK, `added_by_id` FK, `added_at` timestamptz. PK `(ticket_id, user_id)`.

### `replies` (append-only)
`id`, `ticket_id` FK, `author_id` FK (the signed-in user who recorded it), `author_kind` (`AGENT` |
`CUSTOMER`), `internal` boolean, `body` text (CHECK not blank), `created_at`.
CHECK: a customer reply cannot be internal.

### `ticket_events` (append-only timeline)
`id`, `ticket_id` FK, `actor_id` FK, `type` (CHECK: CREATED, STATUS_CHANGED, REASSIGNED, REPLY_ADDED,
EDITED, COLLABORATOR_ADDED/REMOVED, ARCHIVED, RESTORED, SLA_ACKNOWLEDGED), `old_value`, `new_value`
(varchar 500), `reply_id` FK nullable, `created_at`.

### `sla_acknowledgements`
PK `(ticket_id, sla_cycle)`, `acknowledged_by_id` FK, `acknowledged_at`.

## Relationships

**One-to-many**
- user → tickets as primary assignee (`tickets.assignee_id`): one primary assignee per ticket, by construction
- user → tickets created; ticket → replies; ticket → events; reply → (at most one) REPLY_ADDED event
- ticket → acknowledgements (at most one per SLA cycle, enforced by the PK)

**Many-to-many**
- tickets ⇄ users as **collaborators**, through `ticket_collaborators`. An agent can collaborate on any
  number of tickets, and a ticket can have any number of collaborators.

"My tickets" is `assignee_id = me OR EXISTS (collaborator row for me)`. Both sides are indexed
(`ix_tickets_assignee`, and `ix_collaborators_user` plus the PK).

## Where each constraint lives, and why

**In the database**: facts that must hold whatever code touches the data:
- Enum-like columns via CHECK constraints (text + CHECK rather than native enums: adding a value is a
  constraint swap, not `ALTER TYPE`).
- Unique email (case-insensitive), FKs everywhere, one ack per ticket per cycle (PK).
- SLA clock consistency: `running_since` and `due_at` are both set or both NULL, and the clock may only
  run while status is NEW or OPEN. A bug that left a Pending ticket ticking would fail at commit.
- `CLOSED ⇒ closed_at IS NOT NULL`, since the reopen window depends on it.
- **History is append-only**: `BEFORE UPDATE OR DELETE` row triggers and `BEFORE TRUNCATE` statement
  triggers on `replies` and `ticket_events` raise an error. This is the guarantee behind goal 9: even a
  supervisor with a SQL console using the app's DB role cannot rewrite history. FKs from history to
  tickets also mean a ticket with history cannot be deleted at all, which is why archive is the only way out.

**In application code**: rules that depend on who is asking or on time:
- The state machine and its explanations (`TicketLifecycle`). The allowed edges could be a lookup
  table plus a trigger, but the refusal messages ("closed on 3 Mar; window ended 10 Mar") need context
  that is natural in Java and awkward in PL/pgSQL. They also apply *per ticket* inside bulk actions.
- Permissions (`TicketPermissions`): these depend on the authenticated user, which the DB does not know.
- The reopen window and SLA targets come from configuration (`application.yml`), so changing them needs no migration.

## Deliberate denormalisation

1. **`tickets.sla_due_at`.** It can be derived from `running_since`, `target` and `elapsed`, but storing it
   makes "breaching or at risk" a single indexed range predicate (`sla_due_at <= now + 30min`, partial
   index on non-null, non-archived rows), used by alerts, the dashboard and the queue's alert filter.
   It is kept correct by the only three places that touch the clock (`startClock`, `pauseClock`,
   `changeSlaTarget`), plus the DB CHECK above.
2. **`tickets.status` alongside the event log.** The current status could be derived as "last
   STATUS_CHANGED event", but every queue query filters on it.
3. **Display snapshots in `ticket_events.old_value/new_value`.** A reassignment stores names ("Maya Chen"),
   not ids, so the timeline reads correctly even if a user is renamed. The trade-off is that you cannot
   join from an event back to the user.
4. **`resolved_at` / `closed_at` on tickets**, duplicated from the events, for the reopen-window check and display.

## What breaks first at 100x the data

At current size (~100 tickets) everything is instant. At ~10k–1M tickets:

1. **Text search** goes first: `lower(subject) LIKE '%term%' OR lower(description) LIKE …` cannot use a
   B-tree index, so every search is a sequential scan of descriptions. Fix: a `pg_trgm` GIN index on
   both columns (keeps substring semantics), or a `tsvector` column with a GIN index plus `websearch_to_tsquery`
   (changes semantics to word matching).
2. **`COUNT(*)` for pagination totals** on broad filters means scanning every matching row on every page
   load. Fix: keep the count but cache it briefly, or show "10,000+" past a cap.
3. **Dashboard aggregates** scan all non-archived tickets and the RESOLVED events for 8 weeks, on every load.
   Fix: a materialised daily rollup or a cache with a TTL of about a minute.
4. **CSV export** loads up to 10,000 entities into memory at once. Fix: stream rows from a `ResultSet`
   (or `Stream<Ticket>` with a fetch size) straight to the response.
5. `ticket_events` grows fastest, but it is only ever read by `ticket_id` (indexed), so it holds up well.
   The partial index for RESOLVED events keeps the weekly chart cheap.

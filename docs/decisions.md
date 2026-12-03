# Decisions

## Decision 1: Store the SLA clock as "elapsed + running since", with a denormalised due time

- **Chose:** Four columns on `tickets`: `sla_elapsed_seconds`, `sla_running_since`, `sla_due_at` (NULL
  when paused) and `sla_cycle`. The clock runs only in NEW/OPEN. Pending and Resolved pause it by adding the
  running time to `elapsed`. Reopening from Resolved/Closed starts a new cycle with `elapsed = 0`.
- **Rejected:** (a) Recomputing the clock from the event log on every read, by summing NEW/OPEN intervals.
  It is correct by construction, but "which tickets are breaching?" would need a window function over all
  events for all tickets on every alert-badge poll. (b) A single `due_at` that gets pushed forward on resume.
  That loses how much time was spent, which is needed when priority changes mid-flight.
- **Why:** Alerts, the dashboard and the badge all ask "is `due_at <= now + window`?", which is now an indexed
  range query. Keeping `elapsed` separately makes pause/resume and priority changes exact
  (`due = running_since + target − elapsed`). A DB CHECK guarantees a Pending ticket cannot have a running clock.

## Decision 2: Alerts are computed, and acknowledgements are scoped to an SLA cycle

- **Chose:** No `alerts` table. A ticket is alerting while its clock is running, `due_at` is within 30 min
  or past, and there is no row in `sla_acknowledgements` for `(ticket_id, current sla_cycle)`.
- **Rejected:** A scheduled job that inserts alert rows when tickets cross the threshold, with a
  `dismissed` flag. It needs a scheduler (free hosts sleep, so it would miss windows), creates duplicates if
  it runs twice, and "when may a dismissed alert reappear?" becomes state to keep in sync.
- **Why:** The brief's rule, "acknowledged alerts stay gone unless the ticket is reopened and breaches again",
  falls straight out of the model. Reopening increments `sla_cycle`, so the old ack no longer matches, and the
  alert returns only once the new cycle's `due_at` is reached. The cost is that an at-risk ack also silences
  the later breach *in the same cycle*. I accepted that as what "acknowledge" means. Pending → Open (a
  customer reply) is deliberately *not* a new cycle, so an acknowledged ticket stays quiet.

## Decision 3: Agents see unassigned tickets and can claim them; only supervisors reassign

- **Chose:** Agents can view (and act on) tickets where they are the assignee or a collaborator, and can also
  *see* unassigned tickets and **claim** one for themselves. Every other assignment change, including
  unassigning and moving a ticket away from yourself, is supervisor-only. Closing is also supervisor-only.
- **Rejected:** (a) Agents see only their own tickets. Then nobody but a supervisor could pick up new work,
  which recreates the bottleneck the scenario complains about ("whoever notices first replies"). (b) Agents
  see the whole queue read-only. That is simpler, but it contradicts "supervisors … see the entire queue" as
  a distinguishing permission.
- **Why:** The brief says agents "pick up tickets" but cannot reassign away from themselves. Claiming
  unassigned work is the narrowest rule that allows the first without loosening the second. It is enforced
  in `TicketPermissions` and in the queue query itself (an agent's `total` never counts invisible tickets),
  and there are HTTP-level tests for it.

## Decision 4: Bulk actions run each ticket in its own transaction through the normal service method

- **Chose:** `BulkTicketService` is *not* transactional. It loops over the ids and calls the same
  `TicketService.assign` / `changeStatus` used by single-ticket actions. Each call commits or fails on its
  own, and every `ApiException` message becomes that ticket's `refused` reason.
- **Rejected:** One transaction for the batch with up-front validation. Any unexpected failure would roll back
  everything, and validation would duplicate the rules.
- **Why:** The brief asks for per-ticket outcomes, not all-or-nothing. Reusing the single-ticket path means
  bulk can never bypass a permission or lifecycle rule, and the refusal text is identical to what the
  ticket page shows. The trade-off is N transactions for N tickets, which is fine for the 200-ticket cap.

## Decision 5: Append-only history enforced by database triggers, not only by the API

- **Chose:** `replies` and `ticket_events` have `BEFORE UPDATE OR DELETE` and `BEFORE TRUNCATE` triggers that
  raise errors. The entities are also `@Immutable`, and there are no update/delete endpoints.
- **Rejected:** Relying only on "there's no endpoint for it" in the API.
- **Why:** The brief says history cannot be rewritten "including by supervisors". A supervisor is exactly the
  person who might get DB access or a future admin endpoint. A trigger makes the rule independent of the
  code. The cost appeared immediately: tests cannot `TRUNCATE` between runs, so the test base class
  drops and re-migrates the schema with Flyway instead. That costs about 100ms per test and is worth it.
  (A table owner can still disable triggers. Full protection would need a separate, non-owner DB role for
  the app. That is noted, not built.)

## Decision 6: Real Postgres everywhere (embedded binary), not H2 for tests and dev

- **Chose:** `io.zonky.test:embedded-postgres` starts a real Postgres binary for the tests and for
  `LocalDevApplication`. It is test-scoped only, so it is not in the production jar.
- **Rejected:** H2 in Postgres mode (it doesn't support PL/pgSQL triggers, `count(*) filter`, or
  `date_trunc` semantics). Testcontainers was also rejected because it needs Docker, which this machine doesn't have.
- **Why:** The most important guarantees (triggers, CHECKs, the dashboard SQL) live in Postgres. Testing them
  against anything else would test the wrong thing.

## Decision 7: Return fresh state after every write, instead of mapping the entity the write produced

- **Chose:** Controllers call the write (`TicketService.*`, which commits) and then build the response with
  `TicketQueryService.detail(id, user)` in a new read-only transaction.
- **Rejected / reversed:** My first version had `TicketQueryService.detail(Ticket, User)` taking the
  entity returned by the write.
- **Later reversed:** While writing the controller I realised the returned `Ticket` is detached once
  `TicketService`'s transaction commits (`open-in-view` is off on purpose). Building the view reads lazy
  associations such as `createdBy`, which would throw `LazyInitializationException`. The detached entity also
  has the pre-commit `@Version`. Re-reading by id costs one extra query per write. In exchange the response
  always reflects committed state, including the new version used for optimistic locking. So I made the
  entity-taking overload private and switched every write endpoint to re-read.

## Decision 8: Lifecycle edges

- **Chose:** NEW→OPEN; OPEN→PENDING|RESOLVED; PENDING→OPEN|RESOLVED; RESOLVED→OPEN|CLOSED; CLOSED→OPEN
  (within 7 days). Only Resolved tickets can be closed.
- **Rejected:** Allowing Open→Closed ("close directly"), or NEW→anything.
- **Why:** The brief draws a line New → Open → Pending → Resolved → Closed. I allowed Pending to be skipped,
  because not every ticket waits on the customer, but did not allow Resolved to be skipped. Closing is a
  supervisor's sign-off on a resolution, and requiring Resolved first is what makes bulk-close produce
  meaningful per-ticket refusals ("this ticket is Open. Resolve it first.").

# Architecture

## Moving pieces

```
 Browser (React SPA)  ──HTTPS, JSON + Bearer JWT──▶  Spring Boot app  ──JDBC (Hikari)──▶  PostgreSQL
   - Vite build, React Router                          - REST controllers (/api/**)          - Flyway-managed schema
   - filter state in the URL                           - services: rules + transactions      - CHECK constraints
   - polls /api/alerts/count every 60s                 - serves the built SPA for non-/api   - append-only triggers
```

There are three pieces, and only two of them run as processes:

1. **React SPA** (`frontend/`): plain React 18 + React Router + Recharts. It holds no business rules.
   It renders what the API returns, including a per-ticket list of which status moves are allowed and
   which actions the current user may take, and shows the server's refusal messages verbatim.
2. **Spring Boot API** (`backend/`): Java 21, Spring Boot 3.3, Spring Security (JWT resource server),
   Spring Data JPA/Hibernate for writes and simple reads, the JPA Criteria API for the queue search, and
   plain SQL through `NamedParameterJdbcTemplate` for dashboard aggregates.
3. **PostgreSQL**: the source of truth. Some rules are enforced here as well (see `schema.md`).

### Backend layout (by feature)

| Package | Responsibility |
|---|---|
| `user` | `User` entity, login (`AuthController` issues an HS256 JWT), `CurrentUser` (resolves the user from the token on each request, re-reading role and active flag from the DB) |
| `ticket` | Entities (`Ticket`, `Reply`, `TicketEvent`, `TicketCollaborator`, `SlaAcknowledgement`), and the core rule classes: **`TicketLifecycle`** (state machine + refusal messages), **`TicketPermissions`** (who may do what), **`SlaCalculator`** (clock → view). `TicketService` (all writes), `TicketQueryService` (views), `TicketSearch` (server-side queue query), `BulkTicketService`, `TicketController` |
| `alert` | `AlertService`: alerts are computed by query, not stored |
| `dashboard` | `DashboardService`: GROUP BY queries |
| `seed` | `DemoDataSeeder`: replays ~8 weeks of history through `TicketService` |
| `common`, `config` | `AppClock`, error handling, security, SPA fallback, typed config |

## Where each piece runs

| Piece | Local development | Production (free tier) |
|---|---|---|
| React | Vite dev server on :5173, proxying `/api` to :8080 | Built at image build time and copied into the jar's `classpath:/static` |
| Spring Boot | `./mvnw spring-boot:test-run` on :8080 | One Docker web service on Render (see `Dockerfile`, `render.yaml`) |
| Postgres | Embedded Postgres binary started by `LocalDevApplication` (port 54329, data in `backend/target/dev-pg`) | Managed Postgres (Supabase free tier, via its session pooler) |

Because the SPA and the API are served from the **same origin** in production, there is no CORS setup to get
wrong and no cross-site cookies. CORS config still exists (`APP_CORS_ORIGINS`) in case the frontend is ever hosted separately.

Tests use the same embedded Postgres binary, so the triggers, CHECK constraints and Postgres-specific SQL
(`count(*) filter (...)`, `date_trunc`) are exercised by the tests. Docker is not needed.

## Request path: an agent moves a ticket to Pending

1. The agent clicks **Wait on customer (Pending)** on `/tickets/42`. `TicketPage` calls
   `api.post('/api/tickets/42/status', {status: 'PENDING'})`, and `api.ts` adds `Authorization: Bearer <jwt>`.
2. **Spring Security** `BearerTokenAuthenticationFilter` validates the HS256 signature and expiry. An invalid
   token returns 401, and the SPA logs out.
3. **`TicketController.changeStatus`** calls `CurrentUser.require()`, which loads the user by the token's `sub`
   and rejects inactive accounts. It then calls `TicketService.changeStatus(42, PENDING, user)`.
4. **`TicketService`** (one `@Transactional` method):
   - `tickets.findDetailed(42)` loads the ticket with its assignee and collaborators in one query.
   - `TicketPermissions.requireWork` checks that the user is a supervisor, the assignee or a collaborator.
     Otherwise it returns **403** with a sentence explaining why.
   - `TicketLifecycle.require` checks the move: not archived, an allowed edge (`OPEN → PENDING`),
     supervisor-only for Closed, and the reopen window. A refusal is **409** with a reason, e.g.
     *"Only open tickets can be put on Pending… Allowed next: Open, Resolved."*
   - The side effects: `ticket.pauseClock(now)` adds the running time to `sla_elapsed_seconds` and nulls
     `sla_running_since` / `sla_due_at`. Then `status = PENDING` and `updated_at = now`.
   - A `ticket_events` row `STATUS_CHANGED OPEN→PENDING` is written by the user.
   - The commit happens. `@Version` makes a concurrent edit fail with 409 instead of overwriting it.
5. The controller then calls `TicketQueryService.detail(42, user)` in a fresh read-only transaction and
   returns the updated ticket: SLA view, allowed next moves, and action flags for this user.
6. The SPA swaps in the new ticket, bumps the timeline, and fires `alerts-changed` so the nav badge re-counts.
   That ticket no longer counts as alerting, because its `sla_due_at` is now NULL.

## What I decided not to build, and why

- **Inbound/outbound email.** That is the real channel in the scenario, but it means mail infrastructure,
  parsing and threading. Instead, *customer replies are logged into the ticket by an agent* (reply type
  "Log customer reply"). That still drives the lifecycle exactly as an email would: Pending → Open, and
  reopening Resolved/Closed. Replacing it later is one new caller of `TicketService.addReply`.
- **A customer-facing portal or customer accounts.** Requesters are a name and email on the ticket. The
  brief's roles are supervisor and agent.
- **User management UI.** Users are seeded. Accounts and roles are not what the brief is testing.
- **Business-hours SLA clocks.** The clock counts wall-clock time while the ticket is New/Open. Business
  hours need a calendar and holidays, and the pause/resume model already captures the important part
  (not counting customer wait time).
- **Real-time push (WebSocket/SSE).** The alert badge polls a cheap COUNT once a minute, and pages refetch
  after every action. That is enough for a team-sized queue.
- **Refresh tokens and server-side session revocation.** Tokens last 12h. Role and active flag are re-read
  from the DB on every request, so deactivating a user takes effect immediately even without revocation.
- **Stretch goals.** None were attempted. I spent the time on tests for the ten required goals instead.

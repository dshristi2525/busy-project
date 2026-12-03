# Submission

## Links

- **GitHub repository:** https://github.com/dshristi2525/busy-project
- **Live application:** https://busy-project.onrender.com

## Notes for the reviewer

- The app runs on Render's free tier, which **sleeps when idle. The first request can take about a minute**
  while the container wakes. After that it is fast.
- Everything is one service: Spring Boot serves the API (`/api/**`) and the built React app.
- The database is seeded on first start with ~8 weeks of realistic history (about 95 tickets, with breaches,
  paused clocks and reopened tickets). The data is replayed through the real service layer, so it follows the same rules as live data.
- Things worth trying:
  - As an **agent**, open someone else's ticket, or reassign your own ticket away. The server refuses
    with a reason.
  - On any ticket, use **"Move to any status…"** to attempt an illegal move and read the server's explanation.
  - As a **supervisor**, select several tickets in the queue and **Close** them. Each ticket reports success
    or its own refusal reason.
  - **Log customer reply** on a Pending ticket. It returns to Open and the response clock resumes.
- How to run locally: see [`RUNNING.md`](RUNNING.md). No database install is needed.

## Demo credentials

All demo accounts use the password **`Demo1234!`**

| Role | Email | Password |
|------|-------|----------|
| Supervisor | supervisor@demo.test | Demo1234! |
| Supervisor | lead@demo.test | Demo1234! |
| Agent | maya@demo.test | Demo1234! |
| Agent | leo@demo.test | Demo1234! |
| Agent | priya@demo.test | Demo1234! |
| Agent | tom@demo.test | Demo1234! |

## Stack

| Layer | What you used | Why |
|-------|---------------|-----|
| Frontend | React 18 + TypeScript, Vite, React Router, Recharts | Small, familiar SPA stack. The UI holds no business rules and only renders server decisions |
| Backend | Java 21, Spring Boot 3.3 (Web, Security with JWT resource server, Data JPA, Validation), Flyway | Spring Security and JPA cover auth and transactions. Rules live in plain classes (`TicketLifecycle`, `TicketPermissions`) |
| Database | PostgreSQL (embedded Postgres binary for tests and local dev) | Triggers and CHECK constraints enforce append-only history and SLA clock invariants. Tests run on real Postgres |
| Hosting | Render free web service (Docker), Render free PostgreSQL | One container serves API + SPA (same origin, no CORS). Free tiers only |

## Goal checklist

| # | Goal | Status | Notes |
|---|------|--------|-------|
| 1 | Accounts and roles | Done | Email/password, BCrypt, JWT. Supervisor and Agent. All checks are server-side in `TicketPermissions`, with HTTP-level tests. Agents can also *claim* unassigned tickets (Decision 3) |
| 2 | Tickets | Done | Create/edit subject, description, requester, priority, category. Archive/restore removes tickets from all default views and keeps history |
| 3 | Replies | Done | Body, author, timestamp, internal/customer-visible flag. Ordered thread. Customer replies are logged by agents (no email integration) |
| 4 | Lifecycle | Done | Enforced state machine with explanatory 409s. Pending pauses the clock, and a customer reply resumes it. Closed reopens only within 7 days. Targets per priority: 1h / 4h / 8h / 24h |
| 5 | Collaborators | Done | Many-to-many. Collaborators can reply and update. "My tickets" lists assigned + collaborating |
| 6 | Finding tickets | Done | Text search over subject + description, filters (status, priority, category, assignee), sorting (created, priority, updated) and pagination with total, all in one SQL query |
| 7 | Bulk actions + CSV | Done | Bulk reassign and close, each ticket in its own transaction, with success or refusal reason per ticket. CSV export uses the current filters (formula-injection safe) |
| 8 | Dashboard | Done | Open, pending, resolved this week, breaching (plus at-risk and unassigned). By status, by agent, and resolved per week for 8 weeks |
| 9 | Immutable history | Done | Timeline of status changes, reassignments, replies and more. No edit/delete API, and DB triggers reject UPDATE/DELETE/TRUNCATE for everyone |
| 10 | SLA alerts | Done | Breached or within 30 min. Nav badge count (polled each minute). The assignee or a supervisor acknowledges. The alert returns after reopen + new breach (ack scoped to SLA cycle) |

## How much time did you actually spend?

About **12.5 hours** total (broken down in [`docs/plan.md`](docs/plan.md)): ~1h on portable JDK 21/Maven tooling, ~4h on database schema, domain rules, and PostgreSQL integration tests, ~1.5h on the historical `DemoDataSeeder`, ~2.5h on the React frontend, ~1h on Render Docker + PostgreSQL deployment, and ~2.5h on documentation and verification.

## What would you do next, with another 12 hours?

- Real email intake and outbound replies (the `addReply(CUSTOMER)` path is already the hook).
- Add a `pg_trgm` GIN index for ticket search, stream CSV exports instead of loading up to 10k rows in memory, and cache dashboard aggregates briefly (see [`docs/schema.md`](docs/schema.md), 100x section).
- Run the application with a non-owner database role so the append-only triggers on `replies` and `ticket_events` cannot be disabled by the app's own credentials.
- Add frontend component/E2E tests for the queue and ticket pages, and code-split Recharts out of the initial bundle.
- Stretch: automatic routing by category, and canned responses.

## What are you least happy with in this codebase, and why?

- **Wall-clock SLA instead of business hours:** A 4h target counts nights and weekends because there is no business-hours calendar.
- **At-risk acknowledgement silences the later breach in the same cycle:** Because acknowledgements are keyed only by `(ticket_id, sla_cycle)`, acknowledging a ticket 20 minutes before breach also clears the alert once it actually breaches unless reopened.
- **Substring search (`LIKE '%term%'`) won't scale:** It works cleanly at ~100 tickets, but without a `pg_trgm` index or `tsvector` it becomes a sequential scan at 10k–1M rows.
- **`TicketPage.tsx` size and bundle weight:** `TicketPage.tsx` bundles several sub-panels (details, SLA, collaborators, replies, timeline) in one file, and Recharts is not yet code-split.
- **JWT stored in `localStorage`:** Moving the token into an `HttpOnly`, `SameSite=Lax` cookie would protect against XSS token theft (easy to change now that SPA and API share the same origin in production).

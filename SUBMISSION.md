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

<!-- Fill in honestly. -->

## What would you do next, with another 12 hours?

<!-- Suggested starting points; rewrite in your own words and priorities. -->
- Real email intake and outbound replies (the `addReply(CUSTOMER)` path is already the hook).
- A trigram index for search, streamed CSV export, and cached dashboard aggregates (see `schema.md`, 100x section).
- Run the app with a non-owner DB role so the append-only triggers can't be disabled by the app's credentials.
- Frontend tests for the queue and ticket page. Code-split the chart library.
- Stretch: automatic routing by category, and canned responses.

## What are you least happy with in this codebase, and why?

<!-- Write this in your own words. Candidates to consider: -->
<!-- - Wall-clock SLA (no business hours): "4h target" counts nights and weekends. -->
<!-- - Acknowledging an at-risk alert also silences the later breach in the same cycle. -->
<!-- - Text search is LIKE '%term%' and will not scale (see schema.md). -->
<!-- - TicketPage.tsx is large; its panels could be split into separate files. -->
<!-- - JWT in localStorage is readable by any XSS; an httpOnly cookie would be safer. -->

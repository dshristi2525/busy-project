# Plan

## How the work was broken into 12 parts

| Part | Goal | Scope |
|---|---|---|
| 1 | Brief, Git setup, Maven/Spring Boot scaffold | `.gitignore`, `.gitattributes`, `README.md`, `pom.xml`, wrapper, `application.yml`, `TicketingApplication` |
| 2 | Database schema (Flyway) & shared utilities | `V1__initial_schema.sql`, `common/*`, `AppProperties` |
| 3 | User accounts, roles, and JWT security | `user/*`, `SecurityConfig` |
| 4 | Ticket domain entities, enums, repositories | `Ticket`, `Reply`, `TicketEvent`, `TicketCollaborator`, `SlaAcknowledgement`, enums, repositories |
| 5 | Business rules: lifecycle, permissions, SLA | `TicketLifecycle`, `TicketPermissions`, `SlaCalculator`, `TicketDtos` |
| 6 | Ticket services, search, bulk, CSV, API | `TicketService`, `TicketQueryService`, `TicketSearch`, `BulkTicketService`, `CsvWriter`, `TicketController` |
| 7 | SLA alerts, dashboard, and demo seeder | `alert/*`, `dashboard/*`, `DemoDataSeeder` |
| 8 | Postgres integration tests & local runner | `backend/src/test/java/...` (`IntegrationTest`, `ApiPermissionsTest`, `LifecycleAndSlaTest`, `QueueFeaturesTest`, `CsvWriterTest`, `LocalDevApplication`) |
| 9 | Frontend foundation & shared components | `frontend/package.json`, config, `api.ts`, `auth.tsx`, `types.ts`, `styles.css`, `components/*` |
| 10 | Frontend pages | `LoginPage`, `QueuePage`, `TicketPage`, `NewTicketPage`, `DashboardPage`, `AlertsPage` |
| 11 | Deployment packaging & SPA fallback | `Dockerfile`, `.dockerignore`, `render.yaml`, `RUNNING.md`, `SpaWebConfig` |
| 12 | Architecture, schema, decisions, plan & submission | `docs/*`, `SUBMISSION.md` |

## Build order, and why

1. **Schema first.** Most of the ten goals are really data-model questions: how a pausable clock is stored,
   what "acknowledged until reopened" means as data, and how history becomes immutable. Getting
   `V1__initial_schema.sql` right made the rest mechanical. The schema was written before any Java.
2. **Rules before endpoints.** `TicketLifecycle` and `TicketPermissions` were written before
   `TicketService`, so every write path goes through them. Bulk actions then came almost for free (Decision 4).
3. **Tests before UI.** The risky goals (4, 9, 10) are about time and refusal, which are tedious to check by
   clicking. `AppClock` lets tests move time forward (pause for 3 days, breach, reopen, breach again). 26 of 27
   tests passed on the first run. The one failure was an assertion problem, not a bug (see `ai-prompts.md`).
4. **Seeder before UI**, so the UI was built against realistic data (breaches, paused clocks, reopened
   tickets, 8 weeks of resolutions) rather than an empty list.
5. **UI last.** It is a thin layer that renders what the server decides: allowed transitions, action flags,
   refusal messages.

## Estimate vs actual

| Area | Estimated | Actual |
|---|---|---|
| Stack choice and tooling | 0.5h | _fill in_ |
| Schema and domain rules | 3h | _fill in_ |
| Tests | 1.5h | _fill in_ |
| Seeder | 1h | _fill in_ |
| Frontend | 3h | _fill in_ |
| Deploy | 1h | _fill in_ |
| Docs | 1.5h | _fill in_ |
| Studying and verifying the code before submission | 1h | _fill in_ |

Where it went over or under plan:
- The machine had only Java 8, so a portable JDK 21 had to be set up first.
- The seeder took more thought than expected. Inserting rows directly would have broken the clock
  invariants, so it replays history through the real service with a pinned clock.

## What was cut

- All stretch goals.
- Email in/out (customer replies are logged by agents). See `architecture.md`.
- User management UI, password reset, refresh tokens.
- Business-hours SLA calendars.
- Frontend unit tests. UI behaviour was verified with a scripted headless-browser walkthrough
  (login as both roles, filter, bulk close, illegal status move, reply + Pending, timeline, alerts, mobile
  width) instead of a committed test suite.
- Code-splitting the frontend bundle (Recharts pushes it to ~570 kB before gzip).

# AI prompts

This project was built with an AI coding assistant in the IDE.
Below are the prompts in order, what came back, and what had to be corrected. The corrections are
the useful part.

## 1. Kick-off: understand the brief

### Prompt
> "You have been assigned a project. Please go through the README.md carefully before starting, as it
> contains the complete project brief and guidelines." (plus the list of what the assignment includes)

### What I got
A summary of the 10 goals and the grading criteria. Before writing code, it asked three questions: which
stack, whether to build everything or step by step, and how hosting would work. It pointed out that the brief
scores a single-commit history as zero and needs `docs/ai-prompts.md` to log real prompts.

### What I corrected
Nothing. I asked a clarifying question back instead (next section).

## 2. Can I use Spring Boot?

### Prompt
> "is it possible to built in spring boot … like in the assigment is it told to use only these stacks or
> anything else can be use like spring boot"
> and: "Built the whole thing i will told you when i want to push" / "first priority built the whole project"

### What I got
Confirmation from the brief ("Use any language, any framework…"). It also found that my machine had only
Java 8 / JDK 12 on the path, while Spring Boot 3 needs 17+. It proposed Spring Boot + React and asked me to choose.

### What I corrected
I chose **Spring Boot and React**. It installed a portable Temurin JDK 21 and Maven under my user folder
(no system changes) and added the Maven wrapper so the repo builds without a local Maven.

## 3. Build the backend

### Prompt
(Same instruction, carried forward: "spring boot and react", build the whole thing, commit as you go,
don't push.)

### What I got
Schema migration first, then entities, `TicketLifecycle`, `TicketPermissions`, `TicketService`,
`TicketSearch` (Criteria API), bulk, alerts, dashboard, and security. It compiled on the first try.

### What I corrected / what went wrong
- **Unused code.** The first `AuthController` injected `AppClock` but used `Instant.now()` for the token.
  This was removed, with a comment explaining why JWTs must use real time (the decoder validates against real time).
  A leftover `assignTo` helper in `TicketService` was also removed as a duplicate of `assign`.
- **Lazy-loading bug caught before it ran** (Decision 7). Controllers first mapped the entity returned by a
  committed write, which would hit `LazyInitializationException` on `createdBy` with open-in-view off.
  Changed to re-read by id in a fresh read-only transaction.

## 4. Tests

### What I got
27 tests: lifecycle, SLA pause/resume/reopen, HTTP-level permission checks, bulk, search, alerts, and immutability.

### What went wrong
- **One failing test, and it was the test.** `databaseRefusesToRewriteHistoryEvenWithDirectSql` failed
  even though the log showed Postgres correctly raising `ticket_events is append-only`. Spring wraps the
  `PSQLException`, so the top-level message didn't contain the text. Fixed by asserting on
  `.rootCause()`. Lesson: read the log before "fixing" the code. The trigger was working.
- `IntegrationTest` originally assumed tables could be cleaned between tests. The append-only triggers
  block `DELETE` and `TRUNCATE`, which is the point, so each test drops and re-migrates the schema with
  Flyway instead.

## 5. Seeder, local run, smoke test

### What I got
A seeder that replays ~96 tickets of history through `TicketService` with the clock wound back, plus
`LocalDevApplication` (embedded Postgres). A curl smoke test showed the expected numbers and refusal messages.

### What I corrected
- The dashboard's "by agent" table listed supervisors with all-zero rows. Changed the SQL to list every
  agent, and supervisors only if they hold tickets.
- Killing the dev server with `taskkill /F` left an orphaned embedded-Postgres process holding the port.
  It had to be stopped by PID before restarting. Worth knowing when running locally: stop with Ctrl+C,
  which runs the shutdown hook.
- **Git hygiene.** The seeder got committed together with the frontend under a message that only mentioned
  the frontend. The (unpushed) commit message was amended to describe both.

## 6. Frontend and end-to-end check

### What I got
React pages for the queue, ticket, dashboard, alerts and new ticket. It type-checked and built on the first try.
It then wrote a Playwright script driving the installed Edge headlessly through both roles and read back the
screenshots.

### What went wrong
- Two walkthrough steps "failed", and both were selector bugs in the *script*: `button:has-text("Close")`
  also matched the "Closed" status chip, and the refusal check read the SLA-breach banner (same CSS class)
  instead of the error banner. After fixing the selectors, every step passed, including bulk close returning
  "0 succeeded, 5 refused", each with its own reason.
- The screenshots showed the "Go" button wrapping under the status dropdown. Fixed in CSS.

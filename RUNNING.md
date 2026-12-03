# Running it

## Locally (no database to install)

Requirements: **JDK 21** and **Node 20+**. Maven comes from the wrapper.

```bash
# 1. API on :8080, with an embedded Postgres (data kept in backend/target/dev-pg; delete it to re-seed)
cd backend
./mvnw spring-boot:test-run -Dspring-boot.run.main-class=com.ticketing.dev.LocalDevApplication

# 2. UI on :5173 (proxies /api to :8080)
cd frontend
npm install
npm run dev
```

Open http://localhost:5173 and sign in with any account from `SUBMISSION.md` (password `Demo1234!`).
Stop the API with **Ctrl+C** so the embedded Postgres shuts down too.

Tests (real Postgres, no Docker): `cd backend && ./mvnw test`

## Against your own Postgres

```bash
export DATABASE_URL=jdbc:postgresql://localhost:5432/ticketing
export DATABASE_USERNAME=postgres DATABASE_PASSWORD=postgres
cd backend && ./mvnw spring-boot:run
```

## Environment variables

| Variable | Default | Purpose |
|---|---|---|
| `DATABASE_URL` | `jdbc:postgresql://localhost:5432/ticketing` | **JDBC** URL (must start with `jdbc:postgresql://`) |
| `DATABASE_USERNAME` / `DATABASE_PASSWORD` | `postgres` / `postgres` | |
| `APP_JWT_SECRET` | dev-only value | ≥ 32 bytes. **Set it in every deployed environment** |
| `APP_SEED` | `true` | Seed demo data when the users table is empty |
| `APP_CORS_ORIGINS` | `http://localhost:5173` | Only needed if the UI is hosted on another origin |
| `PORT` | `8080` | |

## Deploying (free): Supabase + Render

1. **Supabase**: create a project, then go to *Connect* and choose **Session pooler** (Render's free tier
   has no IPv6, and the direct connection is IPv6-only). From that string, take the host, port, user and password:
   - `DATABASE_URL = jdbc:postgresql://<pooler-host>:5432/postgres?sslmode=require`
   - `DATABASE_USERNAME = postgres.<project-ref>`
   - `DATABASE_PASSWORD = <db password>`
2. **Render**: *New → Blueprint*, point it at this repo (it reads `render.yaml`), and enter the three
   database variables when prompted. `APP_JWT_SECRET` is generated automatically.
3. The first deploy builds the Docker image (~5 min), runs Flyway migrations and seeds the demo data.
   Check `https://<service>.onrender.com/api/health`.

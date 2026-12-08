# Flight Booking and Comparison Platform

[![CI](https://github.com/Roxiim/Flight_Booking_And_Comparison_Platform/actions/workflows/ci.yml/badge.svg)](https://github.com/Roxiim/Flight_Booking_And_Comparison_Platform/actions/workflows/ci.yml)

Flight search, comparison and booking platform: Spring Boot backend (`backend/`), React + Vite frontend (`frontend/`) and MySQL scripts (`database/`).

See `backend/README.md`, `database/README.md` and `.env.example` for setup.

## Run with Docker

Requires Docker with Compose v2 (Docker Desktop on Windows). Starts a new MySQL 8.0 database, the backend and the frontend; it does not use or change a MySQL server installed on your machine.

1. Create `.env` from the template and fill in the three required values (`.env` is git-ignored):

   ```powershell
   Copy-Item .env.example .env
   # JWT_SECRET_BASE64 = Base64 of 32 random bytes (the command is in .env.example)
   # DB_PASSWORD, MYSQL_ROOT_PASSWORD = passwords of your choice for the container database
   ```

2. Build and start:

   ```powershell
   docker compose up --build
   ```

3. Open http://localhost:8088 and sign in with a demo account, e.g. `customer.demo@example.com` / `DemoPass123!` (all accounts are listed in `database/README.md`).

What happens:

| Service | Image | Host port (127.0.0.1 only) |
|---|---|---|
| `db` | `mysql:8.0`, data in the named volume `flight-platform-mysql` | 3308 (optional, e.g. MySQL Workbench) |
| `backend` | `backend/Dockerfile` (JDK 21 build, JRE 21 runtime, non-root) | 8081 (Swagger UI, `/actuator/health`) |
| `frontend` | `frontend/Dockerfile` (Vite build, nginx) | 8088 |

- On the first start (empty volume) MySQL runs `docker/mysql/initdb/01-flight-platform.sh`: `schema.sql`, the migrations V3–V6 and V10–V14, `data.sql` and `recurring_schedules.sql`. This takes about a minute; the backend waits until the database is healthy, then generates the dated flights from the recurring schedules.
- The browser only talks to nginx: `/api/` is forwarded to the backend, everything else is the single-page app.
- The check-in demo bookings (`demo_checkin.sql`) are optional: set `LOAD_DEMO_CHECKIN=true` in `.env` before the first start, or load them later (their times are relative to now, so rerunning refreshes them):

  ```powershell
  docker compose exec db sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot flight_booking_db < /flight-sql/demo_checkin.sql'
  ```

Useful commands:

```powershell
docker compose logs -f backend     # follow the backend log
docker compose down                # stop; the database volume is kept
docker compose down -v             # stop and DELETE the container database (the next start initializes it again)
```

The init scripts run only on an empty volume. If the first initialization fails, or after changing the SQL scripts, run `docker compose down -v` and start again.

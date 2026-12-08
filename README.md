# New Horizons — Flight Booking & Comparison Platform

A web platform where travellers search, compare and book flights and check in online, airlines manage their flights, schedules and passengers, and a platform administrator oversees the whole system.

[![CI](https://github.com/Roxiim/Flight_Booking_And_Comparison_Platform/actions/workflows/ci.yml/badge.svg)](https://github.com/Roxiim/Flight_Booking_And_Comparison_Platform/actions/workflows/ci.yml)

- **Backend:** Java 21, Spring Boot 4.1 (Web MVC, Data JPA / Hibernate, Security with JWT resource server, Validation, Actuator), Micrometer + Prometheus, springdoc OpenAPI, ZXing (QR codes), Maven
- **Frontend:** React 19, TypeScript, Vite, lucide-react icons
- **Database:** MySQL 8 (H2 in MySQL mode for tests)
- **Tooling:** JUnit / Spring Boot Test, Playwright, GitHub Actions, Docker Compose, nginx

## What it does

The application has three roles; each gets its own interface after signing in.

**Customer**
- Search one-way and round-trip itineraries (direct and with connections), with filters, sorting, a monthly price calendar and nearby alternative dates.
- Compare itineraries side by side and get ranked recommendations (best overall, cheapest, fastest, best match).
- Book for up to 9 passengers: passenger details, optional seats on a seat map, checked bags and paid extras, a price breakdown before booking, and a 15-minute hold until payment.
- Pay with a simulated payment; a confirmed booking gets a reference and a QR code per passenger. Refundable bookings can be cancelled up to 24 h before departure.
- Check in online: confirm travellers, add a travel document on international routes, buy seats or extras, and receive printable boarding passes with a QR code.

**Airline administrator** (limited to their own airline)
- Create, edit, delay and cancel flights, including multi-segment itineraries.
- Manage recurring schedules that generate dated flights automatically, with a preview of the changes.
- Manage the fleet and seat maps, base fares, add-on prices per flight and descriptive services.
- See bookings and the passenger manifest with check-in status, boarding group and seat; export the manifest as CSV.
- Set the departure gate shown on boarding passes.

**Platform administrator**
- Dashboard with platform-wide figures and recent bookings.
- Manage airlines, user accounts (roles, suspension) and the global catalogues of airports, services and add-ons.
- Review and cancel flights across all airlines; read bookings and payments, including check-in state and boarding pass data (read-only, no QR and no document data).
- "System status" page: application and database health, uptime, memory, connection pool and HTTP request statistics.

## Screenshots

| | |
|---|---|
| ![Home page hero with a Santorini photo and the headline "Go where you feel most alive."](docs/screenshots/front-page1.png) | ![Home page search form (round trip, dates, travellers, cabin) above destination ideas: Amalfi Coast, Kyoto, Madeira, Dolomites](docs/screenshots/front-page2.png) |
| **Home:** landing page for signed-in customers | **Home:** search form and destination ideas |
| ![Flight search results for Bucharest (OTP) to London Heathrow (LHR): monthly price calendar, ranked picks and the result list](docs/screenshots/search.png) | ![Search results for Cluj (CLJ) to Paris (CDG): best overall, cheapest, fastest and best match picks, filters and itineraries with layovers](docs/screenshots/recommendations.png) |
| **Search:** price calendar, ranked picks and results | **Recommendations:** ranked picks, filters and connections |
| ![Booking step "Who's coming along?" with the passenger form filled in for a fictitious traveller](docs/screenshots/booking.png) | ![Optional seat selection on an Airbus A350-900 seat map, with a Priority Boarding offer and the price breakdown of the booking](docs/screenshots/seat-selection.png) |
| **Booking:** passenger details, then add-ons and seats | **Seat selection:** seat map with prices and live price breakdown |
| ![Online check-in wizard for booking DEMO-CHECKIN-1, step 1 of 5: confirm travellers](docs/screenshots/checkin.png) | ![Two boarding passes for booking DEMO-CHECKIN-4 with flight, gate, seat, boarding group and QR code](docs/screenshots/boarding-pass.png) |
| **Check-in:** five-step wizard | **Boarding passes:** printable, with signed QR codes |
| ![Airline administrator flight list for TAROM with status and actions per flight](docs/screenshots/airline-admin.png) | ![Platform administrator dashboard with users, airlines, flights, bookings and passengers, recent bookings and revenue by currency](docs/screenshots/admin-dashboard.png) |
| **Airline admin:** flight inventory | **Platform admin:** dashboard |
| ![Platform administrator System status page with health, uptime, memory, connection pool and HTTP metrics](docs/screenshots/system-status.png) | |
| **Platform admin:** system status | |

All screenshots use the demo data from the Docker stack. Six of them (search, booking, check-in, boarding passes, airline admin, system status) are regenerated by `npm run screenshots` in `frontend/`; the others were captured by hand.

## Architecture

```mermaid
flowchart LR
    B[Browser] --> N["nginx<br/>React single-page app"]
    N -- "/api/v1/*" --> A["Spring Boot REST API"]
    A -- "JPA / Hibernate" --> D[("MySQL 8")]
```

In development the Vite dev server replaces nginx and the browser calls the API directly.

The backend uses a classic layered design: REST controllers → services (business rules, authorization checks, transactions) → Spring Data JPA repositories over the entities. Requests and responses are DTO records, never entities. A global exception handler maps domain exceptions to consistent JSON errors (404, 409, 422 and so on). Validation and all prices, rankings and check-in windows are computed on the server; the frontend only displays them.

## Technical decisions

- **Security:** stateless JWT (HS256, 30-minute tokens) with three roles checked per URL, plus ownership checks in the services (a customer only sees their bookings, an airline admin only their airline). Passwords are PBKDF2-hashed; passport numbers are masked in every response.
- **Concurrency:** booking, payment and check-in lock the affected rows (pessimistic write locks), unique constraints prevent the same seat being sold twice on a segment, and optimistic versioning protects check-in sessions and schedules from lost updates.
- **Time zones:** flight times are stored as each airport's local wall time with UTC copies, so connections, layovers and check-in windows are computed correctly across time zones and daylight-saving changes.
- **Check-in:** a window that opens 24 h before departure (30 days when every passenger has Priority Boarding) and closes 60 min before; free seats are assigned automatically; boarding pass QR codes carry an HMAC-SHA256 signed token.
- **Database migrations:** the schema evolves through numbered, additive SQL migrations (`database/V*.sql`), and Hibernate validates the schema at startup.
- **Monitoring:** Spring Boot Actuator (health and info public, metrics and Prometheus for the platform admin only), an `X-Request-Id` on every request that is also written to every log line, and optional JSON (structured) logs. Logs never contain request bodies, tokens or passwords.
- **Recommendations:** ranking uses normalized, weighted scores computed in Java. An optional LLM integration (off by default) may only choose explanation texts; it never computes prices or rankings.
- **Tests and CI:** backend tests run on an in-memory H2 database, end-to-end tests run in Chrome against a mocked API, and GitHub Actions runs both on every push and pull request.

## Quick start with Docker

Requires Docker with Compose v2. This starts a new MySQL database in a container. It never uses a MySQL server installed on your machine.

1. Copy the template and fill in the three required values (`.env` is git-ignored):

   ```powershell
   Copy-Item .env.example .env      # Linux/macOS: cp .env.example .env
   ```

   - `JWT_SECRET_BASE64`: Base64 of 32 random bytes (the command is in `.env.example`; on Linux/macOS `openssl rand -base64 32`)
   - `DB_PASSWORD`: password for the application's database account
   - `MYSQL_ROOT_PASSWORD`: root password of the container database

2. Build and start:

   ```powershell
   docker compose up --build
   ```

   On the first start MySQL loads the schema, migrations and demo data, and the backend then generates dated flights from the recurring schedules. Search results fill in over the first minutes.

3. Open **http://localhost:8088** and sign in with a demo account (password `DemoPass123!` for all of them):

   | Role | Email |
   |---|---|
   | Customer | `customer.demo@example.com` |
   | Airline admin (TAROM) | `admin.tarom@example.com` |
   | Platform admin | `admin.platform@example.com` |

   More accounts are listed in [`database/README.md`](database/README.md).

Optional: load the online check-in demo bookings (`DEMO-CHECKIN-1…4`, times relative to now). You can do this before the first start by setting `LOAD_DEMO_CHECKIN=true` in `.env`, or at any time with:

```powershell
docker compose exec db sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot flight_booking_db < /flight-sql/demo_checkin.sql'
```

| Service | URL on this machine |
|---|---|
| Web app | http://localhost:8088 |
| Backend API / Swagger UI | http://localhost:8081/swagger-ui/index.html |
| MySQL (e.g. MySQL Workbench) | `127.0.0.1:3308` |

Stop with `docker compose down` (the data is kept). `docker compose down -v` deletes the container database; the next start initializes it again.

## Running locally without Docker

You need Java 21, Node 24 and a MySQL 8 database prepared with the scripts in `database/`, in the order given in [`database/README.md`](database/README.md).

```powershell
# Backend (http://localhost:8080)
cd backend
$env:JWT_SECRET_BASE64 = "<Base64 of 32 random bytes>"
$env:DB_PASSWORD = "<your MySQL password>"
# optional: $env:DB_URL (default jdbc:mysql://127.0.0.1:3306/flight_booking_db...), $env:DB_USERNAME (default root)
.\mvnw.cmd spring-boot:run

# Frontend (http://localhost:5173), in a second terminal
cd frontend
npm install
npm run dev
```

The frontend calls `http://localhost:8080/api/v1` unless `VITE_API_BASE_URL` is set. All variables are listed in [`.env.example`](.env.example).

## Tests

| Suite | Location | Command | Result (run on 8 Dec 2026) |
|---|---|---|---|
| Backend unit and integration tests (JUnit, Spring Boot Test, H2) | `backend/src/test` (58 test classes) | `cd backend; ./mvnw test` | 297 passed |
| End-to-end tests (Playwright, Chrome, mocked API) | `frontend/tests` (16 spec files) | `cd frontend; npm run test:e2e` | 63 passed |
| Type-check and production build | `frontend/src` | `cd frontend; npm run build` | passes |

None of the suites need MySQL, network services or secrets. CI runs all three on every push and pull request to `main`.

The audits in [`docs/audit/`](docs/audit/) found 58 bugs across the three roles, and 56 of them are fixed. One documented example: generating the recurring flights at startup took over 10 minutes in a single transaction; after the fix it produced 6,055 flights in 66 s, committed progressively ([audit C-03](docs/audit/01-customer.md)).

## Repository structure

| Folder | Contents |
|---|---|
| `backend/` | Spring Boot REST API (source, tests, Dockerfile) |
| `frontend/` | React + Vite client, Playwright tests, nginx config, screenshot script |
| `database/` | MySQL schema, versioned migrations, demo seed and check-in demo script |
| `docker/` | MySQL initialization script used by Docker Compose |
| `docs/` | screenshots |
| `projectDocumentation/` | UML analysis and design document |
| `.github/workflows/` | CI pipeline |

## API documentation

The backend publishes an OpenAPI description through springdoc:

- Swagger UI: http://localhost:8080/swagger-ui/index.html (local run) or http://localhost:8081/swagger-ui/index.html (Docker)
- OpenAPI JSON: `/v3/api-docs` on the same host

All endpoints are under `/api/v1`. Protected endpoints need `Authorization: Bearer <token>` from `POST /api/v1/auth/login`. [`backend/README.md`](backend/README.md) (in Romanian) describes the request and response formats in detail.

## Known limitations and possible next steps

- **Payments are simulated.** There is no payment provider; a "simulate payment" call confirms or fails a booking or a check-in purchase.
- **Boarding passes and tickets are demo documents.** Their QR codes are not accepted by real airports.
- **English-only interface,** and fixed to EUR for catalogue prices.
- **The platform administrator is read-only for check-in.** They cannot start, change or cancel a check-in or set gates; airline admins see check-in only on their own segments.
- **Automatic seat assignment** keeps travellers without a seat in the same row, but not necessarily side by side.
- **Open audit items:**
  - Validation errors use 400 on some endpoints and 422 on others (C-18).
  - An aircraft can be scheduled on overlapping flights (A-09). This is left open on purpose, because the generated demo data already contains such overlaps.
- **Possible next steps:** a real payment gateway, email notifications, localisation, and splitting the largest frontend files (`App.tsx`) into smaller components.

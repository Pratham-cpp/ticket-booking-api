# ticket-booking-api

The backend of an event ticketing site: browse events, hold seats for 5 minutes, and pay (simulated). Its main
job is to **never sell the same seat twice**, even when many people want it at the same moment.

[Live site](https://ticket-booking-ui-kohl.vercel.app) ·
[API docs](https://ticket-booking-api-wc28.onrender.com/swagger-ui.html) ·
[Code of the website](https://github.com/Pratham-cpp/ticket-booking-ui)

Both run on free servers that sleep when nobody uses them, so the first visit can take a minute or more.

**Built with:** Java 25, Spring Boot 4, PostgreSQL 18, Flyway, JWT, Docker, Testcontainers, GitHub Actions, k6.

## Results

| What was tested | Result |
|---|---|
| 100 people book the same seat at once | 1 succeeds, 99 are told it is taken |
| "My bookings" with 500,000 bookings stored | 95% of answers within 13 ms, down from 240 ms |
| The database is stopped, then started | Clear 503 answers, then working again within a second, without a restart |
| Limited to 0.1 CPU and 512 MB, like the free server | About 40 read requests a second, or 1 full visit with login and payment a second |

All of these were measured on a laptop, not on the live server. How, and the full numbers:
[performance/README.md](performance/README.md).

## Architecture

```mermaid
flowchart LR
    Browser -->|loads the site| UI["Website<br/>Next.js on Vercel"]
    Browser -->|"REST and JWT"| API["This API<br/>Spring Boot on Render"]
    API --> DB[("PostgreSQL<br/>on Neon")]
    Job["Expiry job, every 30 s<br/>(inside the API)"] --> DB
    Push["Push to main"] --> CI["GitHub Actions<br/>test, build image"] -->|deploys| API
```

The code is grouped by feature (`auth`, `event`, `booking`, `idempotency`, `payment`), so everything about one
topic is in one place.

A booking goes through these steps:

```mermaid
stateDiagram-v2
    [*] --> PENDING: hold seats for 5 minutes
    PENDING --> CONFIRMED: pay in time
    PENDING --> EXPIRED: time runs out
    PENDING --> CANCELLED: cancel
    CONFIRMED --> CANCELLED: cancel before the event starts
```

## How a seat is never sold twice

The dangerous way is to read the seat, see that it is free, and then save it as taken. Two requests can both
read "free" before either saves. These are the usual fixes, each tried by 50 clients at once:

| Method | How it works | All want one seat | Spread over 10,000 seats |
|---|---|---|---|
| Pessimistic lock | Lock the row, then read and change it. Others wait. | 1,300 a second | 25,000 a second |
| Optimistic lock | Read a version number, and save only if it is unchanged | 1,700 a second, but 91% are refused | 25,000 a second |
| **Conditional update (used here)** | One statement: take the seat *if* it is free | 1,600 a second | 29,000 a second |

In this test the seat was always free, so the 91% were refused only because someone else had changed the row in
between. They would have to try again.

The conditional update is the simplest of the three: the check and the change are one statement, so there is no
gap between them, no lock to hold during a second trip to the database, and no retry to write. The database reports
how many rows changed: 1 means you got the seat, 0 means someone else has it.

Three more things protect a booking:

- **Several seats are all or nothing.** They are held in one transaction, always in the same order, so two
  bookings can never wait for each other forever (a deadlock).
- **The database has the last word.** A unique index allows only one confirmed booking for each seat, even if the
  Java code had a bug.
- **Paying twice is harmless.** A retry with the same `Idempotency-Key` gets the first answer again.

## Trade-offs

| Choice | What it gives | What it costs |
|---|---|---|
| Seats are held for 5 minutes | Time to pay without losing the seat | Someone can block seats without buying them |
| Access tokens are not stored on the server | No database lookup for each request | A logged-out or demoted user keeps access for up to 15 minutes |
| The expiry job runs inside the API | Nothing extra to run | It stops while the free server sleeps. Seats are still safe, because each booking checks the time itself. |
| Lists are read straight from PostgreSQL | Always correct, and nothing to keep in sync | Every visitor uses the database |
| One database for everything | Bookings and seats change together, or not at all | It is the first part to reach its limit |

**Known gap:** there is no rate limiting yet, so nothing slows down someone who guesses passwords or holds seats
over and over. It is planned as a separate gateway in front of this API, which other projects can use too.

## How it could grow

In this order, and only when measurements ask for it:

1. **A bigger server.** On the free one, checking passwords is the limit, because BCrypt is slow on purpose.
2. **A cache for events and seat maps.** They are read far more often than they change. Booking would still ask
   the database, so an old seat map could never sell a seat twice.
3. **Several copies of the API.** Requests share nothing in memory, so this already works. The expiry job would run
   in every copy, which is safe but wasteful.
4. **A waiting room for popular events,** so that a rush reaches the database at a pace it can handle.
5. **Read replicas,** and later splitting the data by event, because a booking never touches two events.

## Requirements

- JDK 25
- Docker Desktop (runs the local database and the test database)

Maven is not needed. The included wrapper (`mvnw`) downloads it.

## Run locally (PowerShell)

1. Run `Copy-Item .env.example .env`, then set `DB_PASSWORD` and `JWT_SECRET` in `.env`.
2. Start the database: `docker compose up -d --wait`
3. Start the app: `.\mvnw.cmd spring-boot:run`
4. Check it: <http://localhost:8080/actuator/health> should show `"status":"UP"`.

## Settings

All settings come from environment variables, listed in `.env.example`. If `UI_ORIGIN` is missing from an
older `.env`, the app will not start: add `UI_ORIGIN=http://localhost:3000`.

## API docs

With the app running, open <http://localhost:8080/swagger-ui.html>. The raw spec is at `/v3/api-docs`. Every
endpoint has examples, and a test fails if a new one has none.

Every error has the same shape. `errors` is there only if some of the input was wrong:

```json
{
  "title": "Bad Request",
  "status": 400,
  "detail": "Some of the input is not valid.",
  "errors": [{ "field": "rows[0].seat_count", "message": "must be greater than or equal to 1" }]
}
```

## Create an admin

Signup always creates a normal user. To make one an admin locally, change the email and run:

```powershell
docker compose exec postgres psql -U ticket_booking -d ticket_booking -c "UPDATE users SET role = 'ADMIN' WHERE email = 'you@example.com'"
```

Then log in again, because the role is stored inside the access token.

## Test

`.\mvnw.cmd verify`

The tests start their own temporary PostgreSQL, so they never touch local data.

## Database changes

Add a new file such as `V2__add_something.sql` in `src/main/resources/db/migration`.
Never edit a migration that has already run: Flyway compares checksums and refuses to start.

## Security

- **Logins:** access tokens last 15 minutes. Refresh tokens last 7 days, work once, and are stored only as hashes.
- **Passwords:** stored as BCrypt hashes.
- **Access:** every endpoint needs a login unless it is listed as public in `SecurityConfig`. A test checks this
  for every endpoint, including new ones.
- **Secrets:** come only from environment variables. The app refuses to start without them.
- **HTTPS:** Render redirects HTTP to HTTPS, and the app tells browsers to always use HTTPS.
- **Browsers:** only the website in `UI_ORIGIN` may call the API.

## Reliability and monitoring

- **Health:** `/actuator/health/liveness` says whether the app itself works. `/actuator/health/readiness` also
  checks the database. They are separate because restarting the app does not repair a database.
- **When the database is down:** requests get a 503 after about 5 seconds. The app keeps running and works again
  as soon as the database is back.
- **Time limits:** 5 seconds to get one of the 10 database connections, and 5 seconds for each transaction. A
  database that stops answering in the middle of a query is given up on after 10 seconds.
- **Shutdown:** requests in progress get 20 seconds to finish.
- **Logs:** every request has an ID, on each of its log lines and in the `X-Request-Id` header of the answer. The
  Docker image writes one JSON object per line. To find a problem, search Render's logs for the ID.
- **Metrics:** admins can read `/actuator/metrics`, for example `/actuator/metrics/http.server.requests` or
  `/actuator/metrics/hikaricp.connections.active`.
- **Error tracking:** unexpected errors go to Sentry if `SENTRY_DSN` is set. `SENTRY_ENVIRONMENT` tells staging and
  production apart. Tokens, passwords and visitor addresses are not sent.
- **Downtime alert:** `.github/workflows/uptime.yml` checks staging four times a day, and GitHub emails when it
  fails. A real production app would need a check every minute, which the free database hours do not allow.

## Performance

Load test results, query times and how to repeat them are in [performance/README.md](performance/README.md).

## Pipeline and deployment

Every push to `main` runs `.github/workflows/pipeline.yml`. Each step runs only if the one before it worked:

1. **Test:** builds the app and runs all tests.
2. **Image:** puts the tested jar in a Docker image, tagged with its Git commit.
3. **Staging:** deploys the image to Render and waits until that version answers and can read its database.
4. **Production:** deploys the same image, only if staging worked.

Pull requests run only the tests. Staging and production are skipped until they are set up.

### Set up an environment

Do this once for staging and once for production.

1. **Neon:** create a project with PostgreSQL 18, in a region close to the Render one. Use a separate project
   for each environment.
2. **GitHub:** create a classic personal access token with only `read:packages`. Render uses it to download
   the private image.
3. **Render:** create a web service from an existing image, `ghcr.io/pratham-cpp/ticket-booking-api:<commit>`,
   with that token as the registry credential. Choose the free plan and set the health check path to
   `/actuator/health/liveness`. Add these environment variables:

   | Name | Value |
   |---|---|
   | `DB_URL` | `jdbc:postgresql://<Neon host>/<database>?sslmode=require` |
   | `DB_USERNAME`, `DB_PASSWORD` | From Neon |
   | `JWT_SECRET` | A new random value, different for each environment |
   | `UI_ORIGIN` | The address of the UI, with no slash at the end |
   | `SENTRY_DSN`, `SENTRY_ENVIRONMENT` | Optional: the address of a Sentry project, and `staging` or `production` |

4. **GitHub:** under Settings, Secrets and variables, Actions, add:

   | Kind | Staging | Production |
   |---|---|---|
   | Secret: the deploy hook URL from Render | `STAGING_DEPLOY_HOOK` | `PRODUCTION_DEPLOY_HOOK` |
   | Variable: the app's address, no slash at the end | `STAGING_URL` | `PRODUCTION_URL` |

### Good to know

- **Slow first request:** Render's free plan stops the app after 15 minutes without traffic. The next request
  has to wait for it to start, which takes a minute or more.
- **Going back a version:** in Render, roll back to an earlier deploy. Its image is still in the registry.
  Database migrations are not undone, so each one must also work with the previous version of the app.

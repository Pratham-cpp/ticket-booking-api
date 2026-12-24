# ticket-booking-api

Backend for a ticket booking system. Spring Boot, PostgreSQL and Flyway.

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

With the app running, open <http://localhost:8080/swagger-ui.html>. The raw spec is at `/v3/api-docs`.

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

## Performance

Load test results, query times and how to repeat them are in [performance/README.md](performance/README.md).

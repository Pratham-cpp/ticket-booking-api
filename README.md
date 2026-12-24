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

## Security

- **Logins:** access tokens last 15 minutes. Refresh tokens last 7 days, work once, and are stored only as hashes.
- **Passwords:** stored as BCrypt hashes.
- **Access:** every endpoint needs a login unless it is listed as public in `SecurityConfig`. A test checks this
  for every endpoint, including new ones.
- **Secrets:** come only from environment variables. The app refuses to start without them.
- **HTTPS:** Render redirects HTTP to HTTPS, and the app tells browsers to always use HTTPS.
- **Browsers:** only the website in `UI_ORIGIN` may call the API.

**Known gap:** there is no rate limiting, so nothing slows down someone who guesses passwords or holds seats
over and over.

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
   `/actuator/health`. Add these environment variables:

   | Name | Value |
   |---|---|
   | `DB_URL` | `jdbc:postgresql://<Neon host>/<database>?sslmode=require` |
   | `DB_USERNAME`, `DB_PASSWORD` | From Neon |
   | `JWT_SECRET` | A new random value, different for each environment |
   | `UI_ORIGIN` | The address of the UI, with no slash at the end |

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

# Performance results

Measured on 24 December 2026 on one Windows 11 laptop (16 logical CPUs, 8 GB given to Docker), with the
app, PostgreSQL 18 and k6 all in Docker. The numbers are for comparing before and after. They don't
predict the speed of a hosted server.

Test data: 10,000 users, 2,000 events, 200,000 seats and 500,000 bookings.

## Query times

`EXPLAIN ANALYZE` execution time, second run of each:

| Query | Before | After | What changed |
|---|---|---|---|
| My bookings, first page | 18.7 ms | 0.18 ms | Read the whole table, now reads 20 rows from an index |
| My bookings, total count | 18.7 ms | 0.04 ms | Answered from the index alone |
| Overdue bookings (expiry job) | 22.6 ms | 0.01 ms | Uses a small index that holds only pending bookings |

Both indexes are in `V4__add_booking_indexes.sql`. The other main queries (upcoming events, seats of an
event, seats of a booking, holding a seat) already used an index and took under 0.5 ms, so they
got no new one. Every extra index makes writes slower and takes up space.

## Load test

For about 38 seconds, up to 50 shoppers list events, open a seat map, book, pay and look at their
bookings. Then 100 users try to book the same seat at once. The test ran with the indexes, without them,
and with them again, to check that the order of the runs didn't cause the difference.

| | Without indexes | With (run 1) | With (run 2) |
|---|---|---|---|
| Requests completed | 12,524 | 20,546 | 20,178 |
| Failed requests | 0 | 0 | 0 |
| My bookings, p95 | 240 ms | 6 ms | 13 ms |
| Book, p95 | 102 ms | 9 ms | 20 ms |
| Confirm, p95 | 101 ms | 10 ms | 22 ms |
| List events, p95 | 136 ms | 4 ms | 8 ms |
| Winners of the contested seat | 1 of 100 | 1 of 100 | 1 of 100 |

p95 means that 95% of requests were at least this fast. Requests that don't use the new indexes got
faster too, most likely because the slow queries no longer keep the database busy. After all the runs,
no seat had been sold twice.

An earlier setup ran the app on Windows and only k6 in Docker. In one of its two runs, 10 connections timed
out before reaching the app. The cause wasn't found and it didn't happen again, but the test now runs
entirely inside Docker.

## Three ways to claim a seat

50 clients, 8 seconds each, run twice with `pgbench` inside a PostgreSQL container on 25 December 2026:

| Method | One seat | Refused | 10,000 seats | Refused |
|---|---|---|---|---|
| Pessimistic (`SELECT ... FOR UPDATE`) | 1,311 and 1,305 a second | 0% | 25,137 and 24,374 a second | 0% |
| Optimistic (version check) | 1,708 and 1,707 a second | 90.6% | 25,396 and 25,023 a second | 0.4% |
| Conditional update | 1,608 and 1,633 a second | 0% | 28,915 and 29,394 a second | 0% |

The seat was free in every attempt, so a refusal means that the method would need a retry. The clients ran beside the
database. With a network in between, the two methods that need an extra query would fall further behind.

```powershell
docker run -d --rm --name lock-db -e POSTGRES_PASSWORD=local -v "${PWD}/performance:/performance:ro" postgres:18
docker exec lock-db bash /performance/locking/compare.sh
docker stop lock-db
```

## On a server as small as the free one

Measured on 25 December 2026 with the app limited to 0.1 CPU and 512 MB, like Render's free plan, and PostgreSQL to
0.25 CPU and 1 GB, with the same test data. A laptop's CPU is probably faster than Render's, so the live server may
manage less.

| Request | Result |
|---|---|
| List events, or open a seat map | About 40 a second, p95 200 ms |
| Open a seat map, book and pay | About 4 a second |
| Log in | About 1.4 a second |
| A full visit (list, log in, seat map, book, pay, my bookings) | 1 a second works well (p95 593 ms). At 2 a second, p95 is 8 s. |

No request failed, even at 2 visits a second.

## Run it yourself

Run these from the project folder, with Docker running and `.env` filled in. They don't touch your
normal local database.

```powershell
.\mvnw.cmd clean package -DskipTests
docker compose -f performance/compose.yaml up -d --wait
docker compose -f performance/compose.yaml exec -T postgres psql -q -U perf -d perf -f /performance/seed.sql
docker compose -f performance/compose.yaml exec -T postgres psql -q -U perf -d perf -f /performance/explain.sql
docker compose -f performance/compose.yaml run --rm k6
```

To measure without the indexes, run this and then repeat the last two commands:

```powershell
docker compose -f performance/compose.yaml exec -T postgres psql -U perf -d perf -c "DROP INDEX ix_bookings_user_newest, ix_bookings_pending_expiry"
```

Remove everything afterwards, including the test data:

```powershell
docker compose -f performance/compose.yaml down -v
```

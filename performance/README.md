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

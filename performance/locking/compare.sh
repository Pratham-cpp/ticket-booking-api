#!/usr/bin/env bash
# Compares three ways to claim a seat: 50 clients, 8 seconds each. Run it inside a PostgreSQL container.
# Every attempt finds the seat free, so any attempt that fails was refused only because of the method.
set -euo pipefail
cd "$(dirname "$0")"
export PGUSER=postgres
for seats in 1 10000; do
  for method in pessimistic optimistic conditional; do
    psql -q -c "DROP TABLE IF EXISTS seats" \
      -c "CREATE TABLE seats (id BIGINT PRIMARY KEY, status TEXT NOT NULL, version BIGINT NOT NULL) WITH (fillfactor = 50)" \
      -c "INSERT INTO seats SELECT n, 'AVAILABLE', 0 FROM generate_series(1, $seats) n" -c "VACUUM ANALYZE seats" 2> /dev/null
    attempts=$(pgbench -n -c 50 -j 4 -T 8 -D seats=$seats -f $method.sql | sed -n 's/^number of transactions actually processed: \([0-9]*\).*/\1/p')
    psql -At -c "SELECT format('%s seats, %s: %s attempts/s, %s%% refused', $seats, '$method',
      round($attempts / 8.0), round(100 - 100.0 * sum(version) / $attempts, 1)) FROM seats"
  done
done

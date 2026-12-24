-- The queries the app runs most, written like the SQL that Hibernate sends.
\pset footer off
\echo '== 1. Upcoming events, first page'
EXPLAIN (ANALYZE, BUFFERS OFF) SELECT * FROM events WHERE starts_at > now() ORDER BY starts_at, id FETCH FIRST 20 ROWS ONLY;
\echo '== 2. Upcoming events, total count'
EXPLAIN (ANALYZE, BUFFERS OFF) SELECT count(id) FROM events WHERE starts_at > now();
\echo '== 3. Seats of one event'
EXPLAIN (ANALYZE, BUFFERS OFF) SELECT * FROM seats WHERE event_id = 1500 ORDER BY id;
\echo '== 4. My bookings, first page'
EXPLAIN (ANALYZE, BUFFERS OFF) SELECT * FROM bookings WHERE user_id = 4242 ORDER BY created_at DESC, id DESC FETCH FIRST 20 ROWS ONLY;
\echo '== 5. My bookings, total count'
EXPLAIN (ANALYZE, BUFFERS OFF) SELECT count(id) FROM bookings WHERE user_id = 4242;
\echo '== 6. Seats of those bookings'
EXPLAIN (ANALYZE, BUFFERS OFF) SELECT * FROM booking_seats WHERE booking_id = ANY (ARRAY(SELECT id FROM bookings ORDER BY id LIMIT 20));
\echo '== 7. Overdue bookings, for the expiry job'
EXPLAIN (ANALYZE, BUFFERS OFF) SELECT id FROM bookings WHERE status = 'PENDING' AND expires_at <= now() ORDER BY expires_at FETCH FIRST 100 ROWS ONLY;
\echo '== 8. Hold one seat (rolled back)'
BEGIN;
EXPLAIN (ANALYZE, BUFFERS OFF) UPDATE seats SET status = 'HELD', held_until = now() + interval '5 minutes', version = version + 1
WHERE id = 150000 AND (status = 'AVAILABLE' OR (status = 'HELD' AND held_until < now()));
ROLLBACK;

-- 10,000 users, 2,000 events (half already over), 200,000 seats and 500,000 old bookings.
SELECT setseed(0.5);

INSERT INTO users (email, password_hash, role)
SELECT 'seed' || n || '@example.com', 'unused', 'USER' FROM generate_series(1, 10000) n;

INSERT INTO events (name, venue, starts_at, icon_code)
SELECT 'Event ' || n, 'Venue ' || n % 50, now() + (n - 1000) * interval '6 hours', 'MUSIC'
FROM generate_series(1, 2000) n ORDER BY n;

INSERT INTO seats (event_id, label, price_paise)
SELECT e.id, chr(65 + n / 10) || n % 10 + 1, 50000 FROM events e, generate_series(0, 99) n ORDER BY e.id, n;

-- The first 100,000 bookings are confirmed, one for each seat of the past events.
INSERT INTO bookings (user_id, event_id, status, total_paise, expires_at, created_at)
SELECT 1 + floor(random() * 10000), 1 + (n - 1) % 100000 / 100,
	CASE WHEN n <= 100000 THEN 'CONFIRMED' WHEN n % 3 = 0 THEN 'CANCELLED' ELSE 'EXPIRED' END,
	50000, t + interval '5 minutes', t
FROM (SELECT n, now() - interval '1 day' - random() * interval '300 days' AS t FROM generate_series(1, 500000) n) x
ORDER BY n;

INSERT INTO booking_seats (booking_id, seat_id, price_paise, confirmed)
SELECT n, 1 + (n - 1) % 100000, 50000, n <= 100000 FROM generate_series(1, 500000) n;

UPDATE seats SET status = 'BOOKED', held_until = now() - interval '1 day' WHERE id <= 100000;

VACUUM ANALYZE;

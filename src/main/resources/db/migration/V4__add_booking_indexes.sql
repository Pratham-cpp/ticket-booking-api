-- "My bookings": finds one user's bookings, already in the order the page shows them.
CREATE INDEX ix_bookings_user_newest ON bookings (user_id, created_at DESC, id DESC);

-- The expiry job looks only at pending bookings, which are a tiny part of the table, so
-- the index leaves out all the finished ones and stays small.
CREATE INDEX ix_bookings_pending_expiry ON bookings (expires_at) WHERE status = 'PENDING';

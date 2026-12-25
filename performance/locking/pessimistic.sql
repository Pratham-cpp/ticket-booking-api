-- Lock the seat first. Everyone else who wants it waits.
\set id random(1, :seats)
BEGIN;
SELECT status FROM seats WHERE id = :id FOR UPDATE;
UPDATE seats SET version = version + 1 WHERE id = :id;
END;

-- Read the seat, and save only if nobody changed it since. Otherwise the attempt has failed.
\set id random(1, :seats)
BEGIN;
SELECT version AS seen FROM seats WHERE id = :id \gset
UPDATE seats SET version = version + 1 WHERE id = :id AND version = :seen;
END;

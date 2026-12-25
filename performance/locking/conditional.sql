-- Check and change in one statement, as the app does.
\set id random(1, :seats)
BEGIN;
UPDATE seats SET version = version + 1 WHERE id = :id AND status = 'AVAILABLE';
END;

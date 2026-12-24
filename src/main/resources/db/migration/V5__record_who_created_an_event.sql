-- Empty for events created before this column existed, and for the previous version of the
-- app, which may still be running while this one starts.
ALTER TABLE events ADD COLUMN created_by BIGINT REFERENCES users (id);

-- "Events I host": finds one admin's events, already in the order the page shows them.
CREATE INDEX ix_events_creator_start ON events (created_by, starts_at, id);

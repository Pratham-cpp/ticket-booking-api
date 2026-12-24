CREATE TABLE users (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    email         TEXT NOT NULL,
    password_hash TEXT NOT NULL,
    role          TEXT NOT NULL,
    CONSTRAINT uq_users_email UNIQUE (email),
    CONSTRAINT ck_users_role CHECK (role IN ('USER', 'ADMIN'))
);

CREATE TABLE events (
    id        BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name      TEXT NOT NULL,
    venue     TEXT NOT NULL,
    starts_at TIMESTAMPTZ NOT NULL,
    -- The allowed codes are checked in Java, so adding an icon needs no migration.
    icon_code TEXT NOT NULL
);

CREATE INDEX ix_events_starts_at ON events (starts_at);

CREATE TABLE seats (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    event_id    BIGINT NOT NULL REFERENCES events (id),
    label       TEXT NOT NULL,
    price_paise BIGINT NOT NULL,
    status      TEXT NOT NULL DEFAULT 'AVAILABLE',
    held_until  TIMESTAMPTZ,
    version     BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_seats_event_label UNIQUE (event_id, label),
    CONSTRAINT ck_seats_price CHECK (price_paise >= 0),
    CONSTRAINT ck_seats_status CHECK (status IN ('AVAILABLE', 'HELD', 'BOOKED')),
    -- A hold without an end time would never expire.
    CONSTRAINT ck_seats_held_until CHECK (status <> 'HELD' OR held_until IS NOT NULL)
);

CREATE TABLE bookings (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id     BIGINT NOT NULL REFERENCES users (id),
    event_id    BIGINT NOT NULL REFERENCES events (id),
    status      TEXT NOT NULL DEFAULT 'PENDING',
    total_paise BIGINT NOT NULL,
    expires_at  TIMESTAMPTZ NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_bookings_total CHECK (total_paise >= 0),
    CONSTRAINT ck_bookings_status CHECK (status IN ('PENDING', 'CONFIRMED', 'CANCELLED', 'EXPIRED'))
);

CREATE TABLE booking_seats (
    booking_id  BIGINT NOT NULL REFERENCES bookings (id),
    seat_id     BIGINT NOT NULL REFERENCES seats (id),
    -- The price at booking time, so later price changes do not alter old bookings.
    price_paise BIGINT NOT NULL,
    PRIMARY KEY (booking_id, seat_id),
    CONSTRAINT ck_booking_seats_price CHECK (price_paise >= 0)
);

CREATE TABLE idempotency_keys (
    user_id      BIGINT NOT NULL REFERENCES users (id),
    key          TEXT NOT NULL,
    request_hash TEXT NOT NULL,
    -- Empty until the first request finishes.
    response     TEXT,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, key)
);

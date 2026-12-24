-- An index cannot look at bookings.status in another table, so each booking_seats row
-- records whether its own booking is confirmed. Existing rows and older app versions
-- get the default.
ALTER TABLE booking_seats ADD COLUMN confirmed BOOLEAN NOT NULL DEFAULT false;

-- Partial index: only confirmed rows count, so a seat can appear in many expired or
-- cancelled bookings but in one confirmed booking at most.
CREATE UNIQUE INDEX uq_booking_seats_confirmed_seat ON booking_seats (seat_id) WHERE confirmed;

-- Add passenger contact data without invalidating existing passenger records.
-- The application requires a phone for new passenger entries; historical data stays nullable.
USE flight_booking_db;

ALTER TABLE passengers
    ADD COLUMN phone_number VARCHAR(25) NULL AFTER passport_number;

-- Repair the later-added Ryanair aircraft inventory using the same deterministic
-- categories/prices as V3. Keep any seat already referenced by a booking unchanged.
UPDATE aircraft_seats AS seat
JOIN aircraft AS aircraft ON aircraft.id = seat.aircraft_id
SET seat.seat_category = CASE
        WHEN seat.`row_number` <= 3 THEN 'FRONT_ROW'
        WHEN seat.`row_number` = 10 AND seat.seat_type = 'AISLE' THEN 'EXIT_ROW'
        WHEN seat.`row_number` = 7 AND seat.seat_type IN ('WINDOW', 'AISLE') THEN 'EXTRA_LEGROOM'
        ELSE 'STANDARD'
    END,
    seat.additional_price = CASE
        WHEN seat.`row_number` <= 3 THEN 12.00
        WHEN seat.`row_number` = 10 AND seat.seat_type = 'AISLE' THEN 24.00
        WHEN seat.`row_number` = 7 AND seat.seat_type IN ('WINDOW', 'AISLE') THEN 18.00
        ELSE 0.00
    END
WHERE aircraft.registration_number = 'EI-DAA'
  AND NOT EXISTS (
      SELECT 1
      FROM booking_seats AS booked
      WHERE booked.aircraft_seat_id = seat.id
  );

-- Historical flights that have fully elapsed should no longer be marked as scheduled.
-- Booking/payment rows are preserved; only the operational status is corrected.
UPDATE flights
SET status = 'COMPLETED'
WHERE status = 'SCHEDULED'
  AND arrival_time < CURRENT_TIMESTAMP;

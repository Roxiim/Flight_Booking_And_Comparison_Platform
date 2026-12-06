-- V10: refundable demo fares (audit 01-customer, C-16).
--
-- Customers can book only a flight's single base ticket, so refundability must live on that base ticket.
-- 1. flight_schedules.refund_allowed: base tickets generated from a schedule copy this flag.
-- 2. Four fictional Lufthansa schedules (OTP<->CDG, OTP<->LHR) become refundable.
-- 3. Already-materialized future flights of those schedules, and the seeded OTP<->CDG / OTP<->LHR
--    itineraries, get a refundable base ticket -- but only fares that no booking uses yet, so the
--    cancellation rules of existing bookings never change.
--
-- Required before starting the application version that maps flight_schedules.refund_allowed
-- (Hibernate ddl-auto=validate). Fresh install: run it after recurring_schedules.sql.
-- A second run stops at the ALTER TABLE (duplicate column) before any UPDATE.

USE flight_booking_db;

SET @v10_previous_safe_updates = @@SQL_SAFE_UPDATES;
SET SQL_SAFE_UPDATES = 0;

ALTER TABLE flight_schedules
    ADD COLUMN refund_allowed BOOLEAN NOT NULL DEFAULT FALSE AFTER price_variation_percent;

UPDATE flight_schedules
SET refund_allowed = TRUE
WHERE schedule_key IN ('LH-OTP-CDG', 'LH-CDG-OTP', 'LH-OTP-LHR', 'LH-LHR-OTP');

-- Future flights already generated from refundable schedules.
UPDATE flight_fares ff
JOIN flights f ON f.id = ff.flight_id
JOIN flight_schedules s ON s.id = f.schedule_id
SET ff.refund_allowed = TRUE
WHERE s.refund_allowed = TRUE
  AND ff.base_ticket = TRUE
  AND f.departure_time > NOW()
  AND NOT EXISTS (SELECT 1 FROM booking_flights bf WHERE bf.fare_id = ff.id);

-- Seeded itineraries on the same routes (data.sql applies the same rule when it is re-run).
UPDATE flight_fares ff
JOIN flights f ON f.id = ff.flight_id
JOIN airports o ON o.id = f.origin_airport_id
JOIN airports d ON d.id = f.destination_airport_id
SET ff.refund_allowed = TRUE
WHERE f.seed_key LIKE 'DEMO-FLIGHT-%'
  AND ff.base_ticket = TRUE
  AND CONCAT(o.iata_code, '-', d.iata_code) IN ('OTP-CDG', 'CDG-OTP', 'OTP-LHR', 'LHR-OTP')
  AND NOT EXISTS (SELECT 1 FROM booking_flights bf WHERE bf.fare_id = ff.id);

SET SQL_SAFE_UPDATES = @v10_previous_safe_updates;

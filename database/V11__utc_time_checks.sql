-- =====================================================================
-- V11 — time checks on real instants instead of local wall times (audit 03: A-05 / DA-10)
--
-- Why: flights and flight_segments store LOCAL airport times. The old checks
-- CHECK (arrival_time > departure_time) compare times from two different time
-- zones, so a short westbound leg (OTP 10:00 -> CDG 09:30 local = 30 real minutes)
-- is rejected by the database. The application validates real instants
-- (AirportTime); since this version it also fills the *_utc columns on every
-- create/update, and the database checks the order of the UTC times.
--
-- What it does (in this order):
--   1. corrects the rows whose *_utc columns did not match their local time and
--      airport time zone (found on the copy of the real database, 2026-12-03);
--   2. lists the rows that would violate the new check (expected: none);
--   3. adds  chk_flight_segment_utc_times CHECK (arrival_time_utc > departure_time_utc)
--      on flight_segments. MySQL validates the existing rows here: if a row
--      violates it, the script stops BEFORE anything was removed;
--   4. removes the local-time checks from flights and flight_segments
--      (found by their expression, because the flights check has a generated name);
--   5. records the migration in app_data_fixes.
--
-- Safe to run again: every step checks the current state first. Rows with NULL
-- *_utc (seed rows from data.sql, flights created by older versions) stay NULL:
-- the check accepts NULL and the application does not read these columns.
--
-- Requires V3 (adds the *_utc columns). Run after a mysqldump. MySQL commits DDL
-- implicitly; if a step fails, read the message, do not delete anything, and
-- simply run the whole script again after fixing the cause.
-- =====================================================================

USE flight_booking_db;

-- ---------------------------------------------------------------------
-- 1. Incoherent rows (all on 2027-03-28, the EU switch to summer time; edge
--    effect of V9). Each update only applies while the row still holds the old
--    values, so it does nothing on other databases or on a second run.
-- ---------------------------------------------------------------------
START TRANSACTION;

-- 1a. Local time is right (it matches the schedule and the arrival); the UTC
--     departure used the winter offset (+02:00 instead of +03:00).
UPDATE flight_segments SET departure_time_utc = '2027-03-28 03:50:00'
 WHERE id = 8351 AND departure_time = '2027-03-28 06:50:00' AND departure_time_utc = '2027-03-28 04:50:00';
UPDATE flight_segments SET departure_time_utc = '2027-03-28 03:20:00'
 WHERE id = 8373 AND departure_time = '2027-03-28 06:20:00' AND departure_time_utc = '2027-03-28 04:20:00';
UPDATE flight_segments SET departure_time_utc = '2027-03-28 03:10:00'
 WHERE id = 8466 AND departure_time = '2027-03-28 06:10:00' AND departure_time_utc = '2027-03-28 04:10:00';
UPDATE flight_segments SET departure_time_utc = '2027-03-28 03:20:00'
 WHERE id = 8506 AND departure_time = '2027-03-28 06:20:00' AND departure_time_utc = '2027-03-28 04:20:00';
UPDATE flight_segments SET departure_time_utc = '2027-03-28 03:40:00'
 WHERE id = 8524 AND departure_time = '2027-03-28 06:40:00' AND departure_time_utc = '2027-03-28 04:40:00';

UPDATE flights SET departure_time_utc = '2027-03-28 03:50:00'
 WHERE id = 6491 AND departure_time = '2027-03-28 06:50:00' AND departure_time_utc = '2027-03-28 04:50:00';
UPDATE flights SET departure_time_utc = '2027-03-28 03:20:00'
 WHERE id = 6506 AND departure_time = '2027-03-28 06:20:00' AND departure_time_utc = '2027-03-28 04:20:00';
UPDATE flights SET departure_time_utc = '2027-03-28 03:10:00'
 WHERE id = 6568 AND departure_time = '2027-03-28 06:10:00' AND departure_time_utc = '2027-03-28 04:10:00';
UPDATE flights SET departure_time_utc = '2027-03-28 03:20:00'
 WHERE id = 6588 AND departure_time = '2027-03-28 06:20:00' AND departure_time_utc = '2027-03-28 04:20:00';
UPDATE flights SET departure_time_utc = '2027-03-28 03:40:00'
 WHERE id = 6598 AND departure_time = '2027-03-28 06:40:00' AND departure_time_utc = '2027-03-28 04:40:00';

-- 1b. Second leg FRA -> JFK of flight 6384: the UTC time is right (first-leg
--     arrival 23:35Z + 120 min layover = 01:35Z); the local departure is one hour
--     late. 01:35Z is 03:35 in Frankfurt (CEST). Skipped if the flight has bookings.
UPDATE flight_segments SET departure_time = '2027-03-28 03:35:00'
 WHERE id = 8238 AND flight_id = 6384 AND departure_time = '2027-03-28 04:35:00' AND departure_time_utc = '2027-03-28 01:35:00'
   AND NOT EXISTS (SELECT 1 FROM booking_flights bf WHERE bf.flight_id = 6384);

COMMIT;

-- ---------------------------------------------------------------------
-- 2. Rows that would violate the new check. Expected result: empty.
--    If rows appear, step 3 stops with error 3819 and nothing is removed.
-- ---------------------------------------------------------------------
SELECT s.id AS segment_id, s.flight_id, s.departure_time, s.arrival_time,
       s.departure_time_utc, s.arrival_time_utc
  FROM flight_segments s
 WHERE s.arrival_time_utc <= s.departure_time_utc;

-- ---------------------------------------------------------------------
-- 3. New check on the UTC times of every leg (added first, so a violation
--    stops the script while the old checks are still in place).
-- ---------------------------------------------------------------------
SET @v11_has_utc_check := (
    SELECT COUNT(*) FROM information_schema.TABLE_CONSTRAINTS
     WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'flight_segments'
       AND CONSTRAINT_NAME = 'chk_flight_segment_utc_times');
SET @v11_sql := IF(@v11_has_utc_check = 0,
    'ALTER TABLE flight_segments ADD CONSTRAINT chk_flight_segment_utc_times CHECK (arrival_time_utc > departure_time_utc)',
    'DO 0');
PREPARE v11_stmt FROM @v11_sql; EXECUTE v11_stmt; DEALLOCATE PREPARE v11_stmt;

-- ---------------------------------------------------------------------
-- 4. Remove the local-time checks (flights: generated name such as flights_chk_2;
--    flight_segments: chk_flight_segment_times).
-- ---------------------------------------------------------------------
SET @v11_drops := (
    SELECT GROUP_CONCAT(CONCAT('DROP CHECK `', cc.CONSTRAINT_NAME, '`') SEPARATOR ', ')
      FROM information_schema.CHECK_CONSTRAINTS cc
      JOIN information_schema.TABLE_CONSTRAINTS tc
        ON tc.CONSTRAINT_SCHEMA = cc.CONSTRAINT_SCHEMA AND tc.CONSTRAINT_NAME = cc.CONSTRAINT_NAME
     WHERE cc.CONSTRAINT_SCHEMA = DATABASE() AND tc.TABLE_NAME = 'flights' AND tc.CONSTRAINT_TYPE = 'CHECK'
       AND REPLACE(cc.CHECK_CLAUSE, ' ', '') = '(`arrival_time`>`departure_time`)');
SET @v11_sql := IF(@v11_drops IS NULL, 'DO 0', CONCAT('ALTER TABLE flights ', @v11_drops));
PREPARE v11_stmt FROM @v11_sql; EXECUTE v11_stmt; DEALLOCATE PREPARE v11_stmt;

SET @v11_drops := (
    SELECT GROUP_CONCAT(CONCAT('DROP CHECK `', cc.CONSTRAINT_NAME, '`') SEPARATOR ', ')
      FROM information_schema.CHECK_CONSTRAINTS cc
      JOIN information_schema.TABLE_CONSTRAINTS tc
        ON tc.CONSTRAINT_SCHEMA = cc.CONSTRAINT_SCHEMA AND tc.CONSTRAINT_NAME = cc.CONSTRAINT_NAME
     WHERE cc.CONSTRAINT_SCHEMA = DATABASE() AND tc.TABLE_NAME = 'flight_segments' AND tc.CONSTRAINT_TYPE = 'CHECK'
       AND REPLACE(cc.CHECK_CLAUSE, ' ', '') = '(`arrival_time`>`departure_time`)');
SET @v11_sql := IF(@v11_drops IS NULL, 'DO 0', CONCAT('ALTER TABLE flight_segments ', @v11_drops));
PREPARE v11_stmt FROM @v11_sql; EXECUTE v11_stmt; DEALLOCATE PREPARE v11_stmt;

-- ---------------------------------------------------------------------
-- 5. Record the migration.
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS app_data_fixes (
    name VARCHAR(100) PRIMARY KEY,
    applied_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);
INSERT IGNORE INTO app_data_fixes (name) VALUES ('V11_utc_time_checks');

-- Result: the time checks now present on both tables (expected: only
-- chk_flight_segment_utc_times among the time checks).
SELECT tc.TABLE_NAME, cc.CONSTRAINT_NAME, cc.CHECK_CLAUSE
  FROM information_schema.CHECK_CONSTRAINTS cc
  JOIN information_schema.TABLE_CONSTRAINTS tc
    ON tc.CONSTRAINT_SCHEMA = cc.CONSTRAINT_SCHEMA AND tc.CONSTRAINT_NAME = cc.CONSTRAINT_NAME
 WHERE cc.CONSTRAINT_SCHEMA = DATABASE() AND tc.TABLE_NAME IN ('flights', 'flight_segments')
 ORDER BY tc.TABLE_NAME, cc.CONSTRAINT_NAME;

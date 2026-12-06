-- V9: correct DATETIME values that the application wrote before the C-01 fix (audit 01-customer).
--
-- Before the fix, Hibernate passed LocalDateTime values through java.sql.Timestamp and Connector/J
-- (serverTimezone=UTC) converted them from the JVM time zone (Europe/Bucharest) to UTC. Every value
-- written by the application is therefore stored 2 hours early in winter and 3 hours early in summer.
-- Values written by SQL scripts (schema/data/seed) are correct and are NOT touched.
--
-- This script turns the stored UTC value back into Europe/Bucharest wall time, i.e.
-- CONVERT_TZ(value, '+00:00', 'Europe/Bucharest'), computed with the EU summer-time rule
-- (last Sunday of March 01:00 UTC to last Sunday of October 01:00 UTC), so it does not need the
-- MySQL time-zone tables (CONVERT_TZ returns NULL on this server).
--
-- RUN EXACTLY ONCE, with the application stopped, BEFORE starting the fixed application
-- (spring.jpa.properties.hibernate.type.java_time_use_direct_jdbc=true). Values written by the
-- fixed application are already correct and must not be shifted again.
-- Take a backup first (mysqldump). A second run stops at the guard INSERT below (duplicate key),
-- before any UPDATE. Not needed on a fresh install: schema.sql already records this fix as applied.
--
-- Scope:
--   * flights created by the application: generated from schedules, or created by an admin
--     (schedule_id IS NOT NULL -- their seed_key is 'SCHED-...' -- OR (seed_key IS NULL AND itinerary_complete = TRUE)),
--     with their segments
--   * bookings.created_at, bookings.expires_at, payments.payment_date (only the application writes them)
-- Out of scope (cannot tell SQL-written from application-written rows): users/airlines audit timestamps,
-- and seeded flights later edited from the admin UI (re-running data.sql restores those).

USE flight_booking_db;

-- MySQL Workbench enables safe-update mode by default; this script filters by flags, not keys.
SET @v9_previous_safe_updates = @@SQL_SAFE_UPDATES;
SET SQL_SAFE_UPDATES = 0;

CREATE TABLE IF NOT EXISTS app_data_fixes (
    name VARCHAR(100) PRIMARY KEY,
    applied_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Guard: fails with a duplicate-key error if V9 has already been applied.
INSERT INTO app_data_fixes (name) VALUES ('V9_jvm_timezone_shift');

-- EU summer-time windows in UTC, 2015-2044.
CREATE TABLE v9_tz_summer_windows (
    year_value INT PRIMARY KEY,
    starts_utc DATETIME NOT NULL,
    ends_utc DATETIME NOT NULL
);

INSERT INTO v9_tz_summer_windows (year_value, starts_utc, ends_utc)
SELECT y,
       TIMESTAMP(DATE_SUB(LAST_DAY(MAKEDATE(y, 1) + INTERVAL 2 MONTH),
                          INTERVAL DAYOFWEEK(LAST_DAY(MAKEDATE(y, 1) + INTERVAL 2 MONTH)) - 1 DAY), '01:00:00'),
       TIMESTAMP(DATE_SUB(LAST_DAY(MAKEDATE(y, 1) + INTERVAL 9 MONTH),
                          INTERVAL DAYOFWEEK(LAST_DAY(MAKEDATE(y, 1) + INTERVAL 9 MONTH)) - 1 DAY), '01:00:00')
FROM (SELECT 2015 + tens.n * 10 + units.n AS y
      FROM (SELECT 0 AS n UNION ALL SELECT 1 UNION ALL SELECT 2) tens
      CROSS JOIN (SELECT 0 AS n UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4
                  UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9) units) years;

-- Flights written by the application.
UPDATE flights f
SET f.departure_time     = f.departure_time     + INTERVAL IF(EXISTS (SELECT 1 FROM v9_tz_summer_windows w WHERE f.departure_time     >= w.starts_utc AND f.departure_time     < w.ends_utc), 3, 2) HOUR,
    f.arrival_time       = f.arrival_time       + INTERVAL IF(EXISTS (SELECT 1 FROM v9_tz_summer_windows w WHERE f.arrival_time       >= w.starts_utc AND f.arrival_time       < w.ends_utc), 3, 2) HOUR,
    f.departure_time_utc = f.departure_time_utc + INTERVAL IF(EXISTS (SELECT 1 FROM v9_tz_summer_windows w WHERE f.departure_time_utc >= w.starts_utc AND f.departure_time_utc < w.ends_utc), 3, 2) HOUR,
    f.arrival_time_utc   = f.arrival_time_utc   + INTERVAL IF(EXISTS (SELECT 1 FROM v9_tz_summer_windows w WHERE f.arrival_time_utc   >= w.starts_utc AND f.arrival_time_utc   < w.ends_utc), 3, 2) HOUR,
    f.generated_at       = f.generated_at       + INTERVAL IF(EXISTS (SELECT 1 FROM v9_tz_summer_windows w WHERE f.generated_at       >= w.starts_utc AND f.generated_at       < w.ends_utc), 3, 2) HOUR
WHERE f.schedule_id IS NOT NULL
   OR (f.seed_key IS NULL AND f.itinerary_complete = TRUE);

-- Their segments.
UPDATE flight_segments s
JOIN flights f ON f.id = s.flight_id
SET s.departure_time     = s.departure_time     + INTERVAL IF(EXISTS (SELECT 1 FROM v9_tz_summer_windows w WHERE s.departure_time     >= w.starts_utc AND s.departure_time     < w.ends_utc), 3, 2) HOUR,
    s.arrival_time       = s.arrival_time       + INTERVAL IF(EXISTS (SELECT 1 FROM v9_tz_summer_windows w WHERE s.arrival_time       >= w.starts_utc AND s.arrival_time       < w.ends_utc), 3, 2) HOUR,
    s.departure_time_utc = s.departure_time_utc + INTERVAL IF(EXISTS (SELECT 1 FROM v9_tz_summer_windows w WHERE s.departure_time_utc >= w.starts_utc AND s.departure_time_utc < w.ends_utc), 3, 2) HOUR,
    s.arrival_time_utc   = s.arrival_time_utc   + INTERVAL IF(EXISTS (SELECT 1 FROM v9_tz_summer_windows w WHERE s.arrival_time_utc   >= w.starts_utc AND s.arrival_time_utc   < w.ends_utc), 3, 2) HOUR
WHERE f.schedule_id IS NOT NULL
   OR (f.seed_key IS NULL AND f.itinerary_complete = TRUE);

-- Bookings and payments (only the application writes these columns).
UPDATE bookings b
SET b.created_at = b.created_at + INTERVAL IF(EXISTS (SELECT 1 FROM v9_tz_summer_windows w WHERE b.created_at >= w.starts_utc AND b.created_at < w.ends_utc), 3, 2) HOUR,
    b.expires_at = b.expires_at + INTERVAL IF(EXISTS (SELECT 1 FROM v9_tz_summer_windows w WHERE b.expires_at >= w.starts_utc AND b.expires_at < w.ends_utc), 3, 2) HOUR
WHERE b.id > 0;

UPDATE payments p
SET p.payment_date = p.payment_date + INTERVAL IF(EXISTS (SELECT 1 FROM v9_tz_summer_windows w WHERE p.payment_date >= w.starts_utc AND p.payment_date < w.ends_utc), 3, 2) HOUR
WHERE p.id > 0;

DROP TABLE v9_tz_summer_windows;
SET SQL_SAFE_UPDATES = @v9_previous_safe_updates;

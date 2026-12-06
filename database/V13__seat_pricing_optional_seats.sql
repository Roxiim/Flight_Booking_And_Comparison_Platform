-- =====================================================================
-- V13 — check-in phase 1: priced, optional seats (docs/features/checkin-design.md)
--
-- What it adds (nothing is removed; existing bookings keep their prices):
--   aircraft.standard_seat_price  EUR price of a STANDARD seat on the aircraft (D-CI-2).
--                                 A seat costs standard_seat_price + aircraft_seats.additional_price
--                                 (the existing surcharge). Backfill: 10.00 on 3-4-3 wide-bodies
--                                 (aisles C,G or A350/787), 8.00 on every other aircraft.
--   addons.code                   stable business code of a system add-on, UNIQUE, NULL for the rest.
--                                 Backfill: 'PRIORITY_BOARDING' on the Priority boarding add-on.
--   airports.country_code         ISO-3166 alpha-2 code; decides whether a segment is international.
--                                 Backfill from the 13 country names in use. Airports still without
--                                 a code are listed at the end and treated as international.
--   booking_flights.cabin_class   cabin of the passengers of a direction who have no seat yet;
--                                 every existing row becomes ECONOMY (all of them have seats today).
--
-- Booked seats (booking_seats.seat_price) are snapshots and are NOT recalculated.
-- Safe to run again: every column, key and check is added only if it is missing, and the backfills
-- run only when their column is created (a later price set by an airline admin is never overwritten).
-- Requires V3 (aircraft.aisle_after_columns, addons.addon_type) and V12. Run after a mysqldump.
-- =====================================================================

USE flight_booking_db;

-- 1. aircraft.standard_seat_price (+ backfill only when the column is created)
SET @v13_missing := (SELECT COUNT(*) = 0 FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aircraft' AND COLUMN_NAME = 'standard_seat_price');
SET @v13_sql := IF(@v13_missing,
    'ALTER TABLE aircraft ADD COLUMN standard_seat_price DECIMAL(10,2) NOT NULL DEFAULT 8.00 AFTER aisle_after_columns',
    'DO 0');
PREPARE v13_stmt FROM @v13_sql; EXECUTE v13_stmt; DEALLOCATE PREPARE v13_stmt;
SET @v13_sql := IF(@v13_missing,
    'UPDATE aircraft SET standard_seat_price = CASE WHEN aisle_after_columns = ''C,G'' OR model LIKE ''%A350%'' OR model LIKE ''%787%'' THEN 10.00 ELSE 8.00 END',
    'DO 0');
PREPARE v13_stmt FROM @v13_sql; EXECUTE v13_stmt; DEALLOCATE PREPARE v13_stmt;

SET @v13_missing := (SELECT COUNT(*) = 0 FROM information_schema.TABLE_CONSTRAINTS
    WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'aircraft' AND CONSTRAINT_NAME = 'chk_aircraft_standard_seat_price');
SET @v13_sql := IF(@v13_missing,
    'ALTER TABLE aircraft ADD CONSTRAINT chk_aircraft_standard_seat_price CHECK (standard_seat_price >= 0)',
    'DO 0');
PREPARE v13_stmt FROM @v13_sql; EXECUTE v13_stmt; DEALLOCATE PREPARE v13_stmt;

-- 2. addons.code (UNIQUE; NULL allowed many times)
SET @v13_missing := (SELECT COUNT(*) = 0 FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'addons' AND COLUMN_NAME = 'code');
SET @v13_sql := IF(@v13_missing,
    'ALTER TABLE addons ADD COLUMN code VARCHAR(40) NULL AFTER seed_key',
    'DO 0');
PREPARE v13_stmt FROM @v13_sql; EXECUTE v13_stmt; DEALLOCATE PREPARE v13_stmt;

SET @v13_missing := (SELECT COUNT(*) = 0 FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'addons' AND INDEX_NAME = 'uk_addons_code');
SET @v13_sql := IF(@v13_missing,
    'ALTER TABLE addons ADD CONSTRAINT uk_addons_code UNIQUE (code)',
    'DO 0');
PREPARE v13_stmt FROM @v13_sql; EXECUTE v13_stmt; DEALLOCATE PREPARE v13_stmt;

-- Mark Priority boarding: by its seed key first, otherwise by its name; never a second time.
SET @v13_has_priority := (SELECT COUNT(*) FROM addons WHERE code = 'PRIORITY_BOARDING');
UPDATE addons SET code = 'PRIORITY_BOARDING'
 WHERE @v13_has_priority = 0 AND code IS NULL AND seed_key = 'DEMO-ADDON-PRIORITY';
SET @v13_has_priority := (SELECT COUNT(*) FROM addons WHERE code = 'PRIORITY_BOARDING');
UPDATE addons SET code = 'PRIORITY_BOARDING'
 WHERE @v13_has_priority = 0 AND code IS NULL AND LOWER(TRIM(name)) = 'priority boarding'
 ORDER BY id LIMIT 1;

-- 3. airports.country_code (+ backfill of the known country names; existing codes are kept)
SET @v13_missing := (SELECT COUNT(*) = 0 FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'airports' AND COLUMN_NAME = 'country_code');
SET @v13_sql := IF(@v13_missing,
    'ALTER TABLE airports ADD COLUMN country_code CHAR(2) NULL AFTER country',
    'DO 0');
PREPARE v13_stmt FROM @v13_sql; EXECUTE v13_stmt; DEALLOCATE PREPARE v13_stmt;

UPDATE airports SET country_code = CASE LOWER(TRIM(country))
        WHEN 'romania' THEN 'RO'
        WHEN 'united kingdom' THEN 'GB'
        WHEN 'france' THEN 'FR'
        WHEN 'germany' THEN 'DE'
        WHEN 'netherlands' THEN 'NL'
        WHEN 'italy' THEN 'IT'
        WHEN 'spain' THEN 'ES'
        WHEN 'united states' THEN 'US'
        WHEN 'united arab emirates' THEN 'AE'
        WHEN 'türkiye' THEN 'TR'
        WHEN 'turkey' THEN 'TR'
        WHEN 'greece' THEN 'GR'
        WHEN 'austria' THEN 'AT'
        WHEN 'belgium' THEN 'BE'
    END
 WHERE country_code IS NULL
   AND LOWER(TRIM(country)) IN ('romania', 'united kingdom', 'france', 'germany', 'netherlands', 'italy', 'spain',
        'united states', 'united arab emirates', 'türkiye', 'turkey', 'greece', 'austria', 'belgium');

-- 4. booking_flights.cabin_class (existing rows: ECONOMY)
SET @v13_missing := (SELECT COUNT(*) = 0 FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'booking_flights' AND COLUMN_NAME = 'cabin_class');
SET @v13_sql := IF(@v13_missing,
    'ALTER TABLE booking_flights ADD COLUMN cabin_class ENUM(''ECONOMY'',''PREMIUM_ECONOMY'',''BUSINESS'',''FIRST'') NOT NULL DEFAULT ''ECONOMY'' AFTER price_at_booking',
    'DO 0');
PREPARE v13_stmt FROM @v13_sql; EXECUTE v13_stmt; DEALLOCATE PREPARE v13_stmt;

-- 5. Record the migration.
CREATE TABLE IF NOT EXISTS app_data_fixes (
    name VARCHAR(100) PRIMARY KEY,
    applied_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);
INSERT IGNORE INTO app_data_fixes (name) VALUES ('V13_seat_pricing_optional_seats');

-- Result 1: the new columns (expected: 4 rows).
SELECT TABLE_NAME, COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE()
   AND ((TABLE_NAME = 'aircraft' AND COLUMN_NAME = 'standard_seat_price')
     OR (TABLE_NAME = 'addons' AND COLUMN_NAME = 'code')
     OR (TABLE_NAME = 'airports' AND COLUMN_NAME = 'country_code')
     OR (TABLE_NAME = 'booking_flights' AND COLUMN_NAME = 'cabin_class'))
 ORDER BY TABLE_NAME, COLUMN_NAME;

-- Result 2: standard seat price per aircraft.
SELECT id, model, aisle_after_columns, standard_seat_price FROM aircraft ORDER BY id;

-- Result 3: system add-ons (expected: Priority boarding with PRIORITY_BOARDING).
SELECT id, name, seed_key, code FROM addons WHERE code IS NOT NULL;

-- Result 4: airports still without a country code (expected: none; set them in Platform Admin → Airports).
SELECT id, iata_code, name, country FROM airports WHERE country_code IS NULL ORDER BY iata_code;

-- =====================================================================
-- V12 — recurring schedules managed by the airline admin (audit 03: M-3 / D12)
--
-- What it adds (nothing is removed or rewritten):
--   flight_schedules.created_by_user_id  who created the schedule from the admin screen
--                                        (NULL for the seeded schedules); FK to users
--   flight_schedules.version             optimistic lock: two admins editing the same
--                                        schedule cannot overwrite each other
--   flights.schedule_detached            TRUE once an admin edits a generated flight by
--                                        hand; schedule changes never touch it again
--
-- flight_schedules.updated_at already exists (V3) and is now filled by the application too.
--
-- Safe to run again: every column, key and index is added only if it is missing.
-- Requires V3 (creates flight_schedules and flights.schedule_id). Run after a mysqldump.
-- =====================================================================

USE flight_booking_db;

-- 1. flight_schedules.created_by_user_id
SET @v12_missing := (SELECT COUNT(*) = 0 FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'flight_schedules' AND COLUMN_NAME = 'created_by_user_id');
SET @v12_sql := IF(@v12_missing,
    'ALTER TABLE flight_schedules ADD COLUMN created_by_user_id BIGINT NULL AFTER schedule_key',
    'DO 0');
PREPARE v12_stmt FROM @v12_sql; EXECUTE v12_stmt; DEALLOCATE PREPARE v12_stmt;

SET @v12_missing := (SELECT COUNT(*) = 0 FROM information_schema.TABLE_CONSTRAINTS
    WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'flight_schedules' AND CONSTRAINT_NAME = 'fk_schedule_created_by');
SET @v12_sql := IF(@v12_missing,
    'ALTER TABLE flight_schedules ADD CONSTRAINT fk_schedule_created_by FOREIGN KEY (created_by_user_id) REFERENCES users(id) ON DELETE SET NULL',
    'DO 0');
PREPARE v12_stmt FROM @v12_sql; EXECUTE v12_stmt; DEALLOCATE PREPARE v12_stmt;

-- 2. flight_schedules.version (existing rows start at 0)
SET @v12_missing := (SELECT COUNT(*) = 0 FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'flight_schedules' AND COLUMN_NAME = 'version');
SET @v12_sql := IF(@v12_missing,
    'ALTER TABLE flight_schedules ADD COLUMN version BIGINT NOT NULL DEFAULT 0',
    'DO 0');
PREPARE v12_stmt FROM @v12_sql; EXECUTE v12_stmt; DEALLOCATE PREPARE v12_stmt;

-- 3. Index for the admin list (airline + active).
SET @v12_missing := (SELECT COUNT(*) = 0 FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'flight_schedules' AND INDEX_NAME = 'idx_flight_schedules_airline');
SET @v12_sql := IF(@v12_missing,
    'CREATE INDEX idx_flight_schedules_airline ON flight_schedules (airline_id, active)',
    'DO 0');
PREPARE v12_stmt FROM @v12_sql; EXECUTE v12_stmt; DEALLOCATE PREPARE v12_stmt;

-- 4. flights.schedule_detached (existing flights: not detached)
SET @v12_missing := (SELECT COUNT(*) = 0 FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'flights' AND COLUMN_NAME = 'schedule_detached');
SET @v12_sql := IF(@v12_missing,
    'ALTER TABLE flights ADD COLUMN schedule_detached BOOLEAN NOT NULL DEFAULT FALSE AFTER schedule_date',
    'DO 0');
PREPARE v12_stmt FROM @v12_sql; EXECUTE v12_stmt; DEALLOCATE PREPARE v12_stmt;

-- 5. Record the migration.
CREATE TABLE IF NOT EXISTS app_data_fixes (
    name VARCHAR(100) PRIMARY KEY,
    applied_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);
INSERT IGNORE INTO app_data_fixes (name) VALUES ('V12_schedule_management');

-- Result: the new columns (expected: 3 rows).
SELECT TABLE_NAME, COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE()
   AND ((TABLE_NAME = 'flight_schedules' AND COLUMN_NAME IN ('created_by_user_id', 'version'))
     OR (TABLE_NAME = 'flights' AND COLUMN_NAME = 'schedule_detached'))
 ORDER BY TABLE_NAME, COLUMN_NAME;

-- =====================================================================
-- V14 — check-in phase 2: online check-in (docs/features/checkin-design.md)
--
-- What it adds (nothing is removed; existing bookings, seats and payments are not changed):
--   checkins               one check-in per booking direction (booking_flights row), with the
--                          session expiry, the declarations and an optimistic-lock version.
--   checkin_passengers     confirmed details and the travel document (international trips only).
--   checkin_orders         the extras cart of a check-in (DRAFT -> PAID/FAILED/DISCARDED/REFUNDED).
--   checkin_order_items    the cart lines: a seat (segment + aircraft seat) or an add-on (+ quantity).
--   boarding_passes        saved boarding passes: group, sequence, boarding time, seat snapshot, token.
--   booking_seats.status / held_until / source / checkin_order_item_id
--                          a seat in a check-in cart is HELD until held_until; every existing row is
--                          ASSIGNED with source BOOKING (the defaults).
--   booking_addons.checkin_order_id, payments.checkin_order_id
--                          add-ons and payments bought at check-in point to their order; NULL for
--                          everything bought with the booking (all existing rows).
--   flight_segments.gate   gate set by the airline; NULL = the app shows a simulated gate.
--
-- Safe to run again: tables are created only if missing, every column, key and index only if missing.
-- Requires V13 (and therefore V3, V12). Run after a mysqldump.
-- =====================================================================

USE flight_booking_db;

-- 1. New tables
CREATE TABLE IF NOT EXISTS checkins (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    booking_id BIGINT NOT NULL,
    booking_flight_id BIGINT NOT NULL,
    status ENUM('IN_PROGRESS','COMPLETED','ABANDONED','VOID') NOT NULL,
    started_by_user_id BIGINT NOT NULL,
    started_at DATETIME(6) NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    completed_at DATETIME(6) NULL,
    dangerous_goods_declared_at DATETIME(6) NULL,
    terms_accepted_at DATETIME(6) NULL,
    no_refund_acknowledged_at DATETIME(6) NULL,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uk_checkins_booking_flight UNIQUE (booking_flight_id),
    CONSTRAINT fk_checkins_booking FOREIGN KEY (booking_id) REFERENCES bookings(id),
    CONSTRAINT fk_checkins_booking_flight FOREIGN KEY (booking_flight_id) REFERENCES booking_flights(id),
    CONSTRAINT fk_checkins_started_by FOREIGN KEY (started_by_user_id) REFERENCES users(id),
    INDEX idx_checkins_status_expires (status, expires_at)
);

CREATE TABLE IF NOT EXISTS checkin_passengers (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    checkin_id BIGINT NOT NULL,
    passenger_id BIGINT NOT NULL,
    details_confirmed_at DATETIME(6) NULL,
    document_type ENUM('PASSPORT','NATIONAL_ID') NULL,
    document_number VARCHAR(30) NULL,
    nationality CHAR(2) NULL,
    issuing_country CHAR(2) NULL,
    document_expiry DATE NULL,
    CONSTRAINT uk_checkin_passenger UNIQUE (checkin_id, passenger_id),
    CONSTRAINT fk_checkin_passengers_checkin FOREIGN KEY (checkin_id) REFERENCES checkins(id),
    CONSTRAINT fk_checkin_passengers_passenger FOREIGN KEY (passenger_id) REFERENCES passengers(id)
);

CREATE TABLE IF NOT EXISTS checkin_orders (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    checkin_id BIGINT NOT NULL,
    status ENUM('DRAFT','PAID','FAILED','DISCARDED','REFUNDED') NOT NULL,
    total_amount DECIMAL(10,2) NOT NULL DEFAULT 0,
    currency CHAR(3) NOT NULL DEFAULT 'EUR',
    holds_expire_at DATETIME(6) NULL,
    idempotency_key VARCHAR(64) NULL,
    created_at DATETIME(6) NOT NULL,
    paid_at DATETIME(6) NULL,
    CONSTRAINT uk_checkin_orders_idempotency_key UNIQUE (idempotency_key),
    CONSTRAINT fk_checkin_orders_checkin FOREIGN KEY (checkin_id) REFERENCES checkins(id),
    CONSTRAINT chk_checkin_orders_total CHECK (total_amount >= 0),
    INDEX idx_checkin_orders_status_holds (status, holds_expire_at)
);

CREATE TABLE IF NOT EXISTS checkin_order_items (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    order_id BIGINT NOT NULL,
    passenger_id BIGINT NOT NULL,
    kind ENUM('SEAT','ADDON') NOT NULL,
    flight_segment_id BIGINT NULL,
    aircraft_seat_id BIGINT NULL,
    addon_id BIGINT NULL,
    quantity INT NOT NULL DEFAULT 1,
    unit_price DECIMAL(10,2) NOT NULL,
    amount DECIMAL(10,2) NOT NULL,
    CONSTRAINT fk_checkin_order_items_order FOREIGN KEY (order_id) REFERENCES checkin_orders(id),
    CONSTRAINT fk_checkin_order_items_passenger FOREIGN KEY (passenger_id) REFERENCES passengers(id),
    CONSTRAINT fk_checkin_order_items_segment FOREIGN KEY (flight_segment_id) REFERENCES flight_segments(id),
    CONSTRAINT fk_checkin_order_items_seat FOREIGN KEY (aircraft_seat_id) REFERENCES aircraft_seats(id),
    CONSTRAINT fk_checkin_order_items_addon FOREIGN KEY (addon_id) REFERENCES addons(id),
    CONSTRAINT chk_checkin_order_items_quantity CHECK (quantity > 0),
    CONSTRAINT chk_checkin_order_items_prices CHECK (unit_price >= 0 AND amount >= 0),
    CONSTRAINT chk_checkin_order_items_kind CHECK (
        (kind = 'SEAT' AND flight_segment_id IS NOT NULL AND aircraft_seat_id IS NOT NULL AND addon_id IS NULL)
     OR (kind = 'ADDON' AND addon_id IS NOT NULL AND aircraft_seat_id IS NULL))
);

CREATE TABLE IF NOT EXISTS boarding_passes (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    checkin_id BIGINT NOT NULL,
    passenger_id BIGINT NOT NULL,
    flight_segment_id BIGINT NOT NULL,
    booking_seat_id BIGINT NULL,
    seat_number VARCHAR(10) NOT NULL,
    boarding_group INT NOT NULL,
    sequence_number INT NOT NULL,
    boarding_time DATETIME(6) NOT NULL,
    status ENUM('VALID','VOID') NOT NULL,
    token VARCHAR(32) NOT NULL,
    issued_at DATETIME(6) NOT NULL,
    CONSTRAINT uk_boarding_pass_passenger_segment UNIQUE (passenger_id, flight_segment_id),
    CONSTRAINT uk_boarding_pass_segment_sequence UNIQUE (flight_segment_id, sequence_number),
    CONSTRAINT uk_boarding_passes_token UNIQUE (token),
    CONSTRAINT fk_boarding_passes_checkin FOREIGN KEY (checkin_id) REFERENCES checkins(id),
    CONSTRAINT fk_boarding_passes_passenger FOREIGN KEY (passenger_id) REFERENCES passengers(id),
    CONSTRAINT fk_boarding_passes_segment FOREIGN KEY (flight_segment_id) REFERENCES flight_segments(id),
    CONSTRAINT fk_boarding_passes_booking_seat FOREIGN KEY (booking_seat_id) REFERENCES booking_seats(id),
    CONSTRAINT chk_boarding_passes_group CHECK (boarding_group IN (1, 2)),
    CONSTRAINT chk_boarding_passes_sequence CHECK (sequence_number > 0)
);

-- 2. booking_seats: status, held_until, source, checkin_order_item_id (existing rows: ASSIGNED / BOOKING)
SET @v14_sql := IF((SELECT COUNT(*) = 0 FROM information_schema.COLUMNS
        WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'booking_seats' AND COLUMN_NAME = 'status'),
    'ALTER TABLE booking_seats ADD COLUMN status ENUM(''HELD'',''ASSIGNED'') NOT NULL DEFAULT ''ASSIGNED'' AFTER seat_price',
    'DO 0');
PREPARE v14_stmt FROM @v14_sql; EXECUTE v14_stmt; DEALLOCATE PREPARE v14_stmt;

SET @v14_sql := IF((SELECT COUNT(*) = 0 FROM information_schema.COLUMNS
        WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'booking_seats' AND COLUMN_NAME = 'held_until'),
    'ALTER TABLE booking_seats ADD COLUMN held_until DATETIME(6) NULL AFTER status',
    'DO 0');
PREPARE v14_stmt FROM @v14_sql; EXECUTE v14_stmt; DEALLOCATE PREPARE v14_stmt;

SET @v14_sql := IF((SELECT COUNT(*) = 0 FROM information_schema.COLUMNS
        WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'booking_seats' AND COLUMN_NAME = 'source'),
    'ALTER TABLE booking_seats ADD COLUMN source ENUM(''BOOKING'',''CHECKIN_PAID'',''CHECKIN_PRIORITY'',''CHECKIN_AUTO'') NOT NULL DEFAULT ''BOOKING'' AFTER held_until',
    'DO 0');
PREPARE v14_stmt FROM @v14_sql; EXECUTE v14_stmt; DEALLOCATE PREPARE v14_stmt;

SET @v14_sql := IF((SELECT COUNT(*) = 0 FROM information_schema.COLUMNS
        WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'booking_seats' AND COLUMN_NAME = 'checkin_order_item_id'),
    'ALTER TABLE booking_seats ADD COLUMN checkin_order_item_id BIGINT NULL AFTER source',
    'DO 0');
PREPARE v14_stmt FROM @v14_sql; EXECUTE v14_stmt; DEALLOCATE PREPARE v14_stmt;

SET @v14_sql := IF((SELECT COUNT(*) = 0 FROM information_schema.TABLE_CONSTRAINTS
        WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'booking_seats' AND CONSTRAINT_NAME = 'fk_booking_seats_checkin_order_item'),
    'ALTER TABLE booking_seats ADD CONSTRAINT fk_booking_seats_checkin_order_item FOREIGN KEY (checkin_order_item_id) REFERENCES checkin_order_items(id)',
    'DO 0');
PREPARE v14_stmt FROM @v14_sql; EXECUTE v14_stmt; DEALLOCATE PREPARE v14_stmt;

SET @v14_sql := IF((SELECT COUNT(*) = 0 FROM information_schema.STATISTICS
        WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'booking_seats' AND INDEX_NAME = 'idx_booking_seats_status_held_until'),
    'CREATE INDEX idx_booking_seats_status_held_until ON booking_seats (status, held_until)',
    'DO 0');
PREPARE v14_stmt FROM @v14_sql; EXECUTE v14_stmt; DEALLOCATE PREPARE v14_stmt;

-- 3. booking_addons.checkin_order_id
SET @v14_sql := IF((SELECT COUNT(*) = 0 FROM information_schema.COLUMNS
        WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'booking_addons' AND COLUMN_NAME = 'checkin_order_id'),
    'ALTER TABLE booking_addons ADD COLUMN checkin_order_id BIGINT NULL',
    'DO 0');
PREPARE v14_stmt FROM @v14_sql; EXECUTE v14_stmt; DEALLOCATE PREPARE v14_stmt;

SET @v14_sql := IF((SELECT COUNT(*) = 0 FROM information_schema.TABLE_CONSTRAINTS
        WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'booking_addons' AND CONSTRAINT_NAME = 'fk_booking_addons_checkin_order'),
    'ALTER TABLE booking_addons ADD CONSTRAINT fk_booking_addons_checkin_order FOREIGN KEY (checkin_order_id) REFERENCES checkin_orders(id)',
    'DO 0');
PREPARE v14_stmt FROM @v14_sql; EXECUTE v14_stmt; DEALLOCATE PREPARE v14_stmt;

-- 4. payments.checkin_order_id
SET @v14_sql := IF((SELECT COUNT(*) = 0 FROM information_schema.COLUMNS
        WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'payments' AND COLUMN_NAME = 'checkin_order_id'),
    'ALTER TABLE payments ADD COLUMN checkin_order_id BIGINT NULL',
    'DO 0');
PREPARE v14_stmt FROM @v14_sql; EXECUTE v14_stmt; DEALLOCATE PREPARE v14_stmt;

SET @v14_sql := IF((SELECT COUNT(*) = 0 FROM information_schema.TABLE_CONSTRAINTS
        WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'payments' AND CONSTRAINT_NAME = 'fk_payments_checkin_order'),
    'ALTER TABLE payments ADD CONSTRAINT fk_payments_checkin_order FOREIGN KEY (checkin_order_id) REFERENCES checkin_orders(id)',
    'DO 0');
PREPARE v14_stmt FROM @v14_sql; EXECUTE v14_stmt; DEALLOCATE PREPARE v14_stmt;

-- 5. flight_segments.gate
SET @v14_sql := IF((SELECT COUNT(*) = 0 FROM information_schema.COLUMNS
        WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'flight_segments' AND COLUMN_NAME = 'gate'),
    'ALTER TABLE flight_segments ADD COLUMN gate VARCHAR(8) NULL',
    'DO 0');
PREPARE v14_stmt FROM @v14_sql; EXECUTE v14_stmt; DEALLOCATE PREPARE v14_stmt;

-- 6. Record the migration.
CREATE TABLE IF NOT EXISTS app_data_fixes (
    name VARCHAR(100) PRIMARY KEY,
    applied_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);
INSERT IGNORE INTO app_data_fixes (name) VALUES ('V14_online_checkin');

-- Result 1: the new tables (expected: 5 rows).
SELECT TABLE_NAME FROM information_schema.TABLES
 WHERE TABLE_SCHEMA = DATABASE()
   AND TABLE_NAME IN ('checkins','checkin_passengers','checkin_orders','checkin_order_items','boarding_passes')
 ORDER BY TABLE_NAME;

-- Result 2: the new columns on existing tables (expected: 7 rows).
SELECT TABLE_NAME, COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE()
   AND ((TABLE_NAME = 'booking_seats' AND COLUMN_NAME IN ('status','held_until','source','checkin_order_item_id'))
     OR (TABLE_NAME = 'booking_addons' AND COLUMN_NAME = 'checkin_order_id')
     OR (TABLE_NAME = 'payments' AND COLUMN_NAME = 'checkin_order_id')
     OR (TABLE_NAME = 'flight_segments' AND COLUMN_NAME = 'gate'))
 ORDER BY TABLE_NAME, COLUMN_NAME;

-- Result 3: existing seats are all ASSIGNED / BOOKING (expected: one row per status/source in use).
SELECT status, source, COUNT(*) AS seats FROM booking_seats GROUP BY status, source;

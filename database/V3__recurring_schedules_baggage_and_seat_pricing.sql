-- Additive migration for recurring schedules, flight-specific baggage offers,
-- priced aircraft seats, and a single-ticket fare model. Apply once after V2.
USE flight_booking_db;

CREATE TABLE flight_schedules (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    airline_id BIGINT NOT NULL,
    aircraft_id BIGINT NOT NULL,
    origin_airport_id BIGINT NOT NULL,
    destination_airport_id BIGINT NOT NULL,
    connection_airport_id BIGINT NULL,
    connection_airline_id BIGINT NULL,
    connection_aircraft_id BIGINT NULL,
    flight_number VARCHAR(20) NOT NULL,
    connection_flight_number VARCHAR(20) NULL,
    departure_time TIME NOT NULL,
    first_leg_duration_minutes INT NOT NULL,
    layover_minutes INT NOT NULL DEFAULT 0,
    second_leg_duration_minutes INT NOT NULL DEFAULT 0,
    recurrence_type ENUM('DAILY','WEEKLY','INTERVAL') NOT NULL,
    recurrence_interval_days INT NULL,
    effective_start_date DATE NOT NULL,
    effective_end_date DATE NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    base_fare_price DECIMAL(10,2) NOT NULL,
    currency CHAR(3) NOT NULL DEFAULT 'EUR',
    price_variation_percent DECIMAL(5,2) NOT NULL DEFAULT 20.00,
    schedule_key VARCHAR(80) NOT NULL UNIQUE,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    CONSTRAINT fk_schedule_airline FOREIGN KEY (airline_id) REFERENCES airlines(id),
    CONSTRAINT fk_schedule_aircraft FOREIGN KEY (aircraft_id) REFERENCES aircraft(id),
    CONSTRAINT fk_schedule_origin FOREIGN KEY (origin_airport_id) REFERENCES airports(id),
    CONSTRAINT fk_schedule_destination FOREIGN KEY (destination_airport_id) REFERENCES airports(id),
    CONSTRAINT fk_schedule_connection_airport FOREIGN KEY (connection_airport_id) REFERENCES airports(id),
    CONSTRAINT fk_schedule_connection_airline FOREIGN KEY (connection_airline_id) REFERENCES airlines(id),
    CONSTRAINT fk_schedule_connection_aircraft FOREIGN KEY (connection_aircraft_id) REFERENCES aircraft(id),
    CONSTRAINT chk_schedule_route CHECK (origin_airport_id <> destination_airport_id),
    CONSTRAINT chk_schedule_durations CHECK (first_leg_duration_minutes > 0 AND second_leg_duration_minutes >= 0 AND layover_minutes >= 0),
    CONSTRAINT chk_schedule_connection CHECK (
        (connection_airport_id IS NULL AND connection_airline_id IS NULL AND connection_aircraft_id IS NULL
         AND connection_flight_number IS NULL AND second_leg_duration_minutes = 0 AND layover_minutes = 0)
        OR
        (connection_airport_id IS NOT NULL AND connection_airline_id IS NOT NULL AND connection_aircraft_id IS NOT NULL
         AND connection_flight_number IS NOT NULL AND second_leg_duration_minutes > 0 AND layover_minutes BETWEEN 30 AND 1440)
    ),
    CONSTRAINT chk_schedule_price CHECK (base_fare_price >= 0 AND price_variation_percent BETWEEN 0 AND 100),
    INDEX idx_flight_schedules_active (active, effective_start_date, effective_end_date),
    INDEX idx_flight_schedules_route (origin_airport_id, destination_airport_id, active)
);

CREATE TABLE flight_schedule_days (
    schedule_id BIGINT NOT NULL,
    day_of_week ENUM('MONDAY','TUESDAY','WEDNESDAY','THURSDAY','FRIDAY','SATURDAY','SUNDAY') NOT NULL,
    PRIMARY KEY (schedule_id, day_of_week),
    CONSTRAINT fk_flight_schedule_days_schedule FOREIGN KEY (schedule_id) REFERENCES flight_schedules(id)
);

ALTER TABLE flights
    ADD COLUMN schedule_id BIGINT NULL,
    ADD COLUMN schedule_date DATE NULL,
    ADD COLUMN generated_at DATETIME NULL,
    ADD COLUMN departure_time_utc DATETIME NULL,
    ADD COLUMN arrival_time_utc DATETIME NULL,
    ADD CONSTRAINT fk_flights_schedule FOREIGN KEY (schedule_id) REFERENCES flight_schedules(id),
    ADD CONSTRAINT uk_flight_schedule_instance UNIQUE (schedule_id, schedule_date),
    ADD INDEX idx_flights_route_departure (origin_airport_id, destination_airport_id, departure_time, status);

ALTER TABLE flight_segments
    ADD COLUMN departure_time_utc DATETIME NULL,
    ADD COLUMN arrival_time_utc DATETIME NULL;

ALTER TABLE flight_fares
    ADD COLUMN base_ticket BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN personal_item_length_cm INT NOT NULL DEFAULT 40,
    ADD COLUMN personal_item_width_cm INT NOT NULL DEFAULT 30,
    ADD COLUMN personal_item_height_cm INT NOT NULL DEFAULT 20;
-- Preserve legacy fare rows and historical bookings; mark only the cheapest existing fare per flight
-- as the customer-facing base ticket. Existing references remain valid.
UPDATE flight_fares ff
JOIN (
    SELECT flight_id, MIN(id) fare_id
    FROM flight_fares f
    WHERE NOT EXISTS (
        SELECT 1 FROM flight_fares cheaper
        WHERE cheaper.flight_id = f.flight_id
          AND (cheaper.price < f.price OR (cheaper.price = f.price AND cheaper.id < f.id))
    )
    GROUP BY flight_id
) base ON base.fare_id = ff.id
SET ff.base_ticket = TRUE;

ALTER TABLE aircraft_seats
    ADD COLUMN `row_number` INT NULL,
    ADD COLUMN seat_column VARCHAR(3) NULL,
    ADD COLUMN seat_category ENUM('STANDARD','FRONT_ROW','EXTRA_LEGROOM','EXIT_ROW') NOT NULL DEFAULT 'STANDARD',
    ADD COLUMN additional_price DECIMAL(10,2) NOT NULL DEFAULT 0.00;
ALTER TABLE aircraft ADD COLUMN aisle_after_columns VARCHAR(20) NOT NULL DEFAULT 'C';
UPDATE aircraft SET aisle_after_columns='C,G' WHERE model LIKE '%A350%' OR model LIKE '%787%';
UPDATE aircraft_seats
SET `row_number` = CAST(LEFT(seat_number, GREATEST(1, LENGTH(seat_number) - 1)) AS UNSIGNED),
    seat_column = RIGHT(seat_number, 1),
    seat_category = CASE
        WHEN CAST(LEFT(seat_number, GREATEST(1, LENGTH(seat_number) - 1)) AS UNSIGNED) <= 3 THEN 'FRONT_ROW'
        ELSE 'STANDARD'
    END;
UPDATE aircraft_seats
SET seat_category = 'EXIT_ROW'
WHERE `row_number` = 10 AND seat_type = 'AISLE';
UPDATE aircraft_seats
SET seat_category = 'EXTRA_LEGROOM'
WHERE `row_number` = 7 AND seat_type IN ('WINDOW','AISLE');
UPDATE aircraft_seats
SET additional_price = CASE seat_category
        WHEN 'FRONT_ROW' THEN 12.00
        WHEN 'EXTRA_LEGROOM' THEN 18.00
        WHEN 'EXIT_ROW' THEN 24.00
        ELSE 0.00
    END
WHERE TRUE;
ALTER TABLE aircraft_seats
    MODIFY COLUMN `row_number` INT NOT NULL,
    MODIFY seat_column VARCHAR(3) NOT NULL,
    ADD CONSTRAINT chk_aircraft_seat_price CHECK (additional_price >= 0),
    ADD INDEX idx_aircraft_seats_layout (aircraft_id, `row_number`, seat_column);

ALTER TABLE addons
    ADD COLUMN addon_type ENUM('BAGGAGE','SERVICE','SPORTS_EQUIPMENT','OTHER') NOT NULL DEFAULT 'OTHER',
    ADD COLUMN baggage_weight_kg INT NULL;
CREATE INDEX idx_addons_type_weight ON addons (addon_type, baggage_weight_kg);

CREATE TABLE flight_addon_prices (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    flight_id BIGINT NOT NULL,
    addon_id BIGINT NOT NULL,
    price DECIMAL(10,2) NOT NULL,
    currency CHAR(3) NOT NULL DEFAULT 'EUR',
    UNIQUE KEY uk_flight_addon_price (flight_id, addon_id),
    CONSTRAINT fk_flight_addon_price_flight FOREIGN KEY (flight_id) REFERENCES flights(id),
    CONSTRAINT fk_flight_addon_price_addon FOREIGN KEY (addon_id) REFERENCES addons(id),
    CONSTRAINT chk_flight_addon_price CHECK (price >= 0)
);

INSERT INTO addons (name, description, price, currency, seed_key, addon_type, baggage_weight_kg) VALUES
    ('Checked baggage 10 kg', 'One checked bag up to 10 kg. A personal item is included separately.', 25.00, 'EUR', 'DEMO-BAG-10KG', 'BAGGAGE', 10),
    ('Checked baggage 20 kg', 'One checked bag up to 20 kg. A personal item is included separately.', 42.00, 'EUR', 'DEMO-BAG-20KG', 'BAGGAGE', 20),
    ('Checked baggage 25 kg', 'One checked bag up to 25 kg. A personal item is included separately.', 55.00, 'EUR', 'DEMO-BAG-25KG', 'BAGGAGE', 25)
ON DUPLICATE KEY UPDATE name=VALUES(name), description=VALUES(description), addon_type=VALUES(addon_type), baggage_weight_kg=VALUES(baggage_weight_kg);

-- Seed deterministic route-specific checked-baggage offers for the existing demo flights too.
-- The per-flight snapshot is fixed here; subsequent searches never recalculate it.
INSERT INTO flight_addon_prices (flight_id, addon_id, price, currency)
SELECT f.id, a.id,
       ROUND(a.price * CASE WHEN origin.country <> destination.country THEN 1.12
                            WHEN airline.code IN ('W6','RO') THEN 0.94 ELSE 1.00 END, 2),
       a.currency
FROM flights f
JOIN airports origin ON origin.id=f.origin_airport_id
JOIN airports destination ON destination.id=f.destination_airport_id
JOIN airlines airline ON airline.id=f.airline_id
JOIN addons a ON a.addon_type='BAGGAGE'
ON DUPLICATE KEY UPDATE price=VALUES(price), currency=VALUES(currency);

-- One-time, non-destructive migration from the original flight schema.
-- Run against flight_booking_db only after taking a backup. Do not run schema.sql on an existing database.
USE flight_booking_db;
START TRANSACTION;

ALTER TABLE flights
    ADD COLUMN itinerary_complete BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN seed_key VARCHAR(80) NULL,
    ADD UNIQUE INDEX uk_flights_seed_key (seed_key);

CREATE TABLE flight_segments (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    flight_id BIGINT NOT NULL,
    sequence_number INT NOT NULL,
    airline_id BIGINT NOT NULL,
    aircraft_id BIGINT NOT NULL,
    origin_airport_id BIGINT NOT NULL,
    destination_airport_id BIGINT NOT NULL,
    flight_number VARCHAR(20) NOT NULL,
    departure_time DATETIME NOT NULL,
    arrival_time DATETIME NOT NULL,
    CONSTRAINT uk_flight_segment_sequence UNIQUE (flight_id, sequence_number),
    CONSTRAINT fk_flight_segments_flight FOREIGN KEY (flight_id) REFERENCES flights(id),
    CONSTRAINT fk_flight_segments_airline FOREIGN KEY (airline_id) REFERENCES airlines(id),
    CONSTRAINT fk_flight_segments_aircraft FOREIGN KEY (aircraft_id) REFERENCES aircraft(id),
    CONSTRAINT fk_flight_segments_origin FOREIGN KEY (origin_airport_id) REFERENCES airports(id),
    CONSTRAINT fk_flight_segments_destination FOREIGN KEY (destination_airport_id) REFERENCES airports(id),
    CONSTRAINT chk_flight_segment_route CHECK (origin_airport_id <> destination_airport_id),
    CONSTRAINT chk_flight_segment_times CHECK (arrival_time > departure_time)
);
CREATE INDEX idx_flight_segments_route_departure ON flight_segments (origin_airport_id, destination_airport_id, departure_time);

-- Only zero-stop legacy flights can be migrated without inventing a connection airport.
INSERT INTO flight_segments (flight_id, sequence_number, airline_id, aircraft_id, origin_airport_id,
                             destination_airport_id, flight_number, departure_time, arrival_time)
SELECT id, 1, airline_id, aircraft_id, origin_airport_id, destination_airport_id,
       flight_number, departure_time, arrival_time
FROM flights
WHERE COALESCE(number_of_stops, 0) = 0;

UPDATE flights f
SET itinerary_complete = TRUE
WHERE COALESCE(f.number_of_stops, 0) = 0
  AND EXISTS (SELECT 1 FROM flight_segments s WHERE s.flight_id = f.id);
-- Legacy rows with number_of_stops > 0 remain intact, have no fabricated legs, and remain non-bookable.

ALTER TABLE flight_fares
    ADD COLUMN seed_key VARCHAR(100) NULL,
    ADD UNIQUE INDEX uk_flight_fares_seed_key (seed_key);
ALTER TABLE addons
    ADD COLUMN seed_key VARCHAR(80) NULL,
    ADD UNIQUE INDEX uk_addons_seed_key (seed_key);

ALTER TABLE booking_seats ADD COLUMN flight_segment_id BIGINT NULL;
CREATE INDEX idx_booking_seats_legacy_flight ON booking_seats (flight_id);
CREATE INDEX idx_booking_seats_legacy_booking_flight ON booking_seats (booking_flight_id);

-- Existing reservations on direct flights inherit their only segment. Seats on an unresolved
-- legacy connection stay NULL because the original schema cannot identify their actual leg.
UPDATE booking_seats bs
JOIN flight_segments fs ON fs.flight_id = bs.flight_id AND fs.sequence_number = 1
SET bs.flight_segment_id = fs.id
WHERE bs.flight_segment_id IS NULL;

ALTER TABLE booking_seats
    ADD CONSTRAINT fk_booking_seats_segment FOREIGN KEY (flight_segment_id) REFERENCES flight_segments(id);

-- The old unique indexes would prevent one passenger selecting a seat on each itinerary leg.
-- Discover their generated MySQL index names by their column sets, rather than assuming names.
DELIMITER $$
CREATE PROCEDURE drop_legacy_booking_seat_unique_index(IN wanted_columns VARCHAR(200))
BEGIN
    DECLARE found_index VARCHAR(64) DEFAULT NULL;
    SELECT index_name INTO found_index
    FROM information_schema.statistics
    WHERE table_schema = DATABASE() AND table_name = 'booking_seats' AND non_unique = 0
    GROUP BY index_name
    HAVING GROUP_CONCAT(column_name ORDER BY seq_in_index SEPARATOR ',') = wanted_columns
    LIMIT 1;
    IF found_index IS NOT NULL THEN
        SET @drop_index_sql = CONCAT('ALTER TABLE booking_seats DROP INDEX `', REPLACE(found_index, '`', '``'), '`');
        PREPARE drop_index_statement FROM @drop_index_sql;
        EXECUTE drop_index_statement;
        DEALLOCATE PREPARE drop_index_statement;
    END IF;
END$$
CALL drop_legacy_booking_seat_unique_index('flight_id,aircraft_seat_id')$$
CALL drop_legacy_booking_seat_unique_index('booking_flight_id,passenger_id')$$
DROP PROCEDURE drop_legacy_booking_seat_unique_index$$
DELIMITER ;

ALTER TABLE booking_seats
    ADD CONSTRAINT uk_booking_segment_seat UNIQUE (flight_segment_id, aircraft_seat_id),
    ADD CONSTRAINT uk_booking_segment_passenger UNIQUE (booking_flight_id, flight_segment_id, passenger_id);

COMMIT;


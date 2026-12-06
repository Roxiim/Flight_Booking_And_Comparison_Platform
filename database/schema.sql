USE flight_booking_db;

-- =========================================
-- 1. AIRLINES
-- =========================================

CREATE TABLE airlines (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(150) NOT NULL,
    code VARCHAR(10) NOT NULL UNIQUE,
    country VARCHAR(100) NOT NULL,
    website VARCHAR(255),
    support_email VARCHAR(150),
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP
);

-- =========================================
-- 2. USERS
-- =========================================

CREATE TABLE users (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    first_name VARCHAR(100) NOT NULL,
    last_name VARCHAR(100) NOT NULL,
    email VARCHAR(150) NOT NULL UNIQUE,
    password VARCHAR(255) NOT NULL,
    phone_number VARCHAR(20),
    active BOOLEAN NOT NULL DEFAULT TRUE,

    role ENUM(
        'CUSTOMER',
        'AIRLINE_ADMIN',
        'PLATFORM_ADMIN'
    ) NOT NULL,

    airline_id BIGINT,

    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP
        ON UPDATE CURRENT_TIMESTAMP,

    FOREIGN KEY (airline_id)
        REFERENCES airlines(id)
);

-- =========================================
-- 3. AIRPORTS
-- =========================================

CREATE TABLE airports (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(200) NOT NULL,
    iata_code CHAR(3) NOT NULL UNIQUE,
    city VARCHAR(100) NOT NULL,
    country VARCHAR(100) NOT NULL,
    timezone VARCHAR(100)
    -- V13 adds country_code CHAR(2) (ISO-3166 alpha-2; required by the API, decides international segments).
);

-- =========================================
-- 4. AIRCRAFT
-- =========================================

CREATE TABLE aircraft (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    airline_id BIGINT NOT NULL,
    model VARCHAR(100) NOT NULL,
    registration_number VARCHAR(30) NOT NULL UNIQUE,
    total_seats INT NOT NULL,

    FOREIGN KEY (airline_id)
        REFERENCES airlines(id)
    -- V3 adds aisle_after_columns; V13 adds standard_seat_price DECIMAL(10,2) NOT NULL DEFAULT 8.00
    -- (price of a STANDARD seat; a seat costs standard_seat_price + aircraft_seats.additional_price).
);

-- =========================================
-- 5. AIRCRAFT SEATS
-- =========================================

CREATE TABLE aircraft_seats (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    aircraft_id BIGINT NOT NULL,
    seat_number VARCHAR(10) NOT NULL,

    cabin_class ENUM(
        'ECONOMY',
        'PREMIUM_ECONOMY',
        'BUSINESS',
        'FIRST'
    ) NOT NULL,

    seat_type ENUM(
        'WINDOW',
        'MIDDLE',
        'AISLE'
    ),

    FOREIGN KEY (aircraft_id)
        REFERENCES aircraft(id),

    UNIQUE (aircraft_id, seat_number)
);

-- =========================================
-- 6. FLIGHTS
-- =========================================

CREATE TABLE flights (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    airline_id BIGINT NOT NULL,
    aircraft_id BIGINT NOT NULL,
    origin_airport_id BIGINT NOT NULL,
    destination_airport_id BIGINT NOT NULL,

    flight_number VARCHAR(20) NOT NULL,

    departure_time DATETIME NOT NULL,
    arrival_time DATETIME NOT NULL,

    number_of_stops INT DEFAULT 0,
    itinerary_complete BOOLEAN NOT NULL DEFAULT FALSE,
    seed_key VARCHAR(80) UNIQUE,

    status ENUM(
        'SCHEDULED',
        'DELAYED',
        'CANCELLED',
        'COMPLETED'
    ) DEFAULT 'SCHEDULED',

    FOREIGN KEY (airline_id)
        REFERENCES airlines(id),

    FOREIGN KEY (aircraft_id)
        REFERENCES aircraft(id),

    FOREIGN KEY (origin_airport_id)
        REFERENCES airports(id),

    FOREIGN KEY (destination_airport_id)
        REFERENCES airports(id),

    CHECK (origin_airport_id <> destination_airport_id),
    -- Times are local to each airport, so no arrival > departure check here (V11, A-05):
    -- the order of the real instants is checked on flight_segments' *_utc columns.
    CHECK (number_of_stops >= 0)
    -- V3 adds the schedule columns (schedule_id, schedule_date, generated_at, *_utc) and creates
    -- flight_schedules; V12 adds flights.schedule_detached and flight_schedules.created_by_user_id/version.
);

-- Ordered legs belonging to one bookable itinerary.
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
    CONSTRAINT chk_flight_segment_route CHECK (origin_airport_id <> destination_airport_id)
    -- departure_time/arrival_time are local airport times (a short westbound leg may "arrive" before
    -- it departs). V3 adds departure_time_utc/arrival_time_utc and V11 adds
    -- chk_flight_segment_utc_times CHECK (arrival_time_utc > departure_time_utc).
    -- V14 adds gate VARCHAR(8) NULL (set by the airline; NULL = simulated gate on the boarding pass).
);
CREATE INDEX idx_flight_segments_route_departure ON flight_segments (origin_airport_id, destination_airport_id, departure_time);

-- =========================================
-- 7. FLIGHT FARES
-- =========================================

CREATE TABLE flight_fares (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    flight_id BIGINT NOT NULL,

    fare_name VARCHAR(100) NOT NULL,

    price DECIMAL(10,2) NOT NULL,
    currency CHAR(3) DEFAULT 'EUR',

    personal_item_included BOOLEAN DEFAULT TRUE,
    cabin_bag_included BOOLEAN DEFAULT FALSE,
    checked_bags_included INT DEFAULT 0,
    checked_bag_weight_kg DECIMAL(5,2),

    changes_allowed BOOLEAN DEFAULT FALSE,
    refund_allowed BOOLEAN DEFAULT FALSE,
    seed_key VARCHAR(100) UNIQUE,

    FOREIGN KEY (flight_id)
        REFERENCES flights(id),

    CHECK (price >= 0),
    CHECK (checked_bags_included >= 0)
);

-- =========================================
-- 8. SERVICES
-- =========================================

CREATE TABLE services (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(100) NOT NULL UNIQUE,
    description VARCHAR(255)
);

-- =========================================
-- 9. FLIGHT SERVICES
-- =========================================

CREATE TABLE flight_services (
    flight_id BIGINT NOT NULL,
    service_id BIGINT NOT NULL,

    PRIMARY KEY (flight_id, service_id),

    FOREIGN KEY (flight_id)
        REFERENCES flights(id),

    FOREIGN KEY (service_id)
        REFERENCES services(id)
);

-- =========================================
-- 10. BOOKINGS
-- =========================================

CREATE TABLE bookings (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,

    booking_reference VARCHAR(20) NOT NULL UNIQUE,

    status ENUM(
        'PENDING',
        'CONFIRMED',
        'CANCELLED',
        'EXPIRED'
    ) DEFAULT 'PENDING',

    total_price DECIMAL(10,2) NOT NULL,
    currency CHAR(3) DEFAULT 'EUR',

    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    expires_at DATETIME,

    FOREIGN KEY (user_id)
        REFERENCES users(id),

    CHECK (total_price >= 0)
);

-- =========================================
-- 11. PASSENGERS
-- =========================================

CREATE TABLE passengers (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    booking_id BIGINT NOT NULL,

    first_name VARCHAR(100) NOT NULL,
    last_name VARCHAR(100) NOT NULL,

    date_of_birth DATE NOT NULL,
    passport_number VARCHAR(50),
    phone_number VARCHAR(25),
    nationality VARCHAR(100),

    FOREIGN KEY (booking_id)
        REFERENCES bookings(id)
);

-- =========================================
-- 12. BOOKING FLIGHTS
-- =========================================

CREATE TABLE booking_flights (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,

    booking_id BIGINT NOT NULL,
    flight_id BIGINT NOT NULL,
    fare_id BIGINT NOT NULL,

    price_at_booking DECIMAL(10,2) NOT NULL,
    -- V13 adds cabin_class ENUM('ECONOMY','PREMIUM_ECONOMY','BUSINESS','FIRST') NOT NULL DEFAULT 'ECONOMY':
    -- the cabin in which a passenger without a seat on this direction is counted (seats are optional).

    FOREIGN KEY (booking_id)
        REFERENCES bookings(id),

    FOREIGN KEY (flight_id)
        REFERENCES flights(id),

    FOREIGN KEY (fare_id)
        REFERENCES flight_fares(id),

    CHECK (price_at_booking >= 0)
);

-- =========================================
-- 13. BOOKING SEATS
-- =========================================

CREATE TABLE booking_seats (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,

    booking_flight_id BIGINT NOT NULL,
    flight_id BIGINT NOT NULL,
    flight_segment_id BIGINT,
    passenger_id BIGINT NOT NULL,
    aircraft_seat_id BIGINT NOT NULL,

    seat_price DECIMAL(10,2) DEFAULT 0,
    -- V14 adds status ENUM('HELD','ASSIGNED') DEFAULT 'ASSIGNED' (HELD = in an unpaid check-in cart until held_until),
    -- held_until, source ENUM('BOOKING','CHECKIN_PAID','CHECKIN_PRIORITY','CHECKIN_AUTO') DEFAULT 'BOOKING'
    -- and checkin_order_item_id (FK checkin_order_items).

    FOREIGN KEY (booking_flight_id)
        REFERENCES booking_flights(id),

    FOREIGN KEY (flight_id)
        REFERENCES flights(id),

    FOREIGN KEY (flight_segment_id)
        REFERENCES flight_segments(id),

    FOREIGN KEY (passenger_id)
        REFERENCES passengers(id),

    FOREIGN KEY (aircraft_seat_id)
        REFERENCES aircraft_seats(id),

    UNIQUE (flight_segment_id, aircraft_seat_id),
    UNIQUE (booking_flight_id, flight_segment_id, passenger_id),

    CHECK (seat_price >= 0)
);

-- =========================================
-- 14. ADDONS
-- =========================================

CREATE TABLE addons (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,

    name VARCHAR(100) NOT NULL,
    description VARCHAR(255),

    price DECIMAL(10,2) NOT NULL,
    currency CHAR(3) DEFAULT 'EUR',
    seed_key VARCHAR(80) UNIQUE,
    -- V6 adds addon_type/baggage_weight_kg; V13 adds code VARCHAR(40) UNIQUE (system add-ons, e.g. PRIORITY_BOARDING).

    CHECK (price >= 0)
);

-- =========================================
-- 15. BOOKING ADDONS
-- =========================================

CREATE TABLE booking_addons (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,

    booking_flight_id BIGINT NOT NULL,
    passenger_id BIGINT,
    addon_id BIGINT NOT NULL,

    quantity INT DEFAULT 1,
    price_at_booking DECIMAL(10,2) NOT NULL,
    -- V14 adds checkin_order_id (FK checkin_orders): set on add-ons bought at online check-in.

    FOREIGN KEY (booking_flight_id)
        REFERENCES booking_flights(id),

    FOREIGN KEY (passenger_id)
        REFERENCES passengers(id),

    FOREIGN KEY (addon_id)
        REFERENCES addons(id),

    CHECK (quantity > 0),
    CHECK (price_at_booking >= 0)
);

-- =========================================
-- 16. PAYMENTS
-- =========================================

CREATE TABLE payments (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,

    booking_id BIGINT NOT NULL,

    amount DECIMAL(10,2) NOT NULL,
    currency CHAR(3) DEFAULT 'EUR',

    payment_method ENUM(
        'CARD',
        'PAYPAL'
    ) NOT NULL,

    status ENUM(
        'PENDING',
        'COMPLETED',
        'FAILED',
        'REFUNDED'
    ) DEFAULT 'PENDING',

    transaction_reference VARCHAR(100) UNIQUE,

    payment_date DATETIME,
    -- V14 adds checkin_order_id (FK checkin_orders): set on payments for extras bought at online check-in.

    FOREIGN KEY (booking_id)
        REFERENCES bookings(id),

    CHECK (amount >= 0)
);

-- =========================================
-- APPLICATION DATA FIXES (one-off data corrections; guards against running them twice)
-- =========================================
CREATE TABLE app_data_fixes (
    name VARCHAR(100) PRIMARY KEY,
    applied_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Online check-in (V14__online_checkin.sql, run after V13 on every install): checkins, checkin_passengers,
-- checkin_orders, checkin_order_items and boarding_passes, plus the V14 columns noted above.

-- A fresh install has no rows written by the pre-fix application, so V9 must never shift anything here.
INSERT INTO app_data_fixes (name) VALUES ('V9_jvm_timezone_shift');

USE flight_booking_db;

SHOW TABLES;

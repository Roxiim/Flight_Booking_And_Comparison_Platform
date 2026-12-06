-- Additive change required for PLATFORM_ADMIN account suspension controls.
-- Safe for existing data: all existing users remain active.

USE flight_booking_db;
ALTER TABLE users
    ADD COLUMN active BOOLEAN NOT NULL DEFAULT TRUE AFTER phone_number;

-- Restore descriptive global service associations without removing or rewriting
-- existing flight_services records. Safe to execute repeatedly on MySQL 8.0+.
USE flight_booking_db;

INSERT IGNORE INTO flight_services (flight_id, service_id)
SELECT f.id, s.id
FROM flights AS f
CROSS JOIN services AS s
WHERE s.airline_id IS NULL;

-- =====================================================================
-- Online check-in demo (V14): four TAROM flights DEMO-CHECKIN-FLIGHT-* and four paid bookings
-- DEMO-CHECKIN-1..4 of customer.demo@example.com (password DemoPass123!). See database/README.md.
--
-- Touches ONLY these flights (their segment, fare, services, add-on offers) and these bookings
-- (passengers, Priority add-ons, payments, the completed check-in of DEMO-CHECKIN-4).
-- Requires V14 and data.sql (airlines, aircraft YR-ROA, airports, users, add-ons).
-- Safe to run again: bookings are inserted once; a rerun only moves the four flights (and their
-- boarding times) relative to the current hour, so the demo stays usable.
-- =====================================================================
USE flight_booking_db;
SET NAMES utf8mb4;
START TRANSACTION;

-- ---------------------------------------------------------------------
-- Dedicated TAROM flights for the DEMO-CHECKIN-* bookings below.
-- Their times are relative to the current hour, and every rerun moves them again (with their
-- boarding passes), so the check-in demo stays usable. Times are UTC-based: the local times use
-- the MySQL time-zone tables when loaded, otherwise the server offset (a server in Romania).
-- ---------------------------------------------------------------------
SET @ci_utc_hour := TIMESTAMP(DATE_FORMAT(UTC_TIMESTAMP(),'%Y-%m-%d %H:00:00'));
SET @ci_server_offset := TIMESTAMPDIFF(MINUTE,UTC_TIMESTAMP(),NOW());
CREATE TEMPORARY TABLE IF NOT EXISTS demo_checkin_flights (
 seed_key VARCHAR(80) PRIMARY KEY, flight_number VARCHAR(20) NOT NULL,
 origin_code CHAR(3) NOT NULL, destination_code CHAR(3) NOT NULL,
 departure_utc DATETIME NOT NULL, duration_minutes INT NOT NULL, fare_price DECIMAL(10,2) NOT NULL
);
DELETE FROM demo_checkin_flights;
INSERT INTO demo_checkin_flights VALUES
-- open for everybody (departure in ~20 h)
('DEMO-CHECKIN-FLIGHT-OTP-CLJ','RO951','OTP','CLJ',DATE_ADD(@ci_utc_hour,INTERVAL 20 HOUR),55,95.00),
('DEMO-CHECKIN-FLIGHT-OTP-CDG-SOON','RO953','OTP','CDG',DATE_ADD(@ci_utc_hour,INTERVAL 21 HOUR),180,165.00),
-- open only with Priority Boarding (departure in 10 and 15 days)
('DEMO-CHECKIN-FLIGHT-OTP-CDG-LATER','RO955','OTP','CDG',DATE_ADD(@ci_utc_hour,INTERVAL 240 HOUR),180,165.00),
('DEMO-CHECKIN-FLIGHT-CDG-OTP','RO956','CDG','OTP',DATE_ADD(@ci_utc_hour,INTERVAL 360 HOUR),170,165.00);

INSERT INTO flights (airline_id,aircraft_id,origin_airport_id,destination_airport_id,flight_number,departure_time,arrival_time,
                     departure_time_utc,arrival_time_utc,number_of_stops,itinerary_complete,seed_key,status)
SELECT al.id,ac.id,o.id,d.id,c.flight_number,
 COALESCE(CONVERT_TZ(c.departure_utc,'+00:00',o.timezone),DATE_ADD(c.departure_utc,INTERVAL @ci_server_offset+IF(o.iata_code='CDG',-60,0) MINUTE)),
 COALESCE(CONVERT_TZ(DATE_ADD(c.departure_utc,INTERVAL c.duration_minutes MINUTE),'+00:00',d.timezone),
          DATE_ADD(c.departure_utc,INTERVAL c.duration_minutes+@ci_server_offset+IF(d.iata_code='CDG',-60,0) MINUTE)),
 c.departure_utc,DATE_ADD(c.departure_utc,INTERVAL c.duration_minutes MINUTE),0,TRUE,c.seed_key,'SCHEDULED'
FROM demo_checkin_flights c
JOIN airlines al ON al.code='RO'
JOIN aircraft ac ON ac.registration_number='YR-ROA'
JOIN airports o ON o.iata_code=c.origin_code
JOIN airports d ON d.iata_code=c.destination_code
ON DUPLICATE KEY UPDATE departure_time=VALUES(departure_time),arrival_time=VALUES(arrival_time),
 departure_time_utc=VALUES(departure_time_utc),arrival_time_utc=VALUES(arrival_time_utc),
 number_of_stops=0,itinerary_complete=TRUE,`status`='SCHEDULED';

INSERT INTO flight_segments (flight_id,sequence_number,airline_id,aircraft_id,origin_airport_id,destination_airport_id,
                             flight_number,departure_time,arrival_time,departure_time_utc,arrival_time_utc)
SELECT f.id,1,f.airline_id,f.aircraft_id,f.origin_airport_id,f.destination_airport_id,f.flight_number,
       f.departure_time,f.arrival_time,f.departure_time_utc,f.arrival_time_utc
FROM flights f JOIN demo_checkin_flights c ON c.seed_key=f.seed_key
ON DUPLICATE KEY UPDATE departure_time=VALUES(departure_time),arrival_time=VALUES(arrival_time),
 departure_time_utc=VALUES(departure_time_utc),arrival_time_utc=VALUES(arrival_time_utc);

-- One refundable base fare per flight: without check-in these bookings could be cancelled with a refund.
INSERT INTO flight_fares (flight_id,fare_name,price,currency,personal_item_included,cabin_bag_included,
                          checked_bags_included,checked_bag_weight_kg,changes_allowed,refund_allowed,base_ticket,seed_key)
SELECT f.id,'Basic',c.fare_price,'EUR',TRUE,FALSE,0,NULL,FALSE,TRUE,TRUE,CONCAT('DEMO-CHECKIN-FARE-',SUBSTRING(f.seed_key,21))
FROM flights f JOIN demo_checkin_flights c ON c.seed_key=f.seed_key
ON DUPLICATE KEY UPDATE price=VALUES(price),refund_allowed=TRUE,base_ticket=TRUE;

INSERT INTO flight_services (flight_id,service_id)
SELECT f.id,s.id FROM flights f JOIN services s ON s.name IN ('Seat selection','Priority boarding')
WHERE f.seed_key LIKE 'DEMO-CHECKIN-FLIGHT-%'
ON DUPLICATE KEY UPDATE service_id=VALUES(service_id);

-- Add-on offers for the demo flights (catalog prices; prices already set by the airline are kept).
INSERT INTO flight_addon_prices (flight_id,addon_id,price,currency)
SELECT f.id,a.id,a.price,'EUR'
FROM flights f
CROSS JOIN addons a
LEFT JOIN flight_addon_prices current_offer ON current_offer.flight_id=f.id AND current_offer.addon_id=a.id
WHERE f.seed_key LIKE 'DEMO-CHECKIN-FLIGHT-%' AND current_offer.id IS NULL AND a.price>0;

-- ---------------------------------------------------------------------
-- Paid demo bookings of customer.demo@example.com (password DemoPass123!).
--   DEMO-CHECKIN-1  OTP-CLJ in ~20 h, 2 travellers, no seats      -> check-in open, domestic (no document)
--   DEMO-CHECKIN-2  OTP-CDG in 10 days, both with Priority         -> early (priority) check-in, passport/ID
--   DEMO-CHECKIN-3  OTP-CDG in ~21 h + CDG-OTP in 15 days, Priority for the first traveller only
--                   -> outbound open, return not open yet (only one traveller has Priority)
--   DEMO-CHECKIN-4  OTP-CLJ in ~20 h, already checked in           -> boarding passes, cancellation blocked (CHECKED_IN)
-- Inserted once (guarded by the booking reference and NOT EXISTS checks); a rerun only moves the
-- flight times and the boarding times. Changes made in the app (seats, check-ins, cancellations) are kept.
-- ---------------------------------------------------------------------
INSERT INTO bookings (user_id,booking_reference,status,total_price,currency,created_at,expires_at)
SELECT u.id,b.reference,'CONFIRMED',b.total_price,'EUR',DATE_SUB(NOW(),INTERVAL 3 DAY),NULL
FROM (SELECT 'DEMO-CHECKIN-1' reference,190.00 total_price
      UNION ALL SELECT 'DEMO-CHECKIN-2',360.00
      UNION ALL SELECT 'DEMO-CHECKIN-3',690.00
      UNION ALL SELECT 'DEMO-CHECKIN-4',190.00) b
JOIN users u ON u.email='customer.demo@example.com'
ON DUPLICATE KEY UPDATE booking_reference=bookings.booking_reference;

INSERT INTO booking_flights (booking_id,flight_id,fare_id,price_at_booking,cabin_class)
SELECT b.id,f.id,ff.id,ff.price,'ECONOMY'
FROM (SELECT 'DEMO-CHECKIN-1' reference,'DEMO-CHECKIN-FLIGHT-OTP-CLJ' flight_key
      UNION ALL SELECT 'DEMO-CHECKIN-2','DEMO-CHECKIN-FLIGHT-OTP-CDG-LATER'
      UNION ALL SELECT 'DEMO-CHECKIN-3','DEMO-CHECKIN-FLIGHT-OTP-CDG-SOON'
      UNION ALL SELECT 'DEMO-CHECKIN-3','DEMO-CHECKIN-FLIGHT-CDG-OTP'
      UNION ALL SELECT 'DEMO-CHECKIN-4','DEMO-CHECKIN-FLIGHT-OTP-CLJ') x
JOIN bookings b ON b.booking_reference=x.reference
JOIN flights f ON f.seed_key=x.flight_key
JOIN flight_fares ff ON ff.flight_id=f.id AND ff.seed_key LIKE 'DEMO-CHECKIN-FARE-%'
WHERE NOT EXISTS (SELECT 1 FROM booking_flights existing WHERE existing.booking_id=b.id AND existing.flight_id=f.id);

INSERT INTO passengers (booking_id,first_name,last_name,date_of_birth,passport_number,phone_number,nationality)
SELECT b.id,x.first_name,x.last_name,x.date_of_birth,x.passport_number,x.phone_number,'RO'
FROM (SELECT 'DEMO-CHECKIN-1' reference,'Ana' first_name,'Popescu' last_name,DATE('1990-04-12') date_of_birth,NULL passport_number,'+40100000011' phone_number
      UNION ALL SELECT 'DEMO-CHECKIN-1','Mihai','Popescu','1988-09-03',NULL,NULL
      UNION ALL SELECT 'DEMO-CHECKIN-2','Elena','Ionescu','1985-02-20','RO1234567','+40100000012'
      UNION ALL SELECT 'DEMO-CHECKIN-2','Andrei','Ionescu','1983-11-30','RO7654321',NULL
      UNION ALL SELECT 'DEMO-CHECKIN-3','Maria','Dumitrescu','1992-06-15','RO2345678','+40100000013'
      UNION ALL SELECT 'DEMO-CHECKIN-3','Paul','Dumitrescu','1991-01-25',NULL,NULL
      UNION ALL SELECT 'DEMO-CHECKIN-4','Ioana','Stan','1995-03-08',NULL,'+40100000014'
      UNION ALL SELECT 'DEMO-CHECKIN-4','Victor','Stan','1994-12-01',NULL,NULL) x
JOIN bookings b ON b.booking_reference=x.reference
WHERE NOT EXISTS (SELECT 1 FROM passengers existing
                  WHERE existing.booking_id=b.id AND existing.first_name=x.first_name AND existing.last_name=x.last_name);

-- Priority Boarding bought with the booking (15 EUR per traveller and direction).
INSERT INTO booking_addons (booking_flight_id,passenger_id,addon_id,quantity,price_at_booking)
SELECT bf.id,p.id,a.id,1,15.00
FROM (SELECT 'DEMO-CHECKIN-2' reference,'Elena' first_name,'DEMO-CHECKIN-FLIGHT-OTP-CDG-LATER' flight_key
      UNION ALL SELECT 'DEMO-CHECKIN-2','Andrei','DEMO-CHECKIN-FLIGHT-OTP-CDG-LATER'
      UNION ALL SELECT 'DEMO-CHECKIN-3','Maria','DEMO-CHECKIN-FLIGHT-OTP-CDG-SOON'
      UNION ALL SELECT 'DEMO-CHECKIN-3','Maria','DEMO-CHECKIN-FLIGHT-CDG-OTP') x
JOIN bookings b ON b.booking_reference=x.reference
JOIN flights f ON f.seed_key=x.flight_key
JOIN booking_flights bf ON bf.booking_id=b.id AND bf.flight_id=f.id
JOIN passengers p ON p.booking_id=b.id AND p.first_name=x.first_name
JOIN addons a ON a.code='PRIORITY_BOARDING'
WHERE NOT EXISTS (SELECT 1 FROM booking_addons existing
                  WHERE existing.booking_flight_id=bf.id AND existing.passenger_id=p.id AND existing.addon_id=a.id);

INSERT INTO payments (booking_id,amount,currency,payment_method,status,transaction_reference,payment_date)
SELECT b.id,b.total_price,'EUR','CARD','COMPLETED',CONCAT('SIM-',b.booking_reference),b.created_at
FROM bookings b WHERE b.booking_reference IN ('DEMO-CHECKIN-1','DEMO-CHECKIN-2','DEMO-CHECKIN-3','DEMO-CHECKIN-4')
ON DUPLICATE KEY UPDATE transaction_reference=payments.transaction_reference;

-- DEMO-CHECKIN-4 is already checked in: completed check-in, automatic seats 12A/12B, boarding passes (group 2).
INSERT INTO checkins (booking_id,booking_flight_id,status,started_by_user_id,started_at,expires_at,completed_at,
                      dangerous_goods_declared_at,terms_accepted_at,no_refund_acknowledged_at,version)
SELECT b.id,bf.id,'COMPLETED',b.user_id,DATE_SUB(NOW(),INTERVAL 60 MINUTE),DATE_SUB(NOW(),INTERVAL 30 MINUTE),
       DATE_SUB(NOW(),INTERVAL 50 MINUTE),DATE_SUB(NOW(),INTERVAL 50 MINUTE),DATE_SUB(NOW(),INTERVAL 50 MINUTE),
       DATE_SUB(NOW(),INTERVAL 50 MINUTE),0
FROM bookings b JOIN booking_flights bf ON bf.booking_id=b.id
WHERE b.booking_reference='DEMO-CHECKIN-4' AND b.status='CONFIRMED'
  AND NOT EXISTS (SELECT 1 FROM checkins existing WHERE existing.booking_flight_id=bf.id);

INSERT INTO checkin_passengers (checkin_id,passenger_id,details_confirmed_at)
SELECT ci.id,p.id,DATE_SUB(NOW(),INTERVAL 55 MINUTE)
FROM checkins ci JOIN bookings b ON b.id=ci.booking_id JOIN passengers p ON p.booking_id=b.id
WHERE b.booking_reference='DEMO-CHECKIN-4'
ON DUPLICATE KEY UPDATE checkin_id=checkin_passengers.checkin_id;

INSERT INTO booking_seats (booking_flight_id,flight_id,flight_segment_id,passenger_id,aircraft_seat_id,seat_price,status,source)
SELECT bf.id,bf.flight_id,s.id,p.id,seat.id,0.00,'ASSIGNED','CHECKIN_AUTO'
FROM checkins ci
JOIN bookings b ON b.id=ci.booking_id AND b.booking_reference='DEMO-CHECKIN-4'
JOIN booking_flights bf ON bf.id=ci.booking_flight_id
JOIN flight_segments s ON s.flight_id=bf.flight_id
JOIN passengers p ON p.booking_id=b.id
JOIN aircraft_seats seat ON seat.aircraft_id=s.aircraft_id AND seat.seat_number=IF(p.first_name='Ioana','12A','12B')
WHERE ci.status='COMPLETED'
  AND NOT EXISTS (SELECT 1 FROM booking_seats mine WHERE mine.booking_flight_id=bf.id AND mine.flight_segment_id=s.id AND mine.passenger_id=p.id)
  AND NOT EXISTS (SELECT 1 FROM booking_seats taken WHERE taken.flight_segment_id=s.id AND taken.aircraft_seat_id=seat.id);

-- One traveller per statement, so each gets the next free boarding sequence number on the segment.
INSERT INTO boarding_passes (checkin_id,passenger_id,flight_segment_id,booking_seat_id,seat_number,boarding_group,
                             sequence_number,boarding_time,status,token,issued_at)
SELECT ci.id,p.id,s.id,bs.id,seat.seat_number,2,
       (SELECT COALESCE(MAX(other.sequence_number),0)+1 FROM boarding_passes other WHERE other.flight_segment_id=s.id),
       DATE_SUB(s.departure_time,INTERVAL 40 MINUTE),'VALID',MD5(CONCAT('DEMO-CHECKIN-4-',p.id,'-',s.id)),DATE_SUB(NOW(),INTERVAL 50 MINUTE)
FROM checkins ci
JOIN bookings b ON b.id=ci.booking_id AND b.booking_reference='DEMO-CHECKIN-4'
JOIN passengers p ON p.booking_id=b.id AND p.first_name='Ioana'
JOIN booking_seats bs ON bs.booking_flight_id=ci.booking_flight_id AND bs.passenger_id=p.id
JOIN flight_segments s ON s.id=bs.flight_segment_id
JOIN aircraft_seats seat ON seat.id=bs.aircraft_seat_id
WHERE ci.status='COMPLETED'
  AND NOT EXISTS (SELECT 1 FROM boarding_passes existing WHERE existing.passenger_id=p.id AND existing.flight_segment_id=s.id);

INSERT INTO boarding_passes (checkin_id,passenger_id,flight_segment_id,booking_seat_id,seat_number,boarding_group,
                             sequence_number,boarding_time,status,token,issued_at)
SELECT ci.id,p.id,s.id,bs.id,seat.seat_number,2,
       (SELECT COALESCE(MAX(other.sequence_number),0)+1 FROM boarding_passes other WHERE other.flight_segment_id=s.id),
       DATE_SUB(s.departure_time,INTERVAL 40 MINUTE),'VALID',MD5(CONCAT('DEMO-CHECKIN-4-',p.id,'-',s.id)),DATE_SUB(NOW(),INTERVAL 50 MINUTE)
FROM checkins ci
JOIN bookings b ON b.id=ci.booking_id AND b.booking_reference='DEMO-CHECKIN-4'
JOIN passengers p ON p.booking_id=b.id AND p.first_name='Victor'
JOIN booking_seats bs ON bs.booking_flight_id=ci.booking_flight_id AND bs.passenger_id=p.id
JOIN flight_segments s ON s.id=bs.flight_segment_id
JOIN aircraft_seats seat ON seat.id=bs.aircraft_seat_id
WHERE ci.status='COMPLETED'
  AND NOT EXISTS (SELECT 1 FROM boarding_passes existing WHERE existing.passenger_id=p.id AND existing.flight_segment_id=s.id);

-- A rerun moves the flights; keep every demo boarding time 40 minutes before its segment's departure.
UPDATE boarding_passes bp
JOIN flight_segments s ON s.id=bp.flight_segment_id
JOIN flights f ON f.id=s.flight_id AND f.seed_key LIKE 'DEMO-CHECKIN-FLIGHT-%'
SET bp.boarding_time=DATE_SUB(s.departure_time,INTERVAL 40 MINUTE);
COMMIT;

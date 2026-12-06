-- Repeatable demonstration seed for flight_booking_db (MySQL 8.0+).
-- Never deletes existing records. Seed-owned records are upserted by stable keys.
-- Run database/V2__flight_segments.sql first on databases created from the old schema.
USE flight_booking_db;
SET NAMES utf8mb4;
START TRANSACTION;

-- Reference data: natural keys already declared by schema.sql.
INSERT INTO airlines (name, code, country, website, support_email) VALUES
('TAROM','RO','Romania','https://www.tarom.ro','support@example.com'),
('Wizz Air','W6','Hungary','https://wizzair.com','support@example.com'),
('Lufthansa','LH','Germany','https://www.lufthansa.com','support@example.com'),
('Air France','AF','France','https://www.airfrance.com','support@example.com'),
('Turkish Airlines','TK','Türkiye','https://www.turkishairlines.com','support@example.com'),
('Ryanair','FR','Ireland','https://www.ryanair.com','support@example.com')
ON DUPLICATE KEY UPDATE name=VALUES(name), country=VALUES(country), website=VALUES(website), support_email=VALUES(support_email);

-- V13: country_code (ISO-3166 alpha-2) decides whether a segment is international (online check-in).
INSERT INTO airports (name,iata_code,city,country,timezone,country_code) VALUES
('Henri Coanda International Airport','OTP','Bucharest','Romania','Europe/Bucharest','RO'),
('Avram Iancu Cluj International Airport','CLJ','Cluj-Napoca','Romania','Europe/Bucharest','RO'),
('Traian Vuia International Airport','TSR','Timisoara','Romania','Europe/Bucharest','RO'),
('Iasi International Airport','IAS','Iasi','Romania','Europe/Bucharest','RO'),
('London Heathrow Airport','LHR','London','United Kingdom','Europe/London','GB'),
('Charles de Gaulle Airport','CDG','Paris','France','Europe/Paris','FR'),
('Frankfurt Airport','FRA','Frankfurt','Germany','Europe/Berlin','DE'),
('Amsterdam Airport Schiphol','AMS','Amsterdam','Netherlands','Europe/Amsterdam','NL'),
('Leonardo da Vinci Fiumicino Airport','FCO','Rome','Italy','Europe/Rome','IT'),
('Adolfo Suarez Madrid-Barajas Airport','MAD','Madrid','Spain','Europe/Madrid','ES'),
('John F Kennedy International Airport','JFK','New York','United States','America/New_York','US'),
('Dubai International Airport','DXB','Dubai','United Arab Emirates','Asia/Dubai','AE'),
('Istanbul Airport','IST','Istanbul','Türkiye','Europe/Istanbul','TR'),
('Athens International Airport','ATH','Athens','Greece','Europe/Athens','GR'),
('Vienna International Airport','VIE','Vienna','Austria','Europe/Vienna','AT'),
('London Gatwick Airport','LGW','London','United Kingdom','Europe/London','GB'),
('Orly Airport','ORY','Paris','France','Europe/Paris','FR'),
('Milan Malpensa Airport','MXP','Milan','Italy','Europe/Rome','IT'),
('Brussels Airport','BRU','Brussels','Belgium','Europe/Brussels','BE'),
('Barcelona-El Prat Airport','BCN','Barcelona','Spain','Europe/Madrid','ES')
ON DUPLICATE KEY UPDATE name=VALUES(name), city=VALUES(city), country=VALUES(country), timezone=VALUES(timezone), country_code=VALUES(country_code);

INSERT INTO aircraft (airline_id,model,registration_number,total_seats)
SELECT a.id,s.model,s.registration_number,s.total_seats
FROM (
 SELECT 'RO' airline_code,'Airbus A320-200' model,'YR-ROA' registration_number,120 total_seats
 UNION ALL SELECT 'RO','Boeing 737-800','YR-ROB',120
 UNION ALL SELECT 'W6','Airbus A321neo','HA-WZA',180
 UNION ALL SELECT 'W6','Airbus A320neo','HA-WZB',120
 UNION ALL SELECT 'LH','Airbus A320-200','D-AILA',120
 UNION ALL SELECT 'LH','Airbus A350-900','D-AILB',180
 UNION ALL SELECT 'AF','Airbus A350-900','F-GKFA',180
 UNION ALL SELECT 'TK','Boeing 787-9','TC-JTA',180
 UNION ALL SELECT 'FR','Boeing 737-800','EI-DAA',180
) s JOIN airlines a ON a.code=s.airline_code
ON DUPLICATE KEY UPDATE airline_id=VALUES(airline_id), model=VALUES(model), total_seats=VALUES(total_seats);

-- V13 (check-in phase 1): every seat has a price. Standard seat: 8 EUR on 3-3 narrow-bodies, 10 EUR on 3-4-3 wide-bodies;
-- a special seat costs the standard price plus its surcharge (aircraft_seats.additional_price).
UPDATE aircraft SET standard_seat_price = CASE WHEN model LIKE '%A350%' OR model LIKE '%787%' THEN 10.00 ELSE 8.00 END
WHERE registration_number IN ('YR-ROA','YR-ROB','HA-WZA','HA-WZB','D-AILA','D-AILB','F-GKFA','TC-JTA','EI-DAA');

-- Seed accounts use the UserService PBKDF2 format. Demo password: DemoPass123!
INSERT INTO users (first_name,last_name,email,password,phone_number,role,airline_id)
SELECT s.first_name,s.last_name,s.email,
 'pbkdf2-sha256$310000$j0wqGQdjtdHiCWpzyEJfEA$S5hM2y0WCAVk0__FSlxutHVlVpbDbiYFXzS71TnXK58',
 s.phone_number,s.role,a.id
FROM (
 SELECT 'Demo' first_name,'Customer' last_name,'customer.demo@example.com' email,'+40100000001' phone_number,'CUSTOMER' role,NULL airline_code
 UNION ALL SELECT 'Alex','Customer','customer.alex@example.com','+40100000002','CUSTOMER',NULL
 UNION ALL SELECT 'Radu','Airline Admin','admin.tarom@example.com','+40100000003','AIRLINE_ADMIN','RO'
 UNION ALL SELECT 'Mira','Airline Admin','admin.wizz@example.com','+40100000004','AIRLINE_ADMIN','W6'
 UNION ALL SELECT 'Lena','Airline Admin','admin.lufthansa@example.com','+40100000005','AIRLINE_ADMIN','LH'
 UNION ALL SELECT 'Claire','Airline Admin','admin.airfrance@example.com','+40100000006','AIRLINE_ADMIN','AF'
 UNION ALL SELECT 'Emre','Airline Admin','admin.turkish@example.com','+40100000007','AIRLINE_ADMIN','TK'
 UNION ALL SELECT 'Platform','Admin','admin.platform@example.com','+40100000008','PLATFORM_ADMIN',NULL
) s LEFT JOIN airlines a ON a.code=s.airline_code
ON DUPLICATE KEY UPDATE first_name=VALUES(first_name),last_name=VALUES(last_name),password=VALUES(password),
 phone_number=VALUES(phone_number),role=VALUES(role),airline_id=VALUES(airline_id);

INSERT INTO services (name,description) VALUES
('In-flight meal','Meal or snack service on board.'),
('Onboard Wi-Fi','Internet access where available on the aircraft.'),
('Seat selection','Choose an available seat before departure.'),
('Priority boarding','Board in an earlier boarding group.'),
('In-flight entertainment','Entertainment selection on longer routes.')
ON DUPLICATE KEY UPDATE description=VALUES(description);

INSERT INTO addons (name,description,price,currency,seed_key) VALUES
('Extra checked bag','One additional checked bag, subject to airline limits.',35.00,'EUR','DEMO-ADDON-BAG'),
('Sports equipment','Transport for one piece of sports equipment.',45.00,'EUR','DEMO-ADDON-SPORTS'),
('Airport lounge access','Single-visit access to a participating airport lounge.',29.00,'EUR','DEMO-ADDON-LOUNGE'),
('Fast track security','Fast-track security access at participating airports.',12.00,'EUR','DEMO-ADDON-FASTTRACK')
ON DUPLICATE KEY UPDATE name=VALUES(name),description=VALUES(description),price=VALUES(price),currency=VALUES(currency);

-- Paid on-board services use the same flight-specific price and booking snapshot model as other add-ons.
INSERT INTO addons (name,description,price,currency,seed_key,addon_type) VALUES
('In-flight meal','Pre-order meal or snack for this flight.',12.00,'EUR','DEMO-ADDON-MEAL','SERVICE'),
('Onboard Wi-Fi','Wi-Fi access for this flight.',8.00,'EUR','DEMO-ADDON-WIFI','SERVICE'),
('Priority boarding','Board in an earlier group for this flight.',15.00,'EUR','DEMO-ADDON-PRIORITY','SERVICE'),
('In-flight entertainment','Premium entertainment access for this flight.',6.00,'EUR','DEMO-ADDON-ENTERTAINMENT','SERVICE')
ON DUPLICATE KEY UPDATE name=VALUES(name),description=VALUES(description),price=VALUES(price),currency=VALUES(currency),addon_type=VALUES(addon_type);

-- V13: Priority boarding is a system add-on (stable code used by online check-in; cannot be deleted).
UPDATE addons SET code='PRIORITY_BOARDING'
WHERE seed_key='DEMO-ADDON-PRIORITY' AND code IS NULL
  AND NOT EXISTS (SELECT 1 FROM (SELECT id FROM addons WHERE code='PRIORITY_BOARDING') existing_priority);

-- Generate realistic 3-3 narrow-body and 3-4-3 wide-body seat layouts.
INSERT INTO aircraft_seats (aircraft_id,seat_number,cabin_class,seat_type,`row_number`,seat_column,seat_category,additional_price)
SELECT ac.id,
 CONCAT(LPAD(FLOOR((n.seat_index-1)/cfg.columns_count)+1,2,'0'),
        SUBSTRING('ABCDEFGHJK',MOD(n.seat_index-1,cfg.columns_count)+1,1)),
 IF(FLOOR((n.seat_index-1)/cfg.columns_count)<3,'BUSINESS','ECONOMY'),
 CASE WHEN MOD(n.seat_index-1,cfg.columns_count) IN (0,cfg.columns_count-1) THEN 'WINDOW'
      WHEN cfg.columns_count=6 AND MOD(n.seat_index-1,cfg.columns_count) IN (2,3) THEN 'AISLE'
      WHEN cfg.columns_count=10 AND MOD(n.seat_index-1,cfg.columns_count) IN (2,6) THEN 'AISLE'
      ELSE 'MIDDLE' END,
 FLOOR((n.seat_index-1)/cfg.columns_count)+1,
 SUBSTRING('ABCDEFGHJK',MOD(n.seat_index-1,cfg.columns_count)+1,1),
 CASE
   WHEN FLOOR((n.seat_index-1)/cfg.columns_count)+1<=3 THEN 'FRONT_ROW'
   WHEN FLOOR((n.seat_index-1)/cfg.columns_count)+1=10
        AND ((cfg.columns_count=6 AND MOD(n.seat_index-1,cfg.columns_count) IN (2,3))
          OR (cfg.columns_count=10 AND MOD(n.seat_index-1,cfg.columns_count) IN (2,6))) THEN 'EXIT_ROW'
   WHEN FLOOR((n.seat_index-1)/cfg.columns_count)+1=7
        AND ((cfg.columns_count=6 AND MOD(n.seat_index-1,cfg.columns_count) IN (0,2,3,5))
          OR (cfg.columns_count=10 AND MOD(n.seat_index-1,cfg.columns_count) IN (0,2,6,9))) THEN 'EXTRA_LEGROOM'
   ELSE 'STANDARD'
 END,
 CASE
   WHEN FLOOR((n.seat_index-1)/cfg.columns_count)+1<=3 THEN 12.00
   WHEN FLOOR((n.seat_index-1)/cfg.columns_count)+1=10
        AND ((cfg.columns_count=6 AND MOD(n.seat_index-1,cfg.columns_count) IN (2,3))
          OR (cfg.columns_count=10 AND MOD(n.seat_index-1,cfg.columns_count) IN (2,6))) THEN 24.00
   WHEN FLOOR((n.seat_index-1)/cfg.columns_count)+1=7
        AND ((cfg.columns_count=6 AND MOD(n.seat_index-1,cfg.columns_count) IN (0,2,3,5))
          OR (cfg.columns_count=10 AND MOD(n.seat_index-1,cfg.columns_count) IN (0,2,6,9))) THEN 18.00
   ELSE 0.00
 END
FROM aircraft ac
JOIN (SELECT registration_number,IF(model LIKE '%A350%' OR model LIKE '%787%',10,6) columns_count
      FROM aircraft WHERE registration_number IN ('YR-ROA','YR-ROB','HA-WZA','HA-WZB','D-AILA','D-AILB','F-GKFA','TC-JTA','EI-DAA')) cfg
  ON cfg.registration_number=ac.registration_number
CROSS JOIN (
 SELECT h.digit*100+t.digit*10+o.digit+1 seat_index
 FROM (SELECT 0 digit UNION ALL SELECT 1) h
 CROSS JOIN (SELECT 0 digit UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4 UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9) t
 CROSS JOIN (SELECT 0 digit UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4 UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9) o
) n
WHERE n.seat_index<=ac.total_seats
ON DUPLICATE KEY UPDATE
 cabin_class=IF(EXISTS(SELECT 1 FROM booking_seats booked WHERE booked.aircraft_seat_id=aircraft_seats.id),aircraft_seats.cabin_class,VALUES(cabin_class)),
 seat_type=IF(EXISTS(SELECT 1 FROM booking_seats booked WHERE booked.aircraft_seat_id=aircraft_seats.id),aircraft_seats.seat_type,VALUES(seat_type)),
 `row_number`=IF(EXISTS(SELECT 1 FROM booking_seats booked WHERE booked.aircraft_seat_id=aircraft_seats.id),aircraft_seats.`row_number`,VALUES(`row_number`)),
 seat_column=IF(EXISTS(SELECT 1 FROM booking_seats booked WHERE booked.aircraft_seat_id=aircraft_seats.id),aircraft_seats.seat_column,VALUES(seat_column)),
 seat_category=IF(EXISTS(SELECT 1 FROM booking_seats booked WHERE booked.aircraft_seat_id=aircraft_seats.id),aircraft_seats.seat_category,VALUES(seat_category)),
 additional_price=IF(EXISTS(SELECT 1 FROM booking_seats booked WHERE booked.aircraft_seat_id=aircraft_seats.id),aircraft_seats.additional_price,VALUES(additional_price));

-- A session temporary table holds the stable route templates used by the upserts below.
CREATE TEMPORARY TABLE IF NOT EXISTS demo_seed_routes (
 route_key VARCHAR(40) PRIMARY KEY,
 airline_code VARCHAR(10) NOT NULL, aircraft_registration VARCHAR(30) NOT NULL,
 origin_code CHAR(3) NOT NULL, destination_code CHAR(3) NOT NULL,
 itinerary_flight_number VARCHAR(20) NOT NULL, departure_time TIME NOT NULL,
 segment_one_minutes INT NOT NULL, intermediate_code CHAR(3), layover_minutes INT NOT NULL,
 segment_two_minutes INT NOT NULL, second_airline_code VARCHAR(10), second_aircraft_registration VARCHAR(30),
 segment_one_flight_number VARCHAR(20) NOT NULL, segment_two_flight_number VARCHAR(20)
);
INSERT INTO demo_seed_routes VALUES
('RO-OTP-CLJ','RO','YR-ROA','OTP','CLJ','RO101','06:30:00',55,NULL,0,0,NULL,NULL,'RO101',NULL),
('W6-OTP-CLJ','W6','HA-WZB','OTP','CLJ','W6101','11:10:00',55,NULL,0,0,NULL,NULL,'W6101',NULL),
('RO-OTP-TSR','RO','YR-ROB','OTP','TSR','RO201','08:15:00',60,NULL,0,0,NULL,NULL,'RO201',NULL),
('W6-OTP-IAS','W6','HA-WZA','OTP','IAS','W6201','13:00:00',60,NULL,0,0,NULL,NULL,'W6201',NULL),
('LH-OTP-FRA','LH','D-AILA','OTP','FRA','LH1401','07:00:00',155,NULL,0,0,NULL,NULL,'LH1401',NULL),
('AF-OTP-CDG','AF','F-GKFA','OTP','CDG','AF1089','09:30:00',180,NULL,0,0,NULL,NULL,'AF1089',NULL),
('LH-CLJ-FRA','LH','D-AILA','CLJ','FRA','LH1473','12:10:00',145,NULL,0,0,NULL,NULL,'LH1473',NULL),
('W6-CLJ-LHR','W6','HA-WZA','CLJ','LHR','W6301','15:00:00',200,NULL,0,0,NULL,NULL,'W6301',NULL),
('TK-OTP-IST','TK','TC-JTA','OTP','IST','TK1044','10:40:00',80,NULL,0,0,NULL,NULL,'TK1044',NULL),
('TK-OTP-DXB-VIA-IST','TK','TC-JTA','OTP','DXB','TK1044-TK770','20:20:00',80,'IST',120,300,'TK','TC-JTA','TK1044','TK770'),
('AF-CDG-JFK','AF','F-GKFA','CDG','JFK','AF006','11:00:00',500,NULL,0,0,NULL,NULL,'AF006',NULL),
('LH-FRA-JFK','LH','D-AILB','FRA','JFK','LH400','13:25:00',540,NULL,0,0,NULL,NULL,'LH400',NULL),
('RO-OTP-JFK-VIA-FRA','RO','YR-ROA','OTP','JFK','RO401-LH400','06:45:00',155,'FRA',120,540,'LH','D-AILB','RO401','LH400'),
('RO-CLJ-OTP','RO','YR-ROA','CLJ','OTP','RO102','09:00:00',55,NULL,0,0,NULL,NULL,'RO102',NULL),
('W6-CLJ-OTP','W6','HA-WZB','CLJ','OTP','W6102','17:10:00',55,NULL,0,0,NULL,NULL,'W6102',NULL),
('RO-TSR-OTP','RO','YR-ROB','TSR','OTP','RO202','10:00:00',60,NULL,0,0,NULL,NULL,'RO202',NULL),
('W6-IAS-OTP','W6','HA-WZA','IAS','OTP','W6202','15:00:00',60,NULL,0,0,NULL,NULL,'W6202',NULL),
('LH-FRA-OTP','LH','D-AILA','FRA','OTP','LH1402','10:00:00',155,NULL,0,0,NULL,NULL,'LH1402',NULL),
('AF-CDG-OTP','AF','F-GKFA','CDG','OTP','AF1090','13:00:00',180,NULL,0,0,NULL,NULL,'AF1090',NULL),
('LH-FRA-CLJ','LH','D-AILA','FRA','CLJ','LH1474','15:15:00',145,NULL,0,0,NULL,NULL,'LH1474',NULL),
('W6-LHR-CLJ','W6','HA-WZA','LHR','CLJ','W6302','10:00:00',200,NULL,0,0,NULL,NULL,'W6302',NULL),
('TK-IST-OTP','TK','TC-JTA','IST','OTP','TK1045','12:30:00',80,NULL,0,0,NULL,NULL,'TK1045',NULL),
('TK-DXB-OTP-VIA-IST','TK','TC-JTA','DXB','OTP','TK770-TK1045','04:20:00',300,'IST',120,80,'TK','TC-JTA','TK770','TK1045'),
('AF-JFK-CDG','AF','F-GKFA','JFK','CDG','AF007','18:00:00',500,NULL,0,0,NULL,NULL,'AF007',NULL),
('LH-JFK-FRA','LH','D-AILB','JFK','FRA','LH401','19:15:00',540,NULL,0,0,NULL,NULL,'LH401',NULL),
('LH-JFK-OTP-VIA-FRA','LH','D-AILB','JFK','OTP','LH401-LH1402','18:00:00',540,'FRA',120,155,'LH','D-AILA','LH401','LH1402')
ON DUPLICATE KEY UPDATE airline_code=VALUES(airline_code),aircraft_registration=VALUES(aircraft_registration),
 origin_code=VALUES(origin_code),destination_code=VALUES(destination_code),itinerary_flight_number=VALUES(itinerary_flight_number),
 departure_time=VALUES(departure_time),segment_one_minutes=VALUES(segment_one_minutes),intermediate_code=VALUES(intermediate_code),
 layover_minutes=VALUES(layover_minutes),segment_two_minutes=VALUES(segment_two_minutes),second_airline_code=VALUES(second_airline_code),
 second_aircraft_registration=VALUES(second_aircraft_registration),segment_one_flight_number=VALUES(segment_one_flight_number),
 segment_two_flight_number=VALUES(segment_two_flight_number);

-- Adopt the original demo's 2026/2027 direct flights and their fares by deterministic slot.
-- This avoids retaining a second copy when a database was seeded with the previous data.sql.
UPDATE flights f
JOIN (
 SELECT old.id,r.route_key,ROW_NUMBER() OVER(PARTITION BY r.route_key ORDER BY old.departure_time,old.id) slot_no
 FROM flights old JOIN demo_seed_routes r
  ON old.flight_number=r.itinerary_flight_number
 AND old.airline_id=(SELECT id FROM airlines WHERE code=r.airline_code)
 AND old.aircraft_id=(SELECT id FROM aircraft WHERE registration_number=r.aircraft_registration)
 AND old.origin_airport_id=(SELECT id FROM airports WHERE iata_code=r.origin_code)
 AND old.destination_airport_id=(SELECT id FROM airports WHERE iata_code=r.destination_code)
 WHERE old.seed_key IS NULL AND r.intermediate_code IS NULL
   AND DATE(old.departure_time) IN ('2026-12-18','2027-01-15','2027-02-12','2027-03-12','2027-04-09')
) legacy ON legacy.id=f.id
SET f.seed_key=CONCAT('DEMO-FLIGHT-',legacy.route_key,'-',legacy.slot_no)
WHERE legacy.slot_no<=5;

UPDATE flight_fares ff
JOIN flights f ON f.id=ff.flight_id AND f.seed_key LIKE 'DEMO-FLIGHT-%'
SET ff.seed_key=CONCAT('DEMO-FARE-',f.seed_key,'-',UPPER(ff.fare_name))
WHERE ff.seed_key IS NULL AND ff.fare_name IN ('Basic','Standard','Flex');

-- Five dynamic schedule slots at +7, +35, +63, +91 and +119 days (roughly four months).
INSERT INTO flights (airline_id,aircraft_id,origin_airport_id,destination_airport_id,flight_number,
                     departure_time,arrival_time,number_of_stops,itinerary_complete,seed_key,status)
SELECT al.id,ac.id,origin.id,destination.id,r.itinerary_flight_number,
       TIMESTAMP(DATE_ADD(CURDATE(),INTERVAL d.day_offset DAY),r.departure_time),
       DATE_ADD(TIMESTAMP(DATE_ADD(CURDATE(),INTERVAL d.day_offset DAY),r.departure_time),
                INTERVAL (r.segment_one_minutes + IF(r.intermediate_code IS NULL,0,r.layover_minutes+r.segment_two_minutes)) MINUTE),
       IF(r.intermediate_code IS NULL,0,1),TRUE,CONCAT('DEMO-FLIGHT-',r.route_key,'-',d.slot_no),'SCHEDULED'
FROM demo_seed_routes r
CROSS JOIN (SELECT 1 slot_no,7 day_offset UNION ALL SELECT 2,35 UNION ALL SELECT 3,63 UNION ALL SELECT 4,91 UNION ALL SELECT 5,119) d
JOIN airlines al ON al.code=r.airline_code
JOIN aircraft ac ON ac.registration_number=r.aircraft_registration AND ac.airline_id=al.id
JOIN airports origin ON origin.iata_code=r.origin_code
JOIN airports destination ON destination.iata_code=r.destination_code
WHERE 1=1
ON DUPLICATE KEY UPDATE
 airline_id=IF(EXISTS(SELECT 1 FROM booking_flights bf WHERE bf.flight_id=flights.id),flights.airline_id,VALUES(airline_id)),
 aircraft_id=IF(EXISTS(SELECT 1 FROM booking_flights bf WHERE bf.flight_id=flights.id),flights.aircraft_id,VALUES(aircraft_id)),
 origin_airport_id=IF(EXISTS(SELECT 1 FROM booking_flights bf WHERE bf.flight_id=flights.id),flights.origin_airport_id,VALUES(origin_airport_id)),
 destination_airport_id=IF(EXISTS(SELECT 1 FROM booking_flights bf WHERE bf.flight_id=flights.id),flights.destination_airport_id,VALUES(destination_airport_id)),
 flight_number=IF(EXISTS(SELECT 1 FROM booking_flights bf WHERE bf.flight_id=flights.id),flights.flight_number,VALUES(flight_number)),
 departure_time=IF(EXISTS(SELECT 1 FROM booking_flights bf WHERE bf.flight_id=flights.id),flights.departure_time,VALUES(departure_time)),
 arrival_time=IF(EXISTS(SELECT 1 FROM booking_flights bf WHERE bf.flight_id=flights.id),flights.arrival_time,VALUES(arrival_time)),
 number_of_stops=IF(EXISTS(SELECT 1 FROM booking_flights bf WHERE bf.flight_id=flights.id),flights.number_of_stops,VALUES(number_of_stops)),
 itinerary_complete=TRUE,
 `status`=IF(EXISTS(SELECT 1 FROM booking_flights bf WHERE bf.flight_id=flights.id),flights.`status`,'SCHEDULED');

-- Create/update each leg. The OTP-DXB and OTP-JFK connections change aircraft and/or carrier by segment.
INSERT INTO flight_segments (flight_id,sequence_number,airline_id,aircraft_id,origin_airport_id,destination_airport_id,
                             flight_number,departure_time,arrival_time)
SELECT f.id,1,a1.id,c1.id,o.id,IF(r.intermediate_code IS NULL,d.id,m.id),r.segment_one_flight_number,
       f.departure_time,DATE_ADD(f.departure_time,INTERVAL r.segment_one_minutes MINUTE)
FROM flights f JOIN demo_seed_routes r ON f.seed_key LIKE CONCAT('DEMO-FLIGHT-',r.route_key,'-%')
JOIN airlines a1 ON a1.code=r.airline_code
JOIN aircraft c1 ON c1.registration_number=r.aircraft_registration
JOIN airports o ON o.iata_code=r.origin_code
JOIN airports d ON d.iata_code=r.destination_code
LEFT JOIN airports m ON m.iata_code=r.intermediate_code
WHERE f.seed_key LIKE 'DEMO-FLIGHT-%'
ON DUPLICATE KEY UPDATE airline_id=IF(EXISTS(SELECT 1 FROM booking_flights bf WHERE bf.flight_id=flight_segments.flight_id),flight_segments.airline_id,VALUES(airline_id)),
 aircraft_id=IF(EXISTS(SELECT 1 FROM booking_flights bf WHERE bf.flight_id=flight_segments.flight_id),flight_segments.aircraft_id,VALUES(aircraft_id)),
 origin_airport_id=IF(EXISTS(SELECT 1 FROM booking_flights bf WHERE bf.flight_id=flight_segments.flight_id),flight_segments.origin_airport_id,VALUES(origin_airport_id)),
 destination_airport_id=IF(EXISTS(SELECT 1 FROM booking_flights bf WHERE bf.flight_id=flight_segments.flight_id),flight_segments.destination_airport_id,VALUES(destination_airport_id)),
 flight_number=IF(EXISTS(SELECT 1 FROM booking_flights bf WHERE bf.flight_id=flight_segments.flight_id),flight_segments.flight_number,VALUES(flight_number)),
 departure_time=IF(EXISTS(SELECT 1 FROM booking_flights bf WHERE bf.flight_id=flight_segments.flight_id),flight_segments.departure_time,VALUES(departure_time)),
 arrival_time=IF(EXISTS(SELECT 1 FROM booking_flights bf WHERE bf.flight_id=flight_segments.flight_id),flight_segments.arrival_time,VALUES(arrival_time));

INSERT INTO flight_segments (flight_id,sequence_number,airline_id,aircraft_id,origin_airport_id,destination_airport_id,
                             flight_number,departure_time,arrival_time)
SELECT f.id,2,a2.id,c2.id,m.id,d.id,r.segment_two_flight_number,
       DATE_ADD(f.departure_time,INTERVAL (r.segment_one_minutes+r.layover_minutes) MINUTE),f.arrival_time
FROM flights f JOIN demo_seed_routes r ON f.seed_key LIKE CONCAT('DEMO-FLIGHT-',r.route_key,'-%')
JOIN airlines a2 ON a2.code=r.second_airline_code
JOIN aircraft c2 ON c2.registration_number=r.second_aircraft_registration
JOIN airports m ON m.iata_code=r.intermediate_code
JOIN airports d ON d.iata_code=r.destination_code
WHERE r.intermediate_code IS NOT NULL AND f.seed_key LIKE 'DEMO-FLIGHT-%'
ON DUPLICATE KEY UPDATE airline_id=IF(EXISTS(SELECT 1 FROM booking_flights bf WHERE bf.flight_id=flight_segments.flight_id),flight_segments.airline_id,VALUES(airline_id)),
 aircraft_id=IF(EXISTS(SELECT 1 FROM booking_flights bf WHERE bf.flight_id=flight_segments.flight_id),flight_segments.aircraft_id,VALUES(aircraft_id)),
 origin_airport_id=IF(EXISTS(SELECT 1 FROM booking_flights bf WHERE bf.flight_id=flight_segments.flight_id),flight_segments.origin_airport_id,VALUES(origin_airport_id)),
 destination_airport_id=IF(EXISTS(SELECT 1 FROM booking_flights bf WHERE bf.flight_id=flight_segments.flight_id),flight_segments.destination_airport_id,VALUES(destination_airport_id)),
 flight_number=IF(EXISTS(SELECT 1 FROM booking_flights bf WHERE bf.flight_id=flight_segments.flight_id),flight_segments.flight_number,VALUES(flight_number)),
 departure_time=IF(EXISTS(SELECT 1 FROM booking_flights bf WHERE bf.flight_id=flight_segments.flight_id),flight_segments.departure_time,VALUES(departure_time)),
 arrival_time=IF(EXISTS(SELECT 1 FROM booking_flights bf WHERE bf.flight_id=flight_segments.flight_id),flight_segments.arrival_time,VALUES(arrival_time));

-- Upsert fare snapshots by stable seed key; no fare duplicates on repeated imports.
INSERT INTO flight_fares (flight_id,fare_name,price,currency,personal_item_included,cabin_bag_included,
                          checked_bags_included,checked_bag_weight_kg,changes_allowed,refund_allowed,seed_key)
SELECT f.id,option_row.fare_name,
 ROUND((CASE WHEN f.destination_airport_id=(SELECT id FROM airports WHERE iata_code='JFK') THEN 380.00
             WHEN f.destination_airport_id=(SELECT id FROM airports WHERE iata_code='DXB') THEN 290.00
             WHEN f.destination_airport_id IN (SELECT id FROM airports WHERE iata_code IN ('FRA','CDG','LHR')) THEN 145.00
             ELSE 75.00 END + CASE WHEN al.code IN ('LH','AF','TK') THEN 55.00 WHEN al.code='RO' THEN 20.00 ELSE 0.00 END)*option_row.price_factor,2),
 'EUR',TRUE,option_row.cabin_bag_included,option_row.checked_bags_included,
 IF(option_row.checked_bags_included>0,23.00,NULL),option_row.changes_allowed,
 -- C-16 (V10): the Basic fare is the bookable base ticket; it is refundable on the OTP<->CDG and OTP<->LHR demo routes.
 option_row.refund_allowed OR (option_row.fare_name='Basic' AND (SELECT CONCAT(o.iata_code,'-',d.iata_code) FROM airports o JOIN airports d
   ON d.id=f.destination_airport_id WHERE o.id=f.origin_airport_id) IN ('OTP-CDG','CDG-OTP','OTP-LHR','LHR-OTP')),
 CONCAT('DEMO-FARE-',f.seed_key,'-',UPPER(option_row.fare_name))
FROM flights f JOIN airlines al ON al.id=f.airline_id
CROSS JOIN (SELECT 'Basic' fare_name,1.00 price_factor,FALSE cabin_bag_included,0 checked_bags_included,FALSE changes_allowed,FALSE refund_allowed
 UNION ALL SELECT 'Standard',1.35,TRUE,1,TRUE,FALSE
 UNION ALL SELECT 'Flex',2.10,TRUE,2,TRUE,TRUE) option_row
WHERE f.seed_key LIKE 'DEMO-FLIGHT-%'
ON DUPLICATE KEY UPDATE flight_id=VALUES(flight_id),fare_name=VALUES(fare_name),price=VALUES(price),currency=VALUES(currency),
 personal_item_included=VALUES(personal_item_included),cabin_bag_included=VALUES(cabin_bag_included),
 checked_bags_included=VALUES(checked_bags_included),checked_bag_weight_kg=VALUES(checked_bag_weight_kg),
 changes_allowed=VALUES(changes_allowed),refund_allowed=VALUES(refund_allowed);

-- Associate relevant services with every seed itinerary. The composite primary key makes reruns safe.
INSERT INTO flight_services (flight_id,service_id)
SELECT f.id,s.id FROM flights f JOIN services s ON s.name IN ('In-flight meal','Seat selection')
WHERE f.seed_key LIKE 'DEMO-FLIGHT-%'
UNION
SELECT f.id,s.id FROM flights f JOIN services s
 ON (s.name='Onboard Wi-Fi' AND TIMESTAMPDIFF(MINUTE,f.departure_time,f.arrival_time)>=120)
 OR (s.name='In-flight entertainment' AND TIMESTAMPDIFF(MINUTE,f.departure_time,f.arrival_time)>=240)
 OR (s.name='Priority boarding' AND f.number_of_stops>0)
WHERE f.seed_key LIKE 'DEMO-FLIGHT-%'
ON DUPLICATE KEY UPDATE service_id=VALUES(service_id);

-- Keep all legacy fare rows for compatibility, but expose only the cheapest seed fare as the single base ticket.
UPDATE flight_fares SET base_ticket=FALSE WHERE seed_key LIKE 'DEMO-FARE-%';
UPDATE flight_fares base_fare
JOIN (
    SELECT flight_id, MIN(price) minimum_price
    FROM flight_fares
    WHERE seed_key LIKE 'DEMO-FARE-%'
    GROUP BY flight_id
) cheapest ON cheapest.flight_id=base_fare.flight_id AND cheapest.minimum_price=base_fare.price
SET base_fare.base_ticket=TRUE
WHERE base_fare.seed_key LIKE 'DEMO-FARE-%';

-- Configure missing paid add-on prices for existing demo flights without overwriting airline prices.
INSERT INTO flight_addon_prices (flight_id,addon_id,price,currency)
SELECT f.id,a.id,a.price,base_fare.currency
FROM flights f
JOIN flight_fares base_fare ON base_fare.flight_id=f.id AND base_fare.base_ticket=TRUE
CROSS JOIN addons a
LEFT JOIN flight_addon_prices current_offer ON current_offer.flight_id=f.id AND current_offer.addon_id=a.id
WHERE current_offer.id IS NULL AND a.price>0;

COMMIT;


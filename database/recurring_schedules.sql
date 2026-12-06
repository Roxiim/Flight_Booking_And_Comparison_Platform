-- Repeatable fictional schedule definitions. Apply after V3 and data.sql.
-- The application materializes each matching service date as a real flight instance.
USE flight_booking_db;
START TRANSACTION;

INSERT INTO flight_schedules (
    schedule_key, airline_id, aircraft_id, origin_airport_id, destination_airport_id,
    connection_airport_id, connection_airline_id, connection_aircraft_id,
    flight_number, connection_flight_number, departure_time,
    first_leg_duration_minutes, layover_minutes, second_leg_duration_minutes,
    recurrence_type, recurrence_interval_days, effective_start_date, effective_end_date,
    active, base_fare_price, currency, price_variation_percent
)
SELECT s.schedule_key, airline.id, aircraft.id, origin.id, destination.id,
       connection.id, connection_airline.id, connection_aircraft.id,
       s.flight_number, s.connection_flight_number, s.departure_time,
       s.first_leg_duration_minutes, s.layover_minutes, s.second_leg_duration_minutes,
       s.recurrence_type, s.recurrence_interval_days, CURDATE(), NULL,
       TRUE, s.base_fare_price, 'EUR', 20.00
FROM (
    SELECT 'DEMO-SCH-RO-OTP-CLJ-1' schedule_key,'RO' airline,'YR-ROA' aircraft,'OTP' origin,'CLJ' destination,NULL connection,NULL connection_airline,NULL connection_aircraft,'RO111' flight_number,NULL connection_flight_number,'08:00:00' departure_time,55 first_leg_duration_minutes,0 layover_minutes,0 second_leg_duration_minutes,'WEEKLY' recurrence_type,NULL recurrence_interval_days,59.00 base_fare_price,'MONDAY,THURSDAY' days
    UNION ALL SELECT 'DEMO-SCH-W6-OTP-CLJ-1','W6','HA-WZB','OTP','CLJ',NULL,NULL,NULL,'W6111',NULL,'14:15:00',55,0,0,'WEEKLY',NULL,49.00,'TUESDAY,SATURDAY'
    UNION ALL SELECT 'DEMO-SCH-RO-OTP-TSR-1','RO','YR-ROB','OTP','TSR',NULL,NULL,NULL,'RO211',NULL,'17:00:00',60,0,0,'WEEKLY',NULL,54.00,'MONDAY,WEDNESDAY'
    UNION ALL SELECT 'DEMO-SCH-W6-OTP-IAS-1','W6','HA-WZA','OTP','IAS',NULL,NULL,NULL,'W6211',NULL,'09:20:00',60,0,0,'WEEKLY',NULL,45.00,'TUESDAY,FRIDAY'
    UNION ALL SELECT 'DEMO-SCH-LH-OTP-FRA-1','LH','D-AILA','OTP','FRA',NULL,NULL,NULL,'LH1411',NULL,'12:00:00',155,0,0,'WEEKLY',NULL,135.00,'MONDAY'
    UNION ALL SELECT 'DEMO-SCH-AF-OTP-CDG-1','AF','F-GKFA','OTP','CDG',NULL,NULL,NULL,'AF1091',NULL,'14:45:00',180,0,0,'WEEKLY',NULL,139.00,'WEDNESDAY'
    UNION ALL SELECT 'DEMO-SCH-LH-CLJ-FRA-1','LH','D-AILA','CLJ','FRA',NULL,NULL,NULL,'LH1481',NULL,'16:30:00',145,0,0,'WEEKLY',NULL,129.00,'TUESDAY'
    UNION ALL SELECT 'DEMO-SCH-W6-CLJ-LHR-1','W6','HA-WZA','CLJ','LHR',NULL,NULL,NULL,'W6311',NULL,'08:30:00',200,0,0,'WEEKLY',NULL,109.00,'MONDAY'
    UNION ALL SELECT 'DEMO-SCH-TK-OTP-IST-1','TK','TC-JTA','OTP','IST',NULL,NULL,NULL,'TK1054',NULL,'13:10:00',80,0,0,'WEEKLY',NULL,99.00,'TUESDAY'
    UNION ALL SELECT 'DEMO-SCH-TK-OTP-DXB-1','TK','TC-JTA','OTP','DXB','IST','TK','TC-JTA','TK1064','TK772','22:00:00',80,130,300,'WEEKLY',NULL,249.00,'WEDNESDAY'
    UNION ALL SELECT 'DEMO-SCH-TK-CLJ-DXB-1','TK','TC-JTA','CLJ','DXB','IST','TK','TC-JTA','TK2101','TK772','07:00:00',100,130,270,'WEEKLY',NULL,269.00,'TUESDAY'
    UNION ALL SELECT 'DEMO-SCH-AF-CDG-JFK-1','AF','F-GKFA','CDG','JFK',NULL,NULL,NULL,'AF008',NULL,'15:30:00',500,0,0,'WEEKLY',NULL,369.00,'FRIDAY'
    UNION ALL SELECT 'DEMO-SCH-LH-FRA-JFK-1','LH','D-AILB','FRA','JFK',NULL,NULL,NULL,'LH402',NULL,'09:40:00',540,0,0,'WEEKLY',NULL,379.00,'TUESDAY'
    UNION ALL SELECT 'DEMO-SCH-RO-OTP-JFK-1','RO','YR-ROA','OTP','JFK','FRA','LH','D-AILB','RO411','LH402','23:00:00',155,120,540,'INTERVAL',4,349.00,''
    UNION ALL SELECT 'DEMO-SCH-LH-OTP-AMS-1','LH','D-AILA','OTP','AMS',NULL,NULL,NULL,'LH1421',NULL,'06:20:00',155,0,0,'WEEKLY',NULL,129.00,'THURSDAY'
    UNION ALL SELECT 'DEMO-SCH-AF-OTP-FCO-1','AF','F-GKFA','OTP','FCO',NULL,NULL,NULL,'AF1101',NULL,'11:35:00',145,0,0,'WEEKLY',NULL,119.00,'SUNDAY'
    UNION ALL SELECT 'DEMO-SCH-TK-IST-DXB-1','TK','TC-JTA','IST','DXB',NULL,NULL,NULL,'TK774',NULL,'16:00:00',270,0,0,'WEEKLY',NULL,199.00,'SATURDAY'
    UNION ALL SELECT 'DEMO-SCH-W6-LHR-AMS-1','W6','HA-WZA','LHR','AMS',NULL,NULL,NULL,'W6411',NULL,'07:15:00',75,0,0,'WEEKLY',NULL,69.00,'WEDNESDAY'
    UNION ALL SELECT 'DEMO-SCH-RO-CLJ-ATH-1','RO','YR-ROB','CLJ','ATH',NULL,NULL,NULL,'RO311',NULL,'10:50:00',105,0,0,'WEEKLY',NULL,99.00,'FRIDAY'
    UNION ALL SELECT 'DEMO-SCH-TK-OTP-VIE-1','TK','TC-JTA','OTP','VIE',NULL,NULL,NULL,'TK1074',NULL,'18:25:00',105,0,0,'WEEKLY',NULL,104.00,'SUNDAY'
    UNION ALL SELECT 'DEMO-SCH-AF-CDG-MAD-1','AF','F-GKFA','CDG','MAD',NULL,NULL,NULL,'AF1121',NULL,'09:05:00',125,0,0,'WEEKLY',NULL,109.00,'SATURDAY'
    UNION ALL SELECT 'DEMO-SCH-LH-AMS-FRA-1','LH','D-AILA','AMS','FRA',NULL,NULL,NULL,'LH1431',NULL,'20:10:00',65,0,0,'INTERVAL',5,79.00,''
    UNION ALL SELECT 'DEMO-SCH-W6-IAS-FCO-1','W6','HA-WZB','IAS','FCO',NULL,NULL,NULL,'W6511',NULL,'12:40:00',165,0,0,'WEEKLY',NULL,119.00,'THURSDAY'
    UNION ALL SELECT 'DEMO-SCH-RO-CLJ-OTP-1','RO','YR-ROA','CLJ','OTP',NULL,NULL,NULL,'RO112',NULL,'17:20:00',55,0,0,'WEEKLY',NULL,59.00,'TUESDAY,FRIDAY'
    UNION ALL SELECT 'DEMO-SCH-W6-OTP-CLJ-RETURN-1','W6','HA-WZB','OTP','CLJ',NULL,NULL,NULL,'W6112',NULL,'18:20:00',55,0,0,'WEEKLY',NULL,49.00,'WEDNESDAY,SUNDAY'
    UNION ALL SELECT 'DEMO-SCH-RO-TSR-OTP-1','RO','YR-ROB','TSR','OTP',NULL,NULL,NULL,'RO212',NULL,'12:00:00',60,0,0,'WEEKLY',NULL,54.00,'TUESDAY,THURSDAY'
    UNION ALL SELECT 'DEMO-SCH-W6-IAS-OTP-1','W6','HA-WZA','IAS','OTP',NULL,NULL,NULL,'W6212',NULL,'16:20:00',60,0,0,'WEEKLY',NULL,45.00,'WEDNESDAY,SATURDAY'
    UNION ALL SELECT 'DEMO-SCH-LH-FRA-OTP-1','LH','D-AILA','FRA','OTP',NULL,NULL,NULL,'LH1412',NULL,'16:00:00',155,0,0,'WEEKLY',NULL,135.00,'TUESDAY'
    UNION ALL SELECT 'DEMO-SCH-AF-CDG-OTP-1','AF','F-GKFA','CDG','OTP',NULL,NULL,NULL,'AF1092',NULL,'17:45:00',180,0,0,'WEEKLY',NULL,139.00,'THURSDAY'
    UNION ALL SELECT 'DEMO-SCH-LH-FRA-CLJ-1','LH','D-AILA','FRA','CLJ',NULL,NULL,NULL,'LH1482',NULL,'18:30:00',145,0,0,'WEEKLY',NULL,129.00,'WEDNESDAY'
    UNION ALL SELECT 'DEMO-SCH-W6-LHR-CLJ-1','W6','HA-WZA','LHR','CLJ',NULL,NULL,NULL,'W6312',NULL,'13:00:00',200,0,0,'WEEKLY',NULL,109.00,'TUESDAY'
    UNION ALL SELECT 'DEMO-SCH-TK-IST-OTP-1','TK','TC-JTA','IST','OTP',NULL,NULL,NULL,'TK1055',NULL,'15:00:00',80,0,0,'WEEKLY',NULL,99.00,'WEDNESDAY'
    UNION ALL SELECT 'DEMO-SCH-TK-DXB-OTP-1','TK','TC-JTA','DXB','OTP','IST','TK','TC-JTA','TK772','TK1064','03:30:00',270,130,80,'WEEKLY',NULL,249.00,'FRIDAY'
    UNION ALL SELECT 'DEMO-SCH-TK-DXB-CLJ-1','TK','TC-JTA','DXB','CLJ','IST','TK','TC-JTA','TK772','TK2102','02:00:00',270,140,100,'WEEKLY',NULL,269.00,'SATURDAY'
    UNION ALL SELECT 'DEMO-SCH-AF-JFK-CDG-1','AF','F-GKFA','JFK','CDG',NULL,NULL,NULL,'AF009',NULL,'18:30:00',500,0,0,'WEEKLY',NULL,369.00,'SATURDAY'
    UNION ALL SELECT 'DEMO-SCH-LH-JFK-FRA-1','LH','D-AILB','JFK','FRA',NULL,NULL,NULL,'LH403',NULL,'18:40:00',540,0,0,'WEEKLY',NULL,379.00,'WEDNESDAY'
    UNION ALL SELECT 'DEMO-SCH-LH-JFK-OTP-1','LH','D-AILB','JFK','OTP','FRA','LH','D-AILA','LH403','LH1412','18:00:00',540,120,155,'INTERVAL',4,349.00,''
    UNION ALL SELECT 'DEMO-SCH-LH-AMS-OTP-1','LH','D-AILA','AMS','OTP',NULL,NULL,NULL,'LH1422',NULL,'09:20:00',155,0,0,'WEEKLY',NULL,129.00,'FRIDAY'
    UNION ALL SELECT 'DEMO-SCH-AF-FCO-OTP-1','AF','F-GKFA','FCO','OTP',NULL,NULL,NULL,'AF1102',NULL,'15:00:00',145,0,0,'WEEKLY',NULL,119.00,'MONDAY'
    UNION ALL SELECT 'DEMO-SCH-TK-DXB-IST-1','TK','TC-JTA','DXB','IST',NULL,NULL,NULL,'TK773',NULL,'02:00:00',270,0,0,'WEEKLY',NULL,199.00,'SUNDAY'
    UNION ALL SELECT 'DEMO-SCH-W6-AMS-LHR-1','W6','HA-WZA','AMS','LHR',NULL,NULL,NULL,'W6412',NULL,'11:00:00',75,0,0,'WEEKLY',NULL,69.00,'THURSDAY'
    UNION ALL SELECT 'DEMO-SCH-RO-ATH-CLJ-1','RO','YR-ROB','ATH','CLJ',NULL,NULL,NULL,'RO312',NULL,'14:00:00',105,0,0,'WEEKLY',NULL,99.00,'SATURDAY'
    UNION ALL SELECT 'DEMO-SCH-TK-VIE-OTP-1','TK','TC-JTA','VIE','OTP',NULL,NULL,NULL,'TK1075',NULL,'20:30:00',105,0,0,'WEEKLY',NULL,104.00,'MONDAY'
    UNION ALL SELECT 'DEMO-SCH-AF-MAD-CDG-1','AF','F-GKFA','MAD','CDG',NULL,NULL,NULL,'AF1122',NULL,'12:00:00',125,0,0,'WEEKLY',NULL,109.00,'SUNDAY'
    UNION ALL SELECT 'DEMO-SCH-W6-FCO-IAS-1','W6','HA-WZB','FCO','IAS',NULL,NULL,NULL,'W6512',NULL,'16:30:00',165,0,0,'WEEKLY',NULL,119.00,'FRIDAY'
    UNION ALL SELECT 'DEMO-SCH-LH-FRA-AMS-1','LH','D-AILA','FRA','AMS',NULL,NULL,NULL,'LH1432',NULL,'06:20:00',65,0,0,'WEEKLY',NULL,79.00,'SATURDAY'
) s
JOIN airlines airline ON airline.code=s.airline
JOIN aircraft aircraft ON aircraft.registration_number=s.aircraft AND aircraft.airline_id=airline.id
JOIN airports origin ON origin.iata_code=s.origin
JOIN airports destination ON destination.iata_code=s.destination
LEFT JOIN airports connection ON connection.iata_code=s.connection
LEFT JOIN airlines connection_airline ON connection_airline.code=s.connection_airline
LEFT JOIN aircraft connection_aircraft ON connection_aircraft.registration_number=s.connection_aircraft
ON DUPLICATE KEY UPDATE
    airline_id=VALUES(airline_id), aircraft_id=VALUES(aircraft_id), origin_airport_id=VALUES(origin_airport_id),
    destination_airport_id=VALUES(destination_airport_id), connection_airport_id=VALUES(connection_airport_id),
    connection_airline_id=VALUES(connection_airline_id), connection_aircraft_id=VALUES(connection_aircraft_id),
    flight_number=VALUES(flight_number), connection_flight_number=VALUES(connection_flight_number),
    departure_time=VALUES(departure_time), first_leg_duration_minutes=VALUES(first_leg_duration_minutes),
    layover_minutes=VALUES(layover_minutes), second_leg_duration_minutes=VALUES(second_leg_duration_minutes),
    recurrence_type=VALUES(recurrence_type), recurrence_interval_days=VALUES(recurrence_interval_days),
    effective_start_date=flight_schedules.effective_start_date, effective_end_date=VALUES(effective_end_date),
    active=VALUES(active), base_fare_price=VALUES(base_fare_price), currency=VALUES(currency),
    price_variation_percent=VALUES(price_variation_percent);

-- Additional fictional daily network and competitive itinerary programs.
-- One generated dated itinerary per schedule/day keeps every route-date below four options.
INSERT INTO flight_schedules (schedule_key,airline_id,aircraft_id,origin_airport_id,destination_airport_id,connection_airport_id,connection_airline_id,connection_aircraft_id,flight_number,connection_flight_number,departure_time,first_leg_duration_minutes,layover_minutes,second_leg_duration_minutes,recurrence_type,recurrence_interval_days,effective_start_date,effective_end_date,active,base_fare_price,currency,price_variation_percent)
SELECT s.schedule_key,a.id,ac.id,o.id,d.id,x.id,xa.id,xac.id,s.flight_number,s.connection_flight_number,s.departure_time,s.first_minutes,s.layover_minutes,s.second_minutes,'DAILY',NULL,CURDATE(),NULL,TRUE,s.base_fare_price,'EUR',20.00
FROM (
    SELECT 'FR-OTP-LGW' AS schedule_key, 'FR' AS airline_code, 'EI-DAA' AS aircraft_registration, 'OTP' AS origin_code, 'LGW' AS destination_code, NULL AS connection_code, NULL AS connection_airline_code, NULL AS connection_aircraft_registration, 'FR2101' AS flight_number, NULL AS connection_flight_number, '06:40' AS departure_time, 205 AS first_minutes, 0 AS layover_minutes, 0 AS second_minutes, 79 AS base_fare_price
    UNION ALL SELECT 'FR-LGW-OTP', 'FR', 'EI-DAA', 'LGW', 'OTP', NULL, NULL, NULL, 'FR2102', NULL, '11:00', 190, 0, 0, 82
    UNION ALL SELECT 'W6-OTP-ORY', 'W6', 'HA-WZA', 'OTP', 'ORY', NULL, NULL, NULL, 'W6301', NULL, '09:10', 175, 0, 0, 95
    UNION ALL SELECT 'W6-ORY-OTP', 'W6', 'HA-WZA', 'ORY', 'OTP', NULL, NULL, NULL, 'W6302', NULL, '14:00', 165, 0, 0, 92
    UNION ALL SELECT 'LH-OTP-MXP', 'LH', 'D-AILA', 'OTP', 'MXP', NULL, NULL, NULL, 'LH1501', NULL, '08:20', 145, 0, 0, 149
    UNION ALL SELECT 'LH-MXP-OTP', 'LH', 'D-AILA', 'MXP', 'OTP', NULL, NULL, NULL, 'LH1502', NULL, '13:00', 140, 0, 0, 145
    UNION ALL SELECT 'FR-OTP-BRU', 'FR', 'EI-DAA', 'OTP', 'BRU', NULL, NULL, NULL, 'FR2201', NULL, '07:30', 165, 0, 0, 74
    UNION ALL SELECT 'FR-BRU-OTP', 'FR', 'EI-DAA', 'BRU', 'OTP', NULL, NULL, NULL, 'FR2202', NULL, '12:00', 155, 0, 0, 76
    UNION ALL SELECT 'W6-OTP-BCN', 'W6', 'HA-WZA', 'OTP', 'BCN', NULL, NULL, NULL, 'W6401', NULL, '07:20', 205, 0, 0, 115
    UNION ALL SELECT 'W6-BCN-OTP', 'W6', 'HA-WZA', 'BCN', 'OTP', NULL, NULL, NULL, 'W6402', NULL, '12:00', 195, 0, 0, 112
    UNION ALL SELECT 'FR-CLJ-BCN', 'FR', 'EI-DAA', 'CLJ', 'BCN', NULL, NULL, NULL, 'FR2301', NULL, '10:10', 205, 0, 0, 99
    UNION ALL SELECT 'FR-BCN-CLJ', 'FR', 'EI-DAA', 'BCN', 'CLJ', NULL, NULL, NULL, 'FR2302', NULL, '15:00', 195, 0, 0, 102
    UNION ALL SELECT 'LH-CLJ-MAD', 'LH', 'D-AILA', 'CLJ', 'MAD', NULL, NULL, NULL, 'LH1601', NULL, '08:15', 210, 0, 0, 179
    UNION ALL SELECT 'LH-MAD-CLJ', 'LH', 'D-AILA', 'MAD', 'CLJ', NULL, NULL, NULL, 'LH1602', NULL, '13:30', 200, 0, 0, 175
    UNION ALL SELECT 'TK-TSR-VIE', 'TK', 'TC-JTA', 'TSR', 'VIE', NULL, NULL, NULL, 'TK1801', NULL, '09:20', 105, 0, 0, 119
    UNION ALL SELECT 'TK-VIE-TSR', 'TK', 'TC-JTA', 'VIE', 'TSR', NULL, NULL, NULL, 'TK1802', NULL, '13:30', 100, 0, 0, 115
    UNION ALL SELECT 'TK-IAS-VIE', 'TK', 'TC-JTA', 'IAS', 'VIE', NULL, NULL, NULL, 'TK1811', NULL, '10:20', 115, 0, 0, 125
    UNION ALL SELECT 'TK-VIE-IAS', 'TK', 'TC-JTA', 'VIE', 'IAS', NULL, NULL, NULL, 'TK1812', NULL, '15:00', 110, 0, 0, 123
    UNION ALL SELECT 'LH-IST-LHR', 'LH', 'D-AILA', 'IST', 'LHR', NULL, NULL, NULL, 'LH1701', NULL, '11:10', 250, 0, 0, 229
    UNION ALL SELECT 'LH-LHR-IST', 'LH', 'D-AILA', 'LHR', 'IST', NULL, NULL, NULL, 'LH1702', NULL, '17:00', 235, 0, 0, 225
    UNION ALL SELECT 'LH-OTP-LHR', 'LH', 'D-AILA', 'OTP', 'LHR', NULL, NULL, NULL, 'LH1711', NULL, '07:40', 210, 0, 0, 169
    UNION ALL SELECT 'LH-LHR-OTP', 'LH', 'D-AILA', 'LHR', 'OTP', NULL, NULL, NULL, 'LH1712', NULL, '13:30', 195, 0, 0, 165
    UNION ALL SELECT 'LH-OTP-CDG', 'LH', 'D-AILA', 'OTP', 'CDG', NULL, NULL, NULL, 'LH1721', NULL, '06:50', 180, 0, 0, 155
    UNION ALL SELECT 'LH-CDG-OTP', 'LH', 'D-AILA', 'CDG', 'OTP', NULL, NULL, NULL, 'LH1722', NULL, '12:00', 170, 0, 0, 152
    UNION ALL SELECT 'W6-OTP-FCO', 'W6', 'HA-WZA', 'OTP', 'FCO', NULL, NULL, NULL, 'W6501', NULL, '08:10', 145, 0, 0, 89
    UNION ALL SELECT 'W6-FCO-OTP', 'W6', 'HA-WZA', 'FCO', 'OTP', NULL, NULL, NULL, 'W6502', NULL, '13:20', 140, 0, 0, 91
    UNION ALL SELECT 'TK-OTP-JFK-IST', 'TK', 'TC-JTA', 'OTP', 'JFK', 'IST', 'TK', 'TC-JTA', 'TK1901', 'TK001', '06:10', 80, 115, 600, 399
    UNION ALL SELECT 'TK-JFK-OTP-IST', 'TK', 'TC-JTA', 'JFK', 'OTP', 'IST', 'TK', 'TC-JTA', 'TK002', 'TK1902', '18:20', 600, 125, 85, 409
    UNION ALL SELECT 'LH-CLJ-JFK-FRA', 'LH', 'D-AILA', 'CLJ', 'JFK', 'FRA', 'LH', 'D-AILB', 'LH2001', 'LH400', '05:50', 145, 95, 540, 379
    UNION ALL SELECT 'LH-JFK-CLJ-FRA', 'LH', 'D-AILB', 'JFK', 'CLJ', 'FRA', 'LH', 'D-AILA', 'LH401', 'LH2002', '18:10', 540, 100, 145, 389
    UNION ALL SELECT 'TK-CLJ-JFK-IST', 'TK', 'TC-JTA', 'CLJ', 'JFK', 'IST', 'TK', 'TC-JTA', 'TK2001', 'TK001', '07:10', 100, 145, 600, 369
    UNION ALL SELECT 'TK-JFK-CLJ-IST', 'TK', 'TC-JTA', 'JFK', 'CLJ', 'IST', 'TK', 'TC-JTA', 'TK002', 'TK2002', '18:30', 600, 130, 105, 379
    UNION ALL SELECT 'LH-CLJ-FCO-VIE', 'LH', 'D-AILA', 'CLJ', 'FCO', 'VIE', 'LH', 'D-AILA', 'LH2101', 'LH2102', '06:20', 100, 80, 110, 139
    UNION ALL SELECT 'LH-FCO-CLJ-VIE', 'LH', 'D-AILA', 'FCO', 'CLJ', 'VIE', 'LH', 'D-AILA', 'LH2103', 'LH2104', '16:30', 110, 90, 100, 145
    UNION ALL SELECT 'AF-CLJ-CDG-OTP', 'AF', 'F-GKFA', 'CLJ', 'CDG', 'OTP', 'AF', 'F-GKFA', 'AF2201', 'AF1091', '07:00', 165, 95, 180, 159
    UNION ALL SELECT 'AF-CDG-CLJ-OTP', 'AF', 'F-GKFA', 'CDG', 'CLJ', 'OTP', 'AF', 'F-GKFA', 'AF1092', 'AF2202', '13:00', 180, 90, 165, 165
    UNION ALL SELECT 'LH-CLJ-VIE-CDG', 'LH', 'D-AILA', 'CLJ', 'CDG', 'VIE', 'LH', 'D-AILA', 'LH2301', 'LH2302', '08:00', 100, 105, 125, 169
    UNION ALL SELECT 'LH-CDG-CLJ-VIE', 'LH', 'D-AILA', 'CDG', 'CLJ', 'VIE', 'LH', 'D-AILA', 'LH2303', 'LH2304', '15:00', 125, 100, 100, 175
) s
JOIN airlines a ON a.code=s.airline_code
JOIN aircraft ac ON ac.registration_number=s.aircraft_registration AND ac.airline_id=a.id
JOIN airports o ON o.iata_code=s.origin_code
JOIN airports d ON d.iata_code=s.destination_code
LEFT JOIN airports x ON x.iata_code=s.connection_code
LEFT JOIN airlines xa ON xa.code=s.connection_airline_code
LEFT JOIN aircraft xac ON xac.registration_number=s.connection_aircraft_registration
ON DUPLICATE KEY UPDATE airline_id=VALUES(airline_id),aircraft_id=VALUES(aircraft_id),origin_airport_id=VALUES(origin_airport_id),destination_airport_id=VALUES(destination_airport_id),connection_airport_id=VALUES(connection_airport_id),connection_airline_id=VALUES(connection_airline_id),connection_aircraft_id=VALUES(connection_aircraft_id),flight_number=VALUES(flight_number),connection_flight_number=VALUES(connection_flight_number),departure_time=VALUES(departure_time),first_leg_duration_minutes=VALUES(first_leg_duration_minutes),layover_minutes=VALUES(layover_minutes),second_leg_duration_minutes=VALUES(second_leg_duration_minutes),recurrence_type='DAILY',recurrence_interval_days=NULL,effective_start_date=flight_schedules.effective_start_date,effective_end_date=NULL,active=TRUE,base_fare_price=VALUES(base_fare_price),currency='EUR',price_variation_percent=20.00;

-- Extra airline competition on OTP–FRA and a direct-vs-connection choice on OTP–LHR.
INSERT INTO flight_schedules (schedule_key,airline_id,aircraft_id,origin_airport_id,destination_airport_id,connection_airport_id,connection_airline_id,connection_aircraft_id,flight_number,connection_flight_number,departure_time,first_leg_duration_minutes,layover_minutes,second_leg_duration_minutes,recurrence_type,recurrence_interval_days,effective_start_date,effective_end_date,active,base_fare_price,currency,price_variation_percent)
SELECT s.schedule_key,a.id,ac.id,o.id,d.id,x.id,xa.id,xac.id,s.flight_number,s.connection_flight_number,s.departure_time,s.first_minutes,s.layover_minutes,s.second_minutes,'DAILY',NULL,CURDATE(),NULL,TRUE,s.base_fare_price,'EUR',20.00
FROM (
    SELECT 'RO-OTP-FRA-ALT' AS schedule_key, 'RO' AS airline_code, 'YR-ROA' AS aircraft_registration, 'OTP' AS origin_code, 'FRA' AS destination_code, NULL AS connection_code, NULL AS connection_airline_code, NULL AS connection_aircraft_registration, 'RO511' AS flight_number, NULL AS connection_flight_number, '16:10' AS departure_time, 160 AS first_minutes, 0 AS layover_minutes, 0 AS second_minutes, 119 AS base_fare_price
    UNION ALL SELECT 'RO-FRA-OTP-ALT', 'RO', 'YR-ROA', 'FRA', 'OTP', NULL, NULL, NULL, 'RO512', NULL, '10:40', 155, 0, 0, 125
    UNION ALL SELECT 'TK-OTP-LHR-VIA-IST', 'TK', 'TC-JTA', 'OTP', 'LHR', 'IST', 'TK', 'TC-JTA', 'TK2211', 'TK008', '06:20', 80, 100, 240, 149
    UNION ALL SELECT 'TK-LHR-OTP-VIA-IST', 'TK', 'TC-JTA', 'LHR', 'OTP', 'IST', 'TK', 'TC-JTA', 'TK009', 'TK2212', '15:30', 240, 110, 80, 155
) s
JOIN airlines a ON a.code=s.airline_code
JOIN aircraft ac ON ac.registration_number=s.aircraft_registration AND ac.airline_id=a.id
JOIN airports o ON o.iata_code=s.origin_code
JOIN airports d ON d.iata_code=s.destination_code
LEFT JOIN airports x ON x.iata_code=s.connection_code
LEFT JOIN airlines xa ON xa.code=s.connection_airline_code
LEFT JOIN aircraft xac ON xac.registration_number=s.connection_aircraft_registration
ON DUPLICATE KEY UPDATE airline_id=VALUES(airline_id),aircraft_id=VALUES(aircraft_id),origin_airport_id=VALUES(origin_airport_id),destination_airport_id=VALUES(destination_airport_id),connection_airport_id=VALUES(connection_airport_id),connection_airline_id=VALUES(connection_airline_id),connection_aircraft_id=VALUES(connection_aircraft_id),flight_number=VALUES(flight_number),connection_flight_number=VALUES(connection_flight_number),departure_time=VALUES(departure_time),first_leg_duration_minutes=VALUES(first_leg_duration_minutes),layover_minutes=VALUES(layover_minutes),second_leg_duration_minutes=VALUES(second_leg_duration_minutes),recurrence_type='DAILY',recurrence_interval_days=NULL,effective_start_date=flight_schedules.effective_start_date,effective_end_date=NULL,active=TRUE,base_fare_price=VALUES(base_fare_price),currency='EUR',price_variation_percent=20.00;

INSERT INTO flight_schedule_days (schedule_id, day_of_week)
SELECT schedule.id, days.day_name
FROM (
    SELECT 'DEMO-SCH-RO-OTP-CLJ-1' schedule_key,'MONDAY' day_name UNION ALL SELECT 'DEMO-SCH-RO-OTP-CLJ-1','THURSDAY'
    UNION ALL SELECT 'DEMO-SCH-W6-OTP-CLJ-1','TUESDAY' UNION ALL SELECT 'DEMO-SCH-W6-OTP-CLJ-1','SATURDAY'
    UNION ALL SELECT 'DEMO-SCH-RO-OTP-TSR-1','MONDAY' UNION ALL SELECT 'DEMO-SCH-RO-OTP-TSR-1','WEDNESDAY'
    UNION ALL SELECT 'DEMO-SCH-W6-OTP-IAS-1','TUESDAY' UNION ALL SELECT 'DEMO-SCH-W6-OTP-IAS-1','FRIDAY'
    UNION ALL SELECT 'DEMO-SCH-LH-OTP-FRA-1','MONDAY'
    UNION ALL SELECT 'DEMO-SCH-AF-OTP-CDG-1','WEDNESDAY'
    UNION ALL SELECT 'DEMO-SCH-LH-CLJ-FRA-1','TUESDAY'
    UNION ALL SELECT 'DEMO-SCH-W6-CLJ-LHR-1','MONDAY'
    UNION ALL SELECT 'DEMO-SCH-TK-OTP-IST-1','TUESDAY'
    UNION ALL SELECT 'DEMO-SCH-TK-OTP-DXB-1','WEDNESDAY'
    UNION ALL SELECT 'DEMO-SCH-TK-CLJ-DXB-1','TUESDAY'
    UNION ALL SELECT 'DEMO-SCH-AF-CDG-JFK-1','FRIDAY'
    UNION ALL SELECT 'DEMO-SCH-LH-FRA-JFK-1','TUESDAY'
    UNION ALL SELECT 'DEMO-SCH-LH-OTP-AMS-1','THURSDAY'
    UNION ALL SELECT 'DEMO-SCH-AF-OTP-FCO-1','SUNDAY'
    UNION ALL SELECT 'DEMO-SCH-TK-IST-DXB-1','SATURDAY'
    UNION ALL SELECT 'DEMO-SCH-W6-LHR-AMS-1','WEDNESDAY'
    UNION ALL SELECT 'DEMO-SCH-RO-CLJ-ATH-1','FRIDAY'
    UNION ALL SELECT 'DEMO-SCH-TK-OTP-VIE-1','SUNDAY'
    UNION ALL SELECT 'DEMO-SCH-AF-CDG-MAD-1','SATURDAY'
    UNION ALL SELECT 'DEMO-SCH-W6-IAS-FCO-1','THURSDAY'
    UNION ALL SELECT 'DEMO-SCH-RO-CLJ-OTP-1','TUESDAY' UNION ALL SELECT 'DEMO-SCH-RO-CLJ-OTP-1','FRIDAY'
    UNION ALL SELECT 'DEMO-SCH-W6-OTP-CLJ-RETURN-1','WEDNESDAY' UNION ALL SELECT 'DEMO-SCH-W6-OTP-CLJ-RETURN-1','SUNDAY'
    UNION ALL SELECT 'DEMO-SCH-RO-TSR-OTP-1','TUESDAY' UNION ALL SELECT 'DEMO-SCH-RO-TSR-OTP-1','THURSDAY'
    UNION ALL SELECT 'DEMO-SCH-W6-IAS-OTP-1','WEDNESDAY' UNION ALL SELECT 'DEMO-SCH-W6-IAS-OTP-1','SATURDAY'
    UNION ALL SELECT 'DEMO-SCH-LH-FRA-OTP-1','TUESDAY'
    UNION ALL SELECT 'DEMO-SCH-AF-CDG-OTP-1','THURSDAY'
    UNION ALL SELECT 'DEMO-SCH-LH-FRA-CLJ-1','WEDNESDAY'
    UNION ALL SELECT 'DEMO-SCH-W6-LHR-CLJ-1','TUESDAY'
    UNION ALL SELECT 'DEMO-SCH-TK-IST-OTP-1','WEDNESDAY'
    UNION ALL SELECT 'DEMO-SCH-TK-DXB-OTP-1','FRIDAY'
    UNION ALL SELECT 'DEMO-SCH-TK-DXB-CLJ-1','SATURDAY'
    UNION ALL SELECT 'DEMO-SCH-AF-JFK-CDG-1','SATURDAY'
    UNION ALL SELECT 'DEMO-SCH-LH-JFK-FRA-1','WEDNESDAY'
    UNION ALL SELECT 'DEMO-SCH-LH-AMS-OTP-1','FRIDAY'
    UNION ALL SELECT 'DEMO-SCH-AF-FCO-OTP-1','MONDAY'
    UNION ALL SELECT 'DEMO-SCH-TK-DXB-IST-1','SUNDAY'
    UNION ALL SELECT 'DEMO-SCH-W6-AMS-LHR-1','THURSDAY'
    UNION ALL SELECT 'DEMO-SCH-RO-ATH-CLJ-1','SATURDAY'
    UNION ALL SELECT 'DEMO-SCH-TK-VIE-OTP-1','MONDAY'
    UNION ALL SELECT 'DEMO-SCH-AF-MAD-CDG-1','SUNDAY'
    UNION ALL SELECT 'DEMO-SCH-W6-FCO-IAS-1','FRIDAY'
    UNION ALL SELECT 'DEMO-SCH-LH-FRA-AMS-1','SATURDAY'
) days
JOIN flight_schedules schedule ON schedule.schedule_key=days.schedule_key
ON DUPLICATE KEY UPDATE day_of_week=VALUES(day_of_week);

-- Fixed route-specific bag prices for all currently seeded/legacy flights. Generated schedule flights
-- receive their own persisted offers from the backend when each dated instance is materialized.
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

COMMIT;

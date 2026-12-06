-- Configure existing on-board services as paid per-flight add-ons.
-- Existing Service rows and booking price snapshots are retained.
-- Safe to execute repeatedly after V3 and V4.
USE flight_booking_db;

INSERT INTO addons (name, description, price, currency, seed_key, addon_type)
VALUES
    ('In-flight meal', 'Pre-order meal or snack for this flight.', 12.00, 'EUR', 'DEMO-ADDON-MEAL', 'SERVICE'),
    ('Onboard Wi-Fi', 'Wi-Fi access for this flight.', 8.00, 'EUR', 'DEMO-ADDON-WIFI', 'SERVICE'),
    ('Priority boarding', 'Board in an earlier group for this flight.', 15.00, 'EUR', 'DEMO-ADDON-PRIORITY', 'SERVICE'),
    ('In-flight entertainment', 'Premium entertainment access for this flight.', 6.00, 'EUR', 'DEMO-ADDON-ENTERTAINMENT', 'SERVICE')
ON DUPLICATE KEY UPDATE
    name = VALUES(name), description = VALUES(description), addon_type = VALUES(addon_type);

-- Backfill every catalog add-on onto every existing flight with a base fare.
-- Existing FlightAddonPrice rows and prices are preserved.
INSERT INTO flight_addon_prices (flight_id, addon_id, price, currency)
SELECT f.id, a.id, a.price, base_fare.currency
FROM flights AS f
JOIN flight_fares AS base_fare
  ON base_fare.flight_id = f.id AND base_fare.base_ticket = TRUE
CROSS JOIN addons AS a
LEFT JOIN flight_addon_prices AS current_offer
  ON current_offer.flight_id = f.id AND current_offer.addon_id = a.id
WHERE current_offer.id IS NULL
  AND a.price > 0;

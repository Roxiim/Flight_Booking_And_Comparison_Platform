-- Add airline ownership to descriptive on-board services.
-- Apply manually to flight_booking_db after V3. This migration is intentionally not run by the application.
USE flight_booking_db;

-- The initial schema declares `name` UNIQUE, which MySQL normally indexes as `name`.
-- Look up the actual index name so harmless index renames do not break this migration.
SET @services_unique_name_index = (
    SELECT MAX(s.index_name)
    FROM information_schema.statistics s
    WHERE s.table_schema = DATABASE()
      AND s.table_name = 'services'
      AND s.column_name = 'name'
      AND s.non_unique = 0
      AND s.seq_in_index = 1
      AND s.index_name <> 'PRIMARY'
      AND (SELECT COUNT(*) FROM information_schema.statistics ix
           WHERE ix.table_schema = s.table_schema AND ix.table_name = s.table_name
             AND ix.index_name = s.index_name) = 1
);
SET @services_drop_index_sql = IF(
    @services_unique_name_index IS NULL,
    'SELECT 1',
    CONCAT('ALTER TABLE `services` DROP INDEX `', REPLACE(@services_unique_name_index, '`', '``'), '`')
);
PREPARE services_drop_index_statement FROM @services_drop_index_sql;
EXECUTE services_drop_index_statement;
DEALLOCATE PREPARE services_drop_index_statement;

ALTER TABLE services
    ADD COLUMN airline_id BIGINT NULL AFTER description,
    ADD COLUMN owner_scope_id BIGINT
        GENERATED ALWAYS AS (COALESCE(airline_id, 0)) STORED,
    ADD CONSTRAINT fk_services_airline
        FOREIGN KEY (airline_id) REFERENCES airlines(id),
    ADD UNIQUE KEY uq_services_owner_name (owner_scope_id, name),
    ADD INDEX idx_services_airline_id (airline_id);

-- Existing rows are retained with airline_id = NULL and therefore remain shared global services.
-- owner_scope_id uses 0 for the global catalog; airline IDs are auto-incremented positive values.

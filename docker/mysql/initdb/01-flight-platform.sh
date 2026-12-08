#!/bin/bash
# Initializes a NEW flight_booking_db inside the MySQL container. The official mysql image sources this file from
# /docker-entrypoint-initdb.d only when the data volume is empty; it never runs on an existing database.
# The SQL scripts are mounted read-only from ../../../database at /flight-sql.
#
# Order for a fresh install (see database/README.md):
#   schema.sql             current base schema; already contains V2, V7, V8 and records V9 as applied
#   V3                     flight_schedules, baggage and seat pricing (not in schema.sql)
#   V4, V5, V6             airline-owned services, global service links, paid onboard services
#   V10 .. V14             refundable fares, UTC checks, schedule management, seat pricing, online check-in
#                          (additive and idempotent; V13 must run before data.sql)
#   data.sql               idempotent demo seed (airlines, airports, aircraft, users, flights, add-ons)
#   recurring_schedules.sql  recurring schedules; the backend materializes them into dated flights at startup
#   demo_checkin.sql       optional, only when LOAD_DEMO_CHECKIN=true (needs data.sql)
# Skipped on purpose: V2 (segments already in schema.sql), V7 and V8 (columns already in schema.sql),
# V9 (fixes rows written by an old application version; schema.sql marks it as applied).
set -euo pipefail

SQL_DIR=/flight-sql
FILES=(
  schema.sql
  V3__recurring_schedules_baggage_and_seat_pricing.sql
  V4__airline_owned_descriptive_services.sql
  V5__restore_global_services.sql
  V6__paid_onboard_services.sql
  V10__refundable_demo_fares.sql
  V11__utc_time_checks.sql
  V12__schedule_management.sql
  V13__seat_pricing_optional_seats.sql
  V14__online_checkin.sql
  data.sql
  recurring_schedules.sql
)
if [ "${LOAD_DEMO_CHECKIN:-false}" = "true" ]; then
  FILES+=(demo_checkin.sql)
fi

# The entrypoint sources *.sh files, but executes them when they carry the executable bit (which Docker Desktop
# shows on files mounted from Windows). docker_process_sql only exists when sourced, so fall back to the client.
run_sql() {
  if declare -F docker_process_sql > /dev/null; then
    docker_process_sql "$@"
  else
    MYSQL_PWD="${MYSQL_ROOT_PASSWORD}" mysql --protocol=socket --socket=/var/run/mysqld/mysqld.sock -uroot \
      --database="${MYSQL_DATABASE}" --comments "$@"
  fi
}

for file in "${FILES[@]}"; do
  echo "flight-platform init: running ${file}"
  # Connects as root over the init socket to MYSQL_DATABASE (flight_booking_db). Any SQL error aborts the init.
  run_sql < "${SQL_DIR}/${file}" > /dev/null
done
echo "flight-platform init: done (${#FILES[@]} scripts)"

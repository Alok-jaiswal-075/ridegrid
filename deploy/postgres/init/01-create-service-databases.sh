#!/bin/bash
# Runs once, when the Postgres volume is first created (docker-entrypoint-initdb.d).
# Each service gets its own database and its own login, and other logins can't connect to it,
# so no service can read another service's tables.
set -euo pipefail

create_service_database() {
  local name="$1" password="$2"
  psql --set ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres \
       --set name="$name" --set password="$password" <<'SQL'
CREATE ROLE :"name" LOGIN PASSWORD :'password';
CREATE DATABASE :"name" OWNER :"name";
REVOKE ALL ON DATABASE :"name" FROM PUBLIC;
SQL
  echo "created database and user: $name"
}

create_service_database identity "$IDENTITY_DB_PASSWORD"
create_service_database driver "$DRIVER_DB_PASSWORD"
create_service_database trip "$TRIP_DB_PASSWORD"
create_service_database dispatch "$DISPATCH_DB_PASSWORD"

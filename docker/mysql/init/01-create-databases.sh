#!/bin/bash
# Fresh volume: executed once by the MySQL entrypoint on first initialization.
# Existing volume (init scripts are NOT re-run automatically): this script is
# idempotent and can be re-run manually to create/sync the per-service users
# without deleting data, e.g.:
#   docker compose exec mysql bash /docker-entrypoint-initdb.d/01-create-databases.sh
# Passwords come only from container env (.env via compose), never from this file.
set -e

mysql -uroot -p"${MYSQL_ROOT_PASSWORD}" <<EOF
CREATE DATABASE IF NOT EXISTS appointment_db CHARACTER SET utf8mb4;
CREATE DATABASE IF NOT EXISTS patient_db CHARACTER SET utf8mb4;

CREATE USER IF NOT EXISTS 'appointment_user'@'%' IDENTIFIED BY '${APPOINTMENT_DB_PASSWORD:-appointment_dev_password}';
ALTER USER 'appointment_user'@'%' IDENTIFIED BY '${APPOINTMENT_DB_PASSWORD:-appointment_dev_password}';
GRANT ALL PRIVILEGES ON appointment_db.* TO 'appointment_user'@'%';

CREATE USER IF NOT EXISTS 'patient_user'@'%' IDENTIFIED BY '${PATIENT_DB_PASSWORD:-patient_dev_password}';
ALTER USER 'patient_user'@'%' IDENTIFIED BY '${PATIENT_DB_PASSWORD:-patient_dev_password}';
GRANT ALL PRIVILEGES ON patient_db.* TO 'patient_user'@'%';

DROP USER IF EXISTS 'clinic'@'%';
FLUSH PRIVILEGES;
EOF

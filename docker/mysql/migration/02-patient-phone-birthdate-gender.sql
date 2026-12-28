-- Repeatable migration for existing patient_db volumes (no data is deleted).
-- Hibernate ddl-auto=update does not reliably tighten existing columns to
-- NOT NULL, so backfill demo-safe values first, then alter the columns.
-- Run against patient_db as patient_user, e.g.:
--   docker compose exec -T mysql sh -c 'mysql -upatient_user -p"$PATIENT_DB_PASSWORD" patient_db' \
--     < docker/mysql/migration/02-patient-phone-birthdate-gender.sql

UPDATE patient SET phone = '0900-000-000' WHERE phone IS NULL OR TRIM(phone) = '';
UPDATE patient SET birth_date = '1990-01-01' WHERE birth_date IS NULL;
UPDATE patient SET gender = 'NEUTRAL' WHERE gender IN ('OTHER', 'UNKNOWN');

ALTER TABLE patient MODIFY COLUMN phone VARCHAR(30) NOT NULL;
ALTER TABLE patient MODIFY COLUMN birth_date DATE NOT NULL;
ALTER TABLE patient MODIFY COLUMN gender ENUM('FEMALE', 'MALE', 'NEUTRAL') NOT NULL;

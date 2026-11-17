-- Run after Backend has started successfully with both PostgreSQL profiles.
-- psql -U scare_user -d scare_db -f database/verify-postgresql.sql
-- Read-only catalog checks; does not modify user records.
SELECT current_database() AS database_name, current_user AS db_user, version() AS server_version;
SELECT table_schema, table_name
FROM information_schema.tables
WHERE table_schema = 'public' AND table_type = 'BASE TABLE'
ORDER BY table_name;
SELECT tc.table_name, tc.constraint_name, tc.constraint_type
FROM information_schema.table_constraints tc
WHERE tc.table_schema = 'public' AND tc.constraint_type IN ('PRIMARY KEY', 'FOREIGN KEY', 'UNIQUE')
ORDER BY tc.table_name, tc.constraint_type, tc.constraint_name;

# S-care Flyway schema baseline

`V1__initial_schema.sql` is the **schema-only** PostgreSQL 17 baseline generated from the developer's observed `pg_dump --schema-only` (13 tables, identity columns, indexes, keys, and CHECK constraints). It intentionally retains PostgreSQL `oid` columns produced by the existing Hibernate `@Lob` mappings so that the baseline matches the current Backend. It contains no user rows or secrets.

**Status:** source-equivalent draft created; NOT YET runtime-tested with Flyway in a fresh DB and NOT READY to merge into production.

## Hard safety rules

- **Never run `flyway migrate` against your current `scare_db` holding signup / exercise / routine records.** V1 contains `CREATE TABLE` statements, not a data-safe migration for that existing database.
- `baselineOnMigrate=false`; no implicit baseline of existing databases. Flyway `clean` is disabled.
- Migrate a **fresh, isolated, empty** PostgreSQL database only. If a prior validation project or volume already exists, check it before any action; use another unique Compose project name.
- Keep the existing Spring Boot main application code unchanged; H2 remains default.

## Disposable validation DB, Windows PowerShell, repository root

Ensure the existing development DB is running, `.env` is present, and `5433` is free. All commands below operate in a **separate Compose project and volume**, and should never use the original Compose project without `-p`.

```powershell
$env:SCARE_PG_PORT="5433"
docker compose -p scare-flyway-v1-check -f compose.postgresql.yml -f compose.flyway.yml ps
docker compose -p scare-flyway-v1-check -f compose.postgresql.yml -f compose.flyway.yml up -d postgres
docker compose -p scare-flyway-v1-check -f compose.postgresql.yml -f compose.flyway.yml --profile migration run --rm flyway info
docker compose -p scare-flyway-v1-check -f compose.postgresql.yml -f compose.flyway.yml --profile migration run --rm flyway migrate
docker compose -p scare-flyway-v1-check -f compose.postgresql.yml -f compose.flyway.yml --profile migration run --rm flyway validate
docker compose -p scare-flyway-v1-check -f compose.postgresql.yml -f compose.flyway.yml exec postgres psql -U scare_user -d scare_db -c "\dt"
```

**Expected:** 13 application tables **plus** `flyway_schema_history`; V1 successful. This is a test protocol, not a claim of successful execution.

### Backend check against the new database

Stop the Backend process using port 8080 before this step. In a new process/run configuration, use:
```text
SPRING_PROFILES_ACTIVE=postgresql
DB_URL=jdbc:postgresql://localhost:5433/scare_db
DB_USERNAME=scare_user
DB_PASSWORD=<password from .env>
```
Run `BackendApplication` **without `postgresql-local`**; it must use Hibernate `ddl-auto=validate`. Then test signup/login, record create/list, routine create/read and execution checkpoint against this empty test DB. Verify restart persistence. The old local DB at port 5432 is not involved.

### Comparison and review

Compare the structure produced by Flyway on 5433 to the schema-only PostgreSQL dump from the existing Hibernate-generated 5432 database. Ignore `flyway_schema_history` and Flyway metadata. Inspect `oid` LOB mapping and JDBC behavior. Before anyone uses this in a shared database, review with the Backend owner and test backup/restore and safe baseline adoption for existing environments. Never mark a non-equivalent schema as version 1.

### When testing is finished

Leave the test DB intact for review or shut down **only the disposable project** with:
```powershell
docker compose -p scare-flyway-v1-check -f compose.postgresql.yml -f compose.flyway.yml down
Remove-Item Env:SCARE_PG_PORT
```
Do not use `down -v` unless you explicitly intend to delete that disposable test database after reviewing and backing it up as needed.

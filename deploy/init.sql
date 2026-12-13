\set ON_ERROR_STOP on
\getenv db POSTGRES_DB
\getenv app_password DB_PASSWORD
\getenv migration_password DB_MIGRATION_PASSWORD
BEGIN;
CREATE ROLE fishminer_migrator LOGIN PASSWORD :'migration_password';
CREATE ROLE fishminer_app LOGIN PASSWORD :'app_password';
REVOKE ALL ON DATABASE :"db" FROM PUBLIC;
GRANT CONNECT ON DATABASE :"db" TO fishminer_migrator, fishminer_app;
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
GRANT CREATE, USAGE ON SCHEMA public TO fishminer_migrator;
GRANT USAGE ON SCHEMA public TO fishminer_app;
ALTER DEFAULT PRIVILEGES FOR ROLE fishminer_migrator IN SCHEMA public
    GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO fishminer_app;
ALTER DEFAULT PRIVILEGES FOR ROLE fishminer_migrator IN SCHEMA public
    GRANT USAGE ON SEQUENCES TO fishminer_app;
COMMIT;

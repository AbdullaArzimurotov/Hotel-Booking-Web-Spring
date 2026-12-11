\set ON_ERROR_STOP on
BEGIN;
DO $$ BEGIN
    IF obj_description(to_regnamespace(current_schema()::text), 'pg_namespace') IS DISTINCT FROM
       'hotel_booking_web:schema:v1' THEN
        RAISE EXCEPTION 'Сначала установите схему гостиницы';
    END IF;
END $$;
ALTER TABLE users ADD COLUMN IF NOT EXISTS login_name varchar(32);
CREATE UNIQUE INDEX IF NOT EXISTS users_login_ci_key ON users (lower(login_name));
COMMIT;

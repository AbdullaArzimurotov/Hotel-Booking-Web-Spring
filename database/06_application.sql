\set ON_ERROR_STOP on
BEGIN;
DO $$ BEGIN
    IF obj_description(to_regnamespace(current_schema()::text), 'pg_namespace') IS DISTINCT FROM
       'hotel_booking_web:schema:v1' THEN
        RAISE EXCEPTION 'Сначала установите схему гостиницы';
    END IF;
END $$;
ALTER TABLE bookings ADD COLUMN IF NOT EXISTS request_fingerprint varchar(64);
COMMIT;

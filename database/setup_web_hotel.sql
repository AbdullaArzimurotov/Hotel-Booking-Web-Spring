\set ON_ERROR_STOP on
DO $$ BEGIN
    IF current_database() <> 'hotel_coursework' OR to_regclass('public.hotels') IS NULL THEN
        RAISE EXCEPTION 'Сначала запустите базу Android hotel_coursework';
    END IF;
END $$;
\getenv web_password HOTEL_WEB_PASSWORD
BEGIN;
SELECT format('CREATE ROLE hotel_web LOGIN PASSWORD %L', :'web_password')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'hotel_web')
\gexec
CREATE SCHEMA IF NOT EXISTS web_hotel AUTHORIZATION hotel_web;
DO $$ BEGIN
    IF (SELECT pg_get_userbyid(nspowner) FROM pg_namespace WHERE nspname = 'web_hotel') <> 'hotel_web' THEN
        RAISE EXCEPTION 'Схема web_hotel принадлежит другой роли';
    END IF;
END $$;
GRANT CONNECT ON DATABASE hotel_coursework TO hotel_web;
ALTER ROLE hotel_web IN DATABASE hotel_coursework SET search_path TO web_hotel, public;
CREATE EXTENSION IF NOT EXISTS pgcrypto WITH SCHEMA web_hotel;
COMMIT;

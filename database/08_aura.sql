-- Применять после 07_usernames.sql в схеме того же приложения.
BEGIN;

CREATE TABLE IF NOT EXISTS mobile_sessions (
    token_hash char(64) PRIMARY KEY,
    user_id bigint NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    expires_at timestamptz NOT NULL
);
CREATE INDEX IF NOT EXISTS mobile_sessions_expiry ON mobile_sessions(expires_at);

CREATE TABLE IF NOT EXISTS signup_challenges (
    id uuid PRIMARY KEY,
    full_name varchar(160) NOT NULL,
    login_name varchar(32) NOT NULL,
    email varchar(254) NOT NULL UNIQUE,
    password_hash varchar(60) NOT NULL,
    code_hash varchar(60) NOT NULL,
    expires_at timestamptz NOT NULL,
    attempts integer NOT NULL DEFAULT 0 CHECK (attempts BETWEEN 0 AND 5)
);

CREATE TABLE IF NOT EXISTS aura_services (
    code varchar(30) PRIMARY KEY,
    title varchar(120) NOT NULL,
    description varchar(2000) NOT NULL,
    days varchar(100) NOT NULL DEFAULT '',
    starts_at time,
    ends_at time,
    location varchar(160) NOT NULL DEFAULT '',
    price numeric(12,2) NOT NULL CHECK (price >= 0),
    included boolean NOT NULL DEFAULT false,
    enabled boolean NOT NULL DEFAULT true,
    CONSTRAINT aura_service_hours CHECK (
        (starts_at IS NULL AND ends_at IS NULL)
        OR (starts_at IS NOT NULL AND ends_at IS NOT NULL AND ends_at > starts_at)
    )
);
INSERT INTO aura_services(code,title,description,days,starts_at,ends_at,location,price)
VALUES ('BREAKFAST','Завтрак','Демонстрационное расписание. Завтрак оплачивается за номер за ночь.',
        'Ежедневно','07:00','10:00','Ресторан гостиницы',800),
       ('TRANSFER','Трансфер','Встреча в аэропорту. Укажите рейс, аэропорт и местное время. Учебная услуга без вызова автомобиля.',
        'По заказу',NULL,NULL,'Зал прилёта',2000)
ON CONFLICT (code) DO NOTHING;

INSERT INTO amenities(code, name) VALUES ('WIFI','Wi-Fi') ON CONFLICT (code) DO NOTHING;
-- Существующие демонстрационные номера повышенных категорий оснащены Wi-Fi.
INSERT INTO room_type_amenities(room_type_id, amenity_id)
SELECT t.id, a.id FROM room_types t CROSS JOIN amenities a
WHERE a.code = 'WIFI' AND t.code IN ('COMFORT', 'SUITE')
ON CONFLICT DO NOTHING;

ALTER TABLE bookings
    ADD COLUMN IF NOT EXISTS service_amount numeric(12,2) NOT NULL DEFAULT 0 CHECK (service_amount >= 0),
    ADD COLUMN IF NOT EXISTS service_snapshot jsonb NOT NULL DEFAULT '[]'::jsonb CHECK (jsonb_typeof(service_snapshot) = 'array'),
    ADD COLUMN IF NOT EXISTS payment_method varchar(20) NOT NULL DEFAULT 'PAY_AT_HOTEL'
        CHECK (payment_method IN ('PAY_AT_HOTEL','ONLINE_DEMO'));

CREATE OR REPLACE VIEW v_booking_details AS
SELECT b.id, b.reference, b.guest_id, u.full_name AS guest_name, b.room_id,
       r.number AS room_number, t.name AS room_type, b.check_in, b.check_out,
       b.guest_count, b.status, b.nightly_price, b.currency,
       (b.check_out - b.check_in) * b.nightly_price + b.service_amount AS planned_amount
FROM bookings b JOIN users u ON u.id = b.guest_id
JOIN rooms r ON r.id = b.room_id JOIN room_types t ON t.id = r.room_type_id;

CREATE OR REPLACE VIEW v_stay_history AS
SELECT s.id, s.booking_id, b.reference, b.guest_id, s.room_id, r.number AS room_number,
       s.check_in_date, s.check_out_date, b.nightly_price, b.currency,
       CASE WHEN s.check_out_date IS NULL THEN 'ACTIVE' ELSE 'COMPLETED' END AS status,
       CASE WHEN s.check_out_date IS NOT NULL
            THEN GREATEST(s.check_out_date - s.check_in_date, 1) * b.nightly_price + b.service_amount END AS final_amount,
       CASE WHEN s.check_out_date IS NULL
            THEN GREATEST(hotel_today() - s.check_in_date, 0) * b.nightly_price END AS preliminary_amount
FROM stays s JOIN bookings b ON b.id = s.booking_id JOIN rooms r ON r.id = s.room_id;

CREATE OR REPLACE FUNCTION hotel_report(p_from date, p_to date)
RETURNS TABLE(day date, room_nights bigint, occupied_nights bigint,
              occupancy_percent numeric, finalized_revenue_rub numeric, provisional_amount_rub numeric)
LANGUAGE plpgsql STABLE AS $$
BEGIN
    IF p_from IS NULL OR p_to IS NULL OR p_to <= p_from OR p_to > hotel_today()+1 THEN
        RAISE EXCEPTION 'Неверный период фактического отчета' USING ERRCODE = '23514';
    END IF;
    RETURN QUERY
    WITH days AS (
        SELECT generate_series(p_from::timestamp,(p_to-1)::timestamp,interval '1 day')::date AS d
    ), capacity AS (
        SELECT x.d,count(r.id)::bigint AS total
        FROM days x LEFT JOIN rooms r ON r.in_service_from <= x.d GROUP BY x.d
    ), occupied AS (
        SELECT x.d,count(s.id)::bigint AS total
        FROM days x LEFT JOIN stays s ON s.check_in_date <= x.d
            AND x.d < COALESCE(s.check_out_date,hotel_today()) GROUP BY x.d
    ), revenue AS (
        SELECT x.d,COALESCE(sum(b.nightly_price + CASE WHEN x.d = s.check_in_date THEN b.service_amount ELSE 0 END),0) AS amount
        FROM days x LEFT JOIN stays s ON s.check_out_date IS NOT NULL
            AND s.check_in_date <= x.d AND x.d < GREATEST(s.check_out_date,s.check_in_date+1)
        LEFT JOIN bookings b ON b.id = s.booking_id GROUP BY x.d
    ), provisional AS (
        SELECT x.d,COALESCE(sum(b.nightly_price),0) AS amount
        FROM days x LEFT JOIN stays s ON s.check_out_date IS NULL
            AND s.check_in_date <= x.d AND x.d < hotel_today()
        LEFT JOIN bookings b ON b.id = s.booking_id GROUP BY x.d
    )
    SELECT c.d,c.total,o.total,round(100.0*o.total/NULLIF(c.total,0),2),r.amount,p.amount
    FROM capacity c JOIN occupied o USING(d) JOIN revenue r USING(d)
    JOIN provisional p USING(d) ORDER BY c.d;
END $$;

COMMIT;

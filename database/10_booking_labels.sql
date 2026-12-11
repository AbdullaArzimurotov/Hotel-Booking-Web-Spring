BEGIN;
SET LOCAL search_path = web_hotel, public;
CREATE TABLE IF NOT EXISTS web_hotel.booking_labels (
    booking_id bigint PRIMARY KEY REFERENCES web_hotel.bookings(id) ON DELETE CASCADE,
    room_number varchar(12) NOT NULL,
    room_type varchar(120) NOT NULL
);
LOCK TABLE web_hotel.bookings IN SHARE ROW EXCLUSIVE MODE;
INSERT INTO booking_labels(booking_id, room_number, room_type)
SELECT b.id,r.number,t.name FROM bookings b JOIN rooms r ON r.id=b.room_id
JOIN room_types t ON t.id=r.room_type_id ON CONFLICT DO NOTHING;
CREATE OR REPLACE FUNCTION web_hotel.capture_booking_labels() RETURNS trigger
LANGUAGE plpgsql SET search_path = web_hotel, pg_catalog AS $$
BEGIN
    INSERT INTO booking_labels(booking_id,room_number,room_type)
    SELECT NEW.id,r.number,t.name FROM rooms r JOIN room_types t ON t.id=r.room_type_id
    WHERE r.id=NEW.room_id;
    RETURN NEW;
END $$;
CREATE OR REPLACE TRIGGER capture_booking_labels AFTER INSERT ON web_hotel.bookings
FOR EACH ROW EXECUTE FUNCTION web_hotel.capture_booking_labels();
CREATE OR REPLACE VIEW web_hotel.v_booking_details AS
SELECT b.id,b.reference,b.guest_id,u.full_name AS guest_name,b.room_id,
       l.room_number,l.room_type,b.check_in,b.check_out,b.guest_count,b.status,b.nightly_price,b.currency,
       (b.check_out-b.check_in)*b.nightly_price+b.service_amount AS planned_amount
FROM bookings b JOIN users u ON u.id=b.guest_id JOIN booking_labels l ON l.booking_id=b.id;
COMMIT;

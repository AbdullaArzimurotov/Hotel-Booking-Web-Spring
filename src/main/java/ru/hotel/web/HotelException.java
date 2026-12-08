package ru.hotel.web;

import org.springframework.http.HttpStatus;

/** Ошибка предметной области с безопасным сообщением для пользователя. */
public class HotelException extends RuntimeException {
    private final HttpStatus status;

    public HotelException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus status() {
        return status;
    }

    public static HotelException invalid(String message) {
        return new HotelException(HttpStatus.BAD_REQUEST, message);
    }

    public static HotelException conflict(String message) {
        return new HotelException(HttpStatus.CONFLICT, message);
    }

    public static HotelException missing(String message) {
        return new HotelException(HttpStatus.NOT_FOUND, message);
    }
}

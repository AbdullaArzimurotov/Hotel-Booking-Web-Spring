package ru.hotel;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Запускает веб-приложение гостиницы и обработчик почты. */
@SpringBootApplication
@EnableScheduling
public class HotelApplication {

    /** Запускает Spring Boot с переданными параметрами. */
    public static void main(String[] args) {
        SpringApplication.run(HotelApplication.class, args);
    }
}

package ru.hotel.mobile;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import ru.hotel.web.HotelException;

/** Веб-адаптер к API администратора мобильной гостиницы. */
@Service
public class MobileAdminClient {
    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(3)).build();
    private final URI base;
    private final ObjectMapper json;

    public MobileAdminClient(@Value("${hotel.mobile-api}") String base, ObjectMapper json) {
        this.base = URI.create(base.replaceAll("/+$", "") + "/api/v1/");
        this.json = json;
    }

    /** Авторизует администратора на сервере мобильного приложения. */
    public String signIn(String email, String password) {
        JsonNode response = send("POST", "auth/login", null, Map.of("email", email, "password", password));
        if (!"ADMIN".equals(response.path("user").path("role").asText())) {
            throw new HotelException(HttpStatus.FORBIDDEN, "Требуется учетная запись администратора Android.");
        }
        String token = response.path("token").asText();
        if (token.isBlank()) {
            throw unavailable();
        }
        send("GET", "admin/summary", token, null);
        return token;
    }

    /** Читает актуальную страницу данных из мобильной базы. */
    public JsonNode page(Section section, String query, int offset, String token) {
        return send("GET", "admin/" + section.path + "?q=" + URLEncoder.encode(query, StandardCharsets.UTF_8)
                + "&offset=" + offset + "&limit=20", token, null);
    }

    public void cancel(UUID booking, String token) {
        send("POST", "admin/bookings/" + booking + "/cancel", token, null);
    }

    public void updateRoom(UUID room, String number, boolean active, String token) {
        send("PATCH", "admin/rooms/" + room, token, Map.of("number", number, "active", active));
    }

    public void updateService(UUID hotel, UUID service, long amount, boolean active, String token) {
        send("PATCH", "admin/services/" + hotel + "/" + service, token, Map.of("amount", amount, "active", active));
    }

    private JsonNode send(String method, String path, String token, Object body) {
        try {
            var builder = HttpRequest.newBuilder(base.resolve(path)).timeout(Duration.ofSeconds(8))
                    .header("Accept", "application/json");
            if (token != null) {
                builder.header("Authorization", "Bearer " + token);
            }
            var payload = HttpRequest.BodyPublishers.noBody();
            if (body != null) {
                builder.header("Content-Type", "application/json");
                payload = HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body));
            }
            var response = http.send(builder.method(method, payload).build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 204) {
                return json.nullNode();
            }
            if (response.statusCode() >= 500) {
                LoggerFactory.getLogger(MobileAdminClient.class).warn("Android API HTTP {}", response.statusCode());
                throw unavailable();
            }
            JsonNode result = json.readTree(response.body());
            if (response.statusCode() >= 400) {
                throw new HotelException(HttpStatus.valueOf(response.statusCode()),
                        result.path("message").asText("Android API отклонил запрос."));
            }
            return result;
        } catch (IOException error) {
            LoggerFactory.getLogger(MobileAdminClient.class).warn("Android API: {}", error.getClass().getSimpleName());
            throw unavailable();
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw unavailable();
        }
    }

    private static HotelException unavailable() {
        return new HotelException(HttpStatus.BAD_GATEWAY, "Сервер Android недоступен. Проверьте запуск Ktor.");
    }

    public enum Section {
        BOOKINGS("bookings", "Бронирования"), ROOMS("rooms", "Номера"),
        CUSTOMERS("customers", "Клиенты"), SERVICES("services", "Услуги");

        public final String path;
        public final String label;

        Section(String path, String label) {
            this.path = path;
            this.label = label;
        }
    }
}

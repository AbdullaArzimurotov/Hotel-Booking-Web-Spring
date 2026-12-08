package ru.hotel.mail;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.mail.MessagingException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Отправляет уже зафиксированные события PostgreSQL одной попыткой за запуск. */
@Component
@ConditionalOnProperty(name = "hotel.mail.enabled", havingValue = "true")
public class NotificationWorker {
    private static final Logger LOG = LoggerFactory.getLogger(NotificationWorker.class);

    private final JdbcClient jdbc;
    private final JavaMailSender mail;
    private final ObjectMapper json;
    private final String sender;
    private final int attemptLimit;

    public NotificationWorker(JdbcClient jdbc, JavaMailSender mail, ObjectMapper json,
                              @Value("${hotel.mail.from}") String sender,
                              @Value("${hotel.mail.max-attempts}") int attemptLimit) {
        this.jdbc = jdbc;
        this.mail = mail;
        this.json = json;
        this.sender = sender;
        this.attemptLimit = attemptLimit;
    }

    private record Notification(long id, String recipientEmail, String eventCode, String payload) { }

    @Scheduled(fixedDelayString = "${hotel.mail.delay-ms}")
    @Transactional
    public void processNext() {
        var event = jdbc.sql("""
                select id,recipient_email,event_code,payload::text as payload from email_notifications
                where status in ('PENDING','FAILED') and attempts < ?
                order by attempts,created_at,id limit 1 for update skip locked
                """).param(attemptLimit).query(Notification.class).optional();
        event.ifPresent(this::attempt);
    }

    private void attempt(Notification notification) {
        try {
            send(notification);
        } catch (JsonProcessingException | MessagingException | MailException error) {
            jdbc.sql("""
                    update email_notifications set status='FAILED',attempts=attempts+1,last_error=?
                    where id=?
                    """).params(error.getClass().getSimpleName(), notification.id()).update();
            LOG.warn("Попытка отправки уведомления {} завершилась ошибкой {}", notification.id(),
                    error.getClass().getSimpleName());
            return;
        }
        jdbc.sql("""
                update email_notifications set status='SENT',attempts=attempts+1,sent_at=current_timestamp,
                last_error=null where id=?
                """).param(notification.id()).update();
        LOG.info("SMTP принял уведомление {}", notification.id());
    }

    private void send(Notification notification) throws JsonProcessingException, MessagingException {
        var payload = json.readTree(notification.payload());
        var subject = switch (notification.eventCode()) {
            case "BOOKING_CONFIRMED" -> "Бронирование подтверждено";
            case "BOOKING_CANCELLED" -> "Бронирование отменено";
            case "BOOKING_CHANGED" -> "Бронирование изменено";
            default -> throw new MessagingException("Неизвестный тип уведомления");
        };
        var message = mail.createMimeMessage();
        var helper = new MimeMessageHelper(message, "UTF-8");
        helper.setFrom(sender);
        helper.setTo(notification.recipientEmail());
        helper.setSubject(subject);
        helper.setText(subject + ".\nБронь " + payload.path("reference").asText()
                + "\nЗаезд " + payload.path("check_in").asText()
                + "\nВыезд " + payload.path("check_out").asText() + "\n");
        message.setHeader("Message-ID", "<hotel-booking-" + notification.id() + "@hotel.local>");
        mail.send(message);
    }
}

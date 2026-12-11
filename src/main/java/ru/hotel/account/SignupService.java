package ru.hotel.account;

import static ru.hotel.web.HotelException.invalid;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.security.SecureRandom;
import java.util.Locale;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import ru.hotel.account.AccountService.Registration;
import ru.hotel.web.HotelException;

/** Подтверждение владения почтой перед созданием учетной записи. */
@Service
public class SignupService {
    private final JdbcClient jdbc;
    private final AccountService accounts;
    private final PasswordEncoder passwords;
    private final JavaMailSender mail;
    private final TransactionTemplate transactions;
    private final String sender;
    private final SecureRandom random = new SecureRandom();

    public SignupService(JdbcClient jdbc, AccountService accounts, PasswordEncoder passwords,
                         JavaMailSender mail, TransactionTemplate transactions,
                         @Value("${hotel.mail.from}") String sender) {
        this.jdbc = jdbc;
        this.accounts = accounts;
        this.passwords = passwords;
        this.mail = mail;
        this.transactions = transactions;
        this.sender = sender;
    }

    public record Pending(UUID challengeId, int expiresInSeconds) { }

    public record Confirmation(@NotNull UUID challengeId,
                               @NotBlank @Pattern(regexp = "[0-9]{6}") String code) { }

    private record Challenge(String fullName, String loginName, String email,
                             String passwordHash, String codeHash, int attempts) { }

    public Pending begin(Registration form) {
        if (form.username() == null || form.username().isBlank()) {
            throw invalid("Придумайте логин.");
        }
        String email = form.email().strip().toLowerCase(Locale.ROOT);
        String login = form.username().toLowerCase(Locale.ROOT);
        accounts.requireAvailable(email, login);

        UUID id = UUID.randomUUID();
        String code = String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
        String passwordHash = accounts.passwordHash(form.password());
        jdbc.sql("delete from signup_challenges where expires_at < now() - interval '1 day'").update();
        int updated = jdbc.sql("""
                insert into signup_challenges(id, full_name, login_name, email, password_hash, code_hash, expires_at)
                values (?, ?, ?, ?, ?, ?, now() + interval '10 minutes')
                on conflict(email) do update set id=excluded.id, full_name=excluded.full_name,
                    login_name=excluded.login_name, password_hash=excluded.password_hash,
                    code_hash=excluded.code_hash, expires_at=excluded.expires_at, attempts=0
                where signup_challenges.expires_at <= now() + interval '9 minutes'
                """).params(id, form.fullName().strip(), login, email, passwordHash, passwords.encode(code)).update();
        if (updated != 1) {
            throw new HotelException(HttpStatus.TOO_MANY_REQUESTS, "Повторно запросите код через минуту.");
        }
        var message = new SimpleMailMessage();
        message.setFrom(sender);
        message.setTo(email);
        message.setSubject("Aura Hotel — подтверждение регистрации");
        message.setText("Ваш код: " + code + "\nКод действует 10 минут.");
        try {
            mail.send(message);
        } catch (MailException failure) {
            jdbc.sql("delete from signup_challenges where id=?").param(id).update();
            throw new HotelException(HttpStatus.SERVICE_UNAVAILABLE, "Почта временно недоступна. Повторите попытку.");
        }
        return new Pending(id, 600);
    }

    public void confirm(Confirmation form) {
        boolean confirmed = Boolean.TRUE.equals(transactions.execute(status -> {
            var pending = jdbc.sql("""
                    select full_name, login_name, email, password_hash, code_hash, attempts
                    from signup_challenges where id=? and expires_at > now() for update
                    """).param(form.challengeId()).query(Challenge.class).optional();
            if (pending.isEmpty() || pending.get().attempts() >= 5) {
                return false;
            }
            Challenge challenge = pending.get();
            if (!passwords.matches(form.code(), challenge.codeHash())) {
                jdbc.sql("update signup_challenges set attempts=attempts+1 where id=?")
                        .param(form.challengeId()).update();
                return false;
            }
            accounts.verified(new Registration(challenge.fullName(), challenge.email(), "", challenge.loginName()),
                    challenge.passwordHash());
            jdbc.sql("delete from signup_challenges where id=?").param(form.challengeId()).update();
            return true;
        }));
        if (!confirmed) {
            throw invalid("Код неверен, просрочен или исчерпаны попытки. При необходимости запросите новый код.");
        }
    }
}

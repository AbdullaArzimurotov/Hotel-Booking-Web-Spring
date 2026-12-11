package ru.hotel.account;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import ru.hotel.web.HotelException;

/** Серверные мобильные сеансы, в базе хранятся только отпечатки токенов. */
@Service
public class MobileSessions {
    private static final Pattern BEARER = Pattern.compile("^Bearer ([A-Za-z0-9_-]{43})$");
    private final JdbcClient jdbc;
    private final AccountService accounts;
    private final PasswordEncoder passwords;
    private final SecureRandom random = new SecureRandom();
    private final String dummy;

    MobileSessions(JdbcClient jdbc, AccountService accounts, PasswordEncoder passwords) {
        this.jdbc = jdbc;
        this.accounts = accounts;
        this.passwords = passwords;
        this.dummy = passwords.encode(UUID.randomUUID().toString());
    }

    public String login(String login, String password) {
        UserDetails user = null;
        try {
            user = accounts.loadUserByUsername(login);
        } catch (UsernameNotFoundException ignored) {
            // Отсутствующий аккаунт проходит ту же проверку хеша.
        }
        boolean matches = passwords.matches(password, user == null ? dummy : user.getPassword());
        if (!matches || user == null || !user.isEnabled()) {
            throw new HotelException(HttpStatus.UNAUTHORIZED, "Неверный логин или пароль.");
        }
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        jdbc.sql("delete from mobile_sessions where expires_at <= now()").update();
        jdbc.sql("insert into mobile_sessions values (?, (select id from users where email=?), now() + interval '7 days')")
                .params(hash(token), user.getUsername()).update();
        return token;
    }

    Optional<Account> current(String header) {
        return tokenHash(header).flatMap(hash -> jdbc.sql("""
                select u.email from mobile_sessions s join users u on u.id=s.user_id
                where s.token_hash=? and s.expires_at > now() and u.enabled
                """).param(hash).query(String.class).optional()).flatMap(accounts::active);
    }

    public void logout(String header) {
        tokenHash(header).ifPresent(hash ->
                jdbc.sql("delete from mobile_sessions where token_hash=?").param(hash).update());
    }

    private static Optional<String> tokenHash(String header) {
        var matcher = BEARER.matcher(header == null ? "" : header);
        return matcher.matches() ? Optional.of(hash(matcher.group(1))) : Optional.empty();
    }

    private static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}

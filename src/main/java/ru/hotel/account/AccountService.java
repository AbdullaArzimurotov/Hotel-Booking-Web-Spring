package ru.hotel.account;

import static ru.hotel.web.HotelException.conflict;
import static ru.hotel.web.HotelException.invalid;
import static ru.hotel.web.HotelException.missing;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Регистрация, вход и управление учетными записями. */
@Service
public class AccountService implements UserDetailsService, ApplicationRunner {
    private final AccountRepository accounts;
    private final RoleRepository roles;
    private final PasswordEncoder passwords;
    private final String administratorEmail;
    private final String administratorPassword;

    public AccountService(AccountRepository accounts, RoleRepository roles, PasswordEncoder passwords,
                          @Value("${hotel.admin-email}") String administratorEmail,
                          @Value("${hotel.admin-password}") String administratorPassword) {
        this.accounts = accounts;
        this.roles = roles;
        this.passwords = passwords;
        this.administratorEmail = administratorEmail;
        this.administratorPassword = administratorPassword;
    }

    public record Registration(
            @NotBlank @Size(max = 160) String fullName,
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(min = 8, max = 72) String password,
            @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9_.-]{2,31}") String username) {

        public Registration(String fullName, String email, String password) {
            this(fullName, email, password, null);
        }
    }

    public record AccountChange(@NotBlank @Size(max = 160) String fullName,
                                @NotBlank String role, boolean enabled) {
    }

    public Account register(Registration form) {
        if (form.username() == null || form.username().isBlank()) {
            throw invalid("Придумайте логин.");
        }
        return create(form, "GUEST");
    }

    @Transactional
    public Account create(Registration form, String code) {
        return createEncoded(form.fullName(), form.email(), form.username(), passwordHash(form.password()), code);
    }

    @Transactional
    Account verified(Registration form, String encoded) {
        return createEncoded(form.fullName(), form.email(), form.username(), encoded, "GUEST");
    }

    void requireAvailable(String email, String login) {
        if (accounts.findByEmailIgnoreCase(email).isPresent()) {
            throw conflict("Этот адрес электронной почты уже используется.");
        }
        requireAvailableLogin(login);
    }

    public void requireAvailableLogin(String login) {
        if (login != null && accounts.findByLoginNameIgnoreCase(login).isPresent()) {
            throw conflict("Этот логин уже занят.");
        }
    }

    private Account createEncoded(String fullName, String rawEmail, String rawLogin, String encoded, String code) {
        String email = rawEmail.strip().toLowerCase(Locale.ROOT);
        String login = Optional.ofNullable(rawLogin).map(s -> s.toLowerCase(Locale.ROOT)).orElse(null);
        requireAvailable(email, login);
        Account account = new Account(role(code), email, fullName.strip(), encoded, login);
        return accounts.saveAndFlush(account);
    }

    @Transactional
    public void update(long id, AccountChange form) {
        roles.lockAdministratorRole();
        Account account = accounts.findById(id).orElseThrow(() -> missing("Учетная запись не найдена."));
        if (account.enabled() && account.role().equals("ADMIN")
                && (!form.role().equals("ADMIN") || !form.enabled())
                && accounts.countByEnabledTrueAndRole_Code("ADMIN") <= 1) {
            throw conflict("В системе должен остаться хотя бы один активный администратор.");
        }
        account.update(role(form.role()), form.fullName().strip(), form.enabled());
    }

    @Transactional(readOnly = true)
    public List<Account> all() {
        return accounts.findAllByOrderByIdAsc();
    }

    public List<Role> roles() {
        return roles.findAllByOrderByIdAsc();
    }

    public List<Account> guests() {
        return accounts.findByEnabledTrueAndRole_CodeOrderByFullNameAsc("GUEST");
    }

    public Account requireActive(String email) {
        return active(email).orElseThrow(() -> missing("Активная учетная запись не найдена."));
    }

    public Optional<Account> active(String email) {
        return accounts.findByEmailIgnoreCase(email).filter(Account::enabled);
    }

    @Override
    public UserDetails loadUserByUsername(String identifier) {
        String login = identifier.strip();
        Account account = (login.contains("@") ? accounts.findByEmailIgnoreCase(login)
                : accounts.findByLoginNameIgnoreCase(login))
                .orElseThrow(() -> new UsernameNotFoundException("Учетная запись не найдена."));
        return User.withUsername(account.email()).password(account.passwordHash())
                .roles(account.role()).disabled(!account.enabled()).build();
    }

    @Override
    public void run(ApplicationArguments args) {
        if (administratorEmail.isBlank() && administratorPassword.isBlank()) {
            return;
        }
        if (administratorEmail.isBlank() || administratorPassword.isBlank()) {
            throw new IllegalStateException("Для создания администратора задайте email и пароль.");
        }
        String email = administratorEmail.strip();
        if (accounts.findByEmailIgnoreCase(email).isEmpty()) {
            create(new Registration("Администратор гостиницы", email, administratorPassword), "ADMIN");
        }
    }

    private Role role(String code) {
        return roles.findByCode(code).orElseThrow(() -> invalid("Выберите существующую роль."));
    }

    String passwordHash(String password) {
        if (password.length() < 8 || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw invalid("Пароль должен содержать не менее 8 символов и не более 72 байт.");
        }
        return passwords.encode(password);
    }
}

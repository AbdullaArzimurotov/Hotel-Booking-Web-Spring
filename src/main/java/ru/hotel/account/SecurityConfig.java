package ru.hotel.account;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.web.filter.OncePerRequestFilter;

/** Сеансы, проверка ролей и доступ к маршрутам. */
@Configuration
class SecurityConfig {
    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    SecurityFilterChain hotelSecurity(HttpSecurity http, AccountService accounts) throws Exception {
        var savedRequests = new HttpSessionRequestCache();
        savedRequests.setRequestMatcher(request -> "GET".equals(request.getMethod())
                && request.getHeader("Accept") != null && request.getHeader("Accept").contains("text/html")
                && !request.getServletPath().startsWith("/api/"));
        http.authorizeHttpRequests(routes -> routes
                        .requestMatchers("/", "/rooms", "/rooms/*", "/login", "/register", "/register/confirm", "/error",
                                "/css/**", "/js/**", "/images/**", "/webjars/**", "/favicon.ico").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/rooms/availability").permitAll()
                        .requestMatchers("/admin/**").hasRole("ADMIN")
                        .requestMatchers("/support/**").hasAnyRole("GUEST", "RECEPTIONIST")
                        .requestMatchers("/guest/**", "/api/v1/bookings/**", "/api/v1/bookings").hasRole("GUEST")
                        .requestMatchers("/reception/**").hasRole("RECEPTIONIST")
                        .requestMatchers("/cleaning/**").hasRole("CLEANER")
                        .requestMatchers("/management/**").hasRole("MANAGER")
                        .anyRequest().denyAll())
                .formLogin(login -> login.loginPage("/login").defaultSuccessUrl("/", false))
                .logout(logout -> logout.logoutSuccessUrl("/"))
                .exceptionHandling(errors -> errors
                        .defaultAuthenticationEntryPointFor(
                                (request, response, error) -> apiError(response, 401, "Требуется вход."),
                                request -> request.getServletPath().startsWith("/api/"))
                        .accessDeniedHandler((request, response, error) -> {
                            if (request.getServletPath().startsWith("/api/")) {
                                apiError(response, 403, "Доступ запрещен.");
                            } else {
                                response.sendError(403);
                            }
                        }))
                .requestCache(cache -> cache.requestCache(savedRequests))
                .addFilterBefore(new RefreshAccountFilter(accounts), AnonymousAuthenticationFilter.class);
        return http.build();
    }

    private static void apiError(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"status\":" + status + ",\"message\":\"" + message + "\"}");
    }

    private static final class RefreshAccountFilter extends OncePerRequestFilter {
        private final AccountService accounts;

        RefreshAccountFilter(AccountService accounts) {
            this.accounts = accounts;
        }

        @Override
        protected boolean shouldNotFilter(HttpServletRequest request) {
            String path = request.getServletPath();
            return path.startsWith("/css/") || path.startsWith("/js/")
                    || path.startsWith("/webjars/") || path.startsWith("/images/");
        }

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                        FilterChain chain) throws ServletException, IOException {
            var context = SecurityContextHolder.getContext();
            var authentication = context.getAuthentication();
            if (authentication != null && authentication.isAuthenticated()) {
                var account = accounts.active(authentication.getName());
                if (account.isEmpty()) {
                    SecurityContextHolder.clearContext();
                    if (request.getSession(false) != null) {
                        request.getSession(false).invalidate();
                    }
                } else {
                    Account active = account.get();
                    var refreshed = UsernamePasswordAuthenticationToken.authenticated(active.email(), null,
                            List.of(new SimpleGrantedAuthority("ROLE_" + active.role())));
                    context.setAuthentication(refreshed);
                }
            }
            chain.doFilter(request, response);
        }
    }
}

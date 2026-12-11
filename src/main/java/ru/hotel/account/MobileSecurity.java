package ru.hotel.account;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration
class MobileSecurity {
    @Bean
    @Order(1)
    SecurityFilterChain mobileChain(HttpSecurity http, MobileSessions sessions) throws Exception {
        return http.securityMatcher("/api/mobile/v1/**")
                .sessionManagement(config -> config.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(routes -> routes
                        .requestMatchers(HttpMethod.POST, "/api/mobile/v1/auth/login",
                                "/api/mobile/v1/auth/registration", "/api/mobile/v1/auth/confirmation",
                                "/api/mobile/v1/auth/identity").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/mobile/v1/health", "/api/mobile/v1/rooms",
                                "/api/mobile/v1/services").permitAll()
                        .requestMatchers("/api/mobile/v1/admin/**").hasRole("ADMIN")
                        .requestMatchers("/api/mobile/v1/bookings/**", "/api/mobile/v1/stays").hasRole("GUEST")
                        .anyRequest().authenticated())
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((req, res, e) -> error(res, 401, "Требуется вход."))
                        .accessDeniedHandler((req, res, e) -> error(res, 403, "Доступ запрещен.")))
                .addFilterBefore(new OncePerRequestFilter() {
                    @Override
                    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                                    FilterChain chain) throws ServletException, IOException {
                        sessions.current(request.getHeader("Authorization")).ifPresent(user ->
                                SecurityContextHolder.getContext().setAuthentication(
                                        UsernamePasswordAuthenticationToken.authenticated(user.email(), null,
                                                List.of(new SimpleGrantedAuthority("ROLE_" + user.role())))));
                        chain.doFilter(request, response);
                    }
                }, AnonymousAuthenticationFilter.class)
                .build();
    }

    private static void error(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"status\":" + status + ",\"message\":\"" + message + "\"}");
    }
}

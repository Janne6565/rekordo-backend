package com.rekordo.security;

import com.rekordo.configuration.AdminProperties;
import com.rekordo.services.auth.JwtService;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * The admin API's own filter chain, in front of the app's.
 *
 * <p>Enforced here rather than by Authentik's forward auth at the ingress. {@code /api} is
 * routed to this service on several hosts, so a gate on one ingress path is one forgotten
 * rule away from being open, and the identity it passes on is a header anybody could send.
 *
 * <p>An ordinary access token is worth nothing in this chain, because nothing in it reads
 * one, and the admin session is worth nothing in the other.
 */
@Configuration
@EnableConfigurationProperties(AdminProperties.class)
public class AdminSecurityConfig {

    @Bean
    @Order(1)
    public SecurityFilterChain adminFilterChain(HttpSecurity http, JwtService jwtService) throws Exception {
        return http
                .securityMatcher("/api/v1/admin/**")
                // The session cookie is SameSite=Strict, and nothing here changes data: the
                // only POST is signing out.
                .csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/v1/admin/auth/**").permitAll()
                        .anyRequest().hasRole(AdminAuthenticationToken.ROLE))
                .exceptionHandling(handling ->
                        handling.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .addFilterBefore(new AdminSessionFilter(jwtService), UsernamePasswordAuthenticationFilter.class)
                .build();
    }
}

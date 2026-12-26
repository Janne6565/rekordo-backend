package com.rekordo.security;

import com.rekordo.services.admin.AdminCookieFactory;
import com.rekordo.services.auth.JwtService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Resolves the admin session cookie.
 *
 * <p>Not a component: Boot registers every filter bean with the servlet container too, which
 * would run this on requests outside the admin chain.
 */
@RequiredArgsConstructor
class AdminSessionFilter extends OncePerRequestFilter {

    private final JwtService jwtService;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (request.getCookies() != null) {
            for (Cookie cookie : request.getCookies()) {
                if (AdminCookieFactory.SESSION_COOKIE.equals(cookie.getName())) {
                    jwtService.parseAdmin(cookie.getValue()).ifPresent(admin ->
                            SecurityContextHolder.getContext().setAuthentication(new AdminAuthenticationToken(admin)));
                }
            }
        }
        chain.doFilter(request, response);
    }
}

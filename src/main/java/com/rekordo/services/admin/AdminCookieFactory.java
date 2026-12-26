package com.rekordo.services.admin;

import com.rekordo.configuration.AdminProperties;
import com.rekordo.services.auth.oauth.OAuthService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;

/** The two cookies of the admin panel, both httpOnly and sent to the admin API alone. */
@Component
public class AdminCookieFactory {

    public static final String SESSION_COOKIE = "mc_admin";
    public static final String STATE_COOKIE = "mc_admin_state";

    private static final String PATH = "/api/v1/admin";

    private final Duration sessionTtl;
    private final boolean secure;

    public AdminCookieFactory(
            AdminProperties properties, @Value("${rekordo.auth.cookie-secure:true}") boolean secure) {
        this.sessionTtl = properties.sessionTtl();
        this.secure = secure;
    }

    public ResponseCookie session(String token) {
        return cookie(SESSION_COOKIE, token, "Strict", sessionTtl);
    }

    public ResponseCookie clearSession() {
        return cookie(SESSION_COOKIE, "", "Strict", Duration.ZERO);
    }

    /** Lax, because the callback is a navigation that Authentik's origin started. */
    public ResponseCookie state(String binding) {
        return cookie(STATE_COOKIE, binding, "Lax", OAuthService.STATE_LIFETIME);
    }

    public ResponseCookie clearState() {
        return cookie(STATE_COOKIE, "", "Lax", Duration.ZERO);
    }

    private ResponseCookie cookie(String name, String value, String sameSite, Duration maxAge) {
        return ResponseCookie.from(name, value)
                .httpOnly(true)
                .secure(secure)
                .sameSite(sameSite)
                .path(PATH)
                .maxAge(maxAge)
                .build();
    }
}

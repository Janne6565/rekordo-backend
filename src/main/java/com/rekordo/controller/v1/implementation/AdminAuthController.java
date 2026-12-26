package com.rekordo.controller.v1.implementation;

import com.rekordo.controller.v1.schema.AdminAuthApi;
import com.rekordo.services.admin.AdminAuthService;
import com.rekordo.services.admin.AdminCookieFactory;
import com.rekordo.services.auth.oauth.OAuthService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.Optional;

@RestController
@RequiredArgsConstructor
public class AdminAuthController implements AdminAuthApi {

    private static final Logger log = LoggerFactory.getLogger(AdminAuthController.class);

    private final AdminAuthService authService;
    private final AdminCookieFactory cookies;

    @Override
    public ResponseEntity<Void> adminLogin() {
        if (!authService.configured()) {
            return redirect(authService.appUrl("/admin?error=unavailable"));
        }
        OAuthService.Authorization authorization = authService.begin();
        return redirect(authorization.url(), cookies.state(authorization.binding()));
    }

    @Override
    public ResponseEntity<Void> adminCallback(String code, String state, String error, String binding) {
        if (!authService.configured()) {
            return redirect(authService.appUrl("/admin?error=unavailable"), cookies.clearState());
        }
        if (error != null || code == null) {
            // access_denied is Authentik's own policy turning somebody away.
            String reason = "access_denied".equals(error) ? "noAccess" : "failed";
            return redirect(authService.appUrl("/admin?error=" + reason), cookies.clearState());
        }
        try {
            Optional<String> session = authService.complete(code, state, binding);
            // The token goes in a cookie, never in the URL.
            return session.isPresent()
                    ? redirect(authService.appUrl("/admin"), cookies.clearState(), cookies.session(session.get()))
                    : redirect(authService.appUrl("/admin?error=noAccess"), cookies.clearState());
        } catch (RuntimeException e) {
            log.warn("Admin sign-in failed", e);
            return redirect(authService.appUrl("/admin?error=failed"), cookies.clearState());
        }
    }

    @Override
    public ResponseEntity<Void> adminLogout() {
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, cookies.clearSession().toString())
                .build();
    }

    private static ResponseEntity<Void> redirect(String url, ResponseCookie... set) {
        ResponseEntity.BodyBuilder response =
                ResponseEntity.status(HttpStatus.FOUND).location(URI.create(url));
        for (ResponseCookie cookie : set) {
            response.header(HttpHeaders.SET_COOKIE, cookie.toString());
        }
        return response.build();
    }
}

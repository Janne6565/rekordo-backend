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
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.regex.Pattern;

@RestController
@RequiredArgsConstructor
public class AdminAuthController implements AdminAuthApi {

    private static final Logger log = LoggerFactory.getLogger(AdminAuthController.class);

    /** The shape of an OAuth error code, the only thing from that parameter that is passed on. */
    private static final Pattern ERROR_CODE = Pattern.compile("[a-z_]{1,40}");

    private final AdminAuthService authService;
    private final AdminCookieFactory cookies;

    @Override
    public ResponseEntity<Void> adminLogin(boolean switchAccount) {
        if (!authService.configured()) {
            return redirect(authService.appUrl("/admin?error=unavailable"));
        }
        OAuthService.Authorization authorization = authService.begin(switchAccount);
        return redirect(authorization.url(), cookies.state(authorization.binding()));
    }

    @Override
    public ResponseEntity<Void> adminCallback(String code, String state, String error, String binding) {
        if (!authService.configured()) {
            return redirect(authService.appUrl("/admin?error=unavailable"), cookies.clearState());
        }
        if (error != null || code == null) {
            // access_denied is Authentik's own policy turning somebody away.
            return "access_denied".equals(error) ? noAccess(null) : failed(error);
        }
        try {
            AdminAuthService.SignIn signIn = authService.complete(code, state, binding);
            // The token goes in a cookie, never in the URL.
            return signIn.session() != null
                    ? redirect(authService.appUrl("/admin"), cookies.clearState(), cookies.session(signIn.session()))
                    : noAccess(signIn.name());
        } catch (RuntimeException e) {
            log.warn("Admin sign-in failed", e);
            return failed("exchange_failed");
        }
    }

    @Override
    public ResponseEntity<Void> adminLogout() {
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, cookies.clearSession().toString())
                .build();
    }

    private ResponseEntity<Void> noAccess(String name) {
        UriComponentsBuilder url =
                UriComponentsBuilder.fromUriString(authService.appUrl("/admin")).queryParam("error", "noAccess");
        if (name != null) {
            // As a variable, so that a name with & or + in it stays one value.
            url.queryParam("account", "{name}");
        }
        String target = name == null
                ? url.toUriString()
                : url.encode().buildAndExpand(name).toUriString();
        return redirect(target, cookies.clearState());
    }

    private ResponseEntity<Void> failed(String code) {
        String reason = code != null && ERROR_CODE.matcher(code).matches() ? code : "unknown";
        return redirect(authService.appUrl("/admin?error=failed&reason=" + reason), cookies.clearState());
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

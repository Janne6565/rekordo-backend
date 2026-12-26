package com.rekordo.controller.v1.implementation;

import com.rekordo.model.exception.OAuthFailedException;
import com.rekordo.services.admin.AdminAuthService;
import com.rekordo.services.admin.AdminCookieFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseCookie;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Where the browser ends up after Authentik, and what the address says when it went wrong. */
class AdminAuthControllerTest {

    private final AdminAuthService authService = mock(AdminAuthService.class);
    private final AdminCookieFactory cookies = mock(AdminCookieFactory.class);
    private final AdminAuthController controller = new AdminAuthController(authService, cookies);

    @BeforeEach
    void setUp() {
        when(authService.configured()).thenReturn(true);
        when(authService.appUrl(anyString())).thenAnswer(call -> "https://rekordo.example" + call.getArgument(0));
        when(cookies.clearState()).thenReturn(ResponseCookie.from("state", "").build());
        when(cookies.session(any())).thenReturn(ResponseCookie.from("session", "token").build());
    }

    private String callback(String code, String error) {
        return String.valueOf(controller.adminCallback(code, "st", error, "bind").getHeaders().getLocation());
    }

    @Test
    void neverPutsTheSessionInTheAddress() {
        when(authService.complete("code", "st", "bind")).thenReturn(new AdminAuthService.SignIn("Janne", "token"));

        assertThat(callback("code", null)).isEqualTo("https://rekordo.example/admin");
    }

    @Test
    void saysWhichAccountWasTurnedAway() {
        when(authService.complete("code", "st", "bind"))
                .thenReturn(new AdminAuthService.SignIn("Eve & {Söhne}+1", null));

        assertThat(callback("code", null))
                .isEqualTo("https://rekordo.example/admin?error=noAccess&account=Eve%20%26%20%7BS%C3%B6hne%7D%2B1");
        assertThat(callback(null, "access_denied")).isEqualTo("https://rekordo.example/admin?error=noAccess");
    }

    @Test
    void passesOnAnErrorCodeAndNothingElse() {
        when(authService.complete("code", "st", "bind")).thenThrow(new OAuthFailedException("no"));

        assertThat(callback(null, "server_error")).endsWith("/admin?error=failed&reason=server_error");
        assertThat(callback(null, "x&error=<b>")).endsWith("/admin?error=failed&reason=unknown");
        assertThat(callback(null, null)).endsWith("/admin?error=failed&reason=unknown");
        assertThat(callback("code", null)).endsWith("/admin?error=failed&reason=exchange_failed");
    }
}

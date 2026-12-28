package com.rekordo.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class AuthRateLimitFilterTest {

    private static final int ATTEMPTS = 2;
    private static final String CONFIRM = "/api/v1/auth/confirm-email";
    private static final String LOGIN = "/api/v1/auth/login";

    private final AuthRateLimitFilter filter = new AuthRateLimitFilter(ATTEMPTS);

    @Test
    void readingConfirmationStatusNeverSpendsTheSignInQuota() throws Exception {
        for (int i = 0; i < ATTEMPTS * 5; i++) {
            assertThat(send("GET", CONFIRM)).isEqualTo(200);
        }

        assertThat(send("POST", LOGIN)).isEqualTo(200);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "/api/v1/auth/register",
        LOGIN,
        "/api/v1/auth/forgot-password",
        CONFIRM,
        "/api/v1/auth/confirm-email/resend",
        "/api/v1/auth/confirm-email/request",
        "/api/v1/auth/email-change/cancel"
    })
    void attemptsBeyondTheQuotaAreRefused(String path) throws Exception {
        for (int i = 0; i < ATTEMPTS; i++) {
            assertThat(send("POST", path)).isEqualTo(200);
        }

        assertThat(send("POST", path)).isEqualTo(429);
    }

    private int send(String method, String path) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest(method, path), response, new MockFilterChain());
        return response.getStatus();
    }
}

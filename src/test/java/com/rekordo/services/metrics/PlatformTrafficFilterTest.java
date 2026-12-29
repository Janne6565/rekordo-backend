package com.rekordo.services.metrics;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class PlatformTrafficFilterTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final PlatformTrafficFilter filter = new PlatformTrafficFilter(registry);

    @BeforeEach
    void setUp() {
        filter.registerCounters();
    }

    @Test
    void countsEachRequestOnceUnderItsPlatform() throws Exception {
        send("/api/v1/sync", "Rekordo/8 CFNetwork/3826.500.111 Darwin/24.4.0");
        send("/api/v1/sync", "okhttp/4.12.0");
        send("/api/v1/sync", "okhttp/4.12.0");
        send("/api/v1/profiles/x", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)");
        send("/api/v1/profiles/x", "python-requests/2.32");

        assertThat(count("ios")).isEqualTo(1);
        assertThat(count("android")).isEqualTo(2);
        assertThat(count("web")).isEqualTo(1);
        assertThat(count("unknown")).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/actuator/health/liveness", "/api/v1/health", "/api/v1/admin/users"})
    void leavesOutWhatIsNotSomebodyUsingTheApp(String path) throws Exception {
        send(path, "Mozilla/5.0");

        assertThat(registry.find("rekordo.requests").counters()).hasSize(4).allMatch(c -> c.count() == 0);
    }

    /** The request has to go on down the chain whatever was counted. */
    private void send(String path, String userAgent) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
        request.addHeader("User-Agent", userAgent);
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request, new MockHttpServletResponse(), chain);
        assertThat(chain.getRequest()).isSameAs(request);
    }

    private double count(String platform) {
        return registry.get("rekordo.requests").tag("platform", platform).counter().count();
    }
}

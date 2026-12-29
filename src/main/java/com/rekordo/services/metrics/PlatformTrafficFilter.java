package com.rekordo.services.metrics;

import com.rekordo.model.core.ClientPlatform;
import com.rekordo.model.core.TokenMode;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Locale;

/**
 * Counts API requests by the client they came from.
 *
 * <p>A counter of its own rather than a tag on http.server.requests, which would multiply
 * every route and status by four for a question that is asked about neither.
 *
 * <p>Ahead of the security chain, so that requests it refuses are counted too.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
@RequiredArgsConstructor
public class PlatformTrafficFilter extends OncePerRequestFilter {

    private final MeterRegistry registry;

    /** At zero from the start, so a platform nobody has used yet reads as none, not as no data. */
    @PostConstruct
    void registerCounters() {
        for (ClientPlatform platform : ClientPlatform.values()) {
            counter(platform);
        }
        counter(null);
    }

    /** People's clients only: not the probes, and not the operator's own panel. */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return !path.startsWith("/api/") || path.startsWith("/api/v1/admin") || path.equals("/api/v1/health");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        counter(ClientPlatform.detect(
                        request.getHeader(ClientPlatform.HEADER),
                        request.getHeader(HttpHeaders.USER_AGENT),
                        TokenMode.fromHeader(request.getHeader(TokenMode.HEADER)) == TokenMode.DIRECT))
                .increment();
        chain.doFilter(request, response);
    }

    private Counter counter(ClientPlatform platform) {
        return Counter.builder("rekordo.requests")
                .description("API requests, by client platform")
                .tag("platform", platform == null ? "unknown" : platform.name().toLowerCase(Locale.ROOT))
                .register(registry);
    }
}

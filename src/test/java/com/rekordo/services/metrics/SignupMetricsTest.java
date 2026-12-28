package com.rekordo.services.metrics;

import com.rekordo.configuration.OAuthProperties;
import com.rekordo.model.core.ClientPlatform;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SignupMetricsTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private SignupMetrics metrics;

    @BeforeEach
    void setUp() {
        var google = new OAuthProperties.Provider("Google", "id", "secret", null, null, null, null, null, null, null);
        var apple = new OAuthProperties.Provider("Apple", "", "", null, null, null, null, null, null, null);
        metrics = new SignupMetrics(
                registry, new OAuthProperties("", null, Map.of("google", google, "apple", apple), List.of()));
        metrics.registerCounters();
    }

    @Test
    void everyKindOfSignUpStartsAtZero() {
        // Two usable methods, on three platforms and an unknown one.
        assertThat(registry.find("rekordo.signups").counters())
                .hasSize(8)
                .allMatch(counter -> counter.count() == 0);
    }

    @Test
    void countsByMethodAndPlatform() {
        metrics.on(new AccountCreatedEvent("google", ClientPlatform.IOS));
        metrics.on(new AccountCreatedEvent("email", null));

        assertThat(count("google", "ios")).isEqualTo(1);
        assertThat(count("email", "unknown")).isEqualTo(1);
        assertThat(count("email", "ios")).isZero();
    }

    private double count(String method, String platform) {
        return registry.get("rekordo.signups")
                .tag("method", method)
                .tag("platform", platform)
                .counter()
                .count();
    }
}

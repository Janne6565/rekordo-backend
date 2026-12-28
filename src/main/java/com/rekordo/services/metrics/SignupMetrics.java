package com.rekordo.services.metrics;

import com.rekordo.configuration.OAuthProperties;
import com.rekordo.entity.UserEntity;
import com.rekordo.model.core.ClientPlatform;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.Locale;

/** Counts accounts by how and on what they were made, once they are really there. */
@Component
@RequiredArgsConstructor
public class SignupMetrics {

    private final MeterRegistry registry;
    private final OAuthProperties oauthProperties;

    /** At zero from the start, or the first sign-up of each kind would never show as a rise. */
    @PostConstruct
    void registerCounters() {
        registerFor(UserEntity.SIGNUP_EMAIL);
        oauthProperties.safeProviders().forEach((id, provider) -> {
            if (provider.configured()) {
                registerFor(id);
            }
        });
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(AccountCreatedEvent event) {
        counter(event.method(), event.platform()).increment();
    }

    private void registerFor(String method) {
        for (ClientPlatform platform : ClientPlatform.values()) {
            counter(method, platform);
        }
        counter(method, null);
    }

    private Counter counter(String method, ClientPlatform platform) {
        return Counter.builder("rekordo.signups")
                .description("Accounts created, by sign-up method and client platform")
                .tag("method", method)
                .tag("platform", platform == null ? "unknown" : platform.name().toLowerCase(Locale.ROOT))
                .register(registry);
    }
}

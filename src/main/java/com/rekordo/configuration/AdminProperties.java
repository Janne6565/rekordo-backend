package com.rekordo.configuration;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * The admin panel's sign-in at Authentik.
 *
 * @param group      the Authentik group somebody has to be in
 * @param sessionTtl how long one sign-in lasts. The group is only read at sign-in, so this is
 *                   also the longest a removed member keeps access.
 */
@ConfigurationProperties(prefix = "rekordo.admin")
public record AdminProperties(
        String clientId,
        String clientSecret,
        String authorizeUrl,
        String tokenUrl,
        String group,
        Duration sessionTtl) {

    public boolean configured() {
        return clientId != null && !clientId.isBlank() && clientSecret != null && !clientSecret.isBlank();
    }
}

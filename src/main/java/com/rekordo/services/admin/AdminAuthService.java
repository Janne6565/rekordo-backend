package com.rekordo.services.admin;

import com.rekordo.configuration.AdminProperties;
import com.rekordo.configuration.OAuthProperties;
import com.rekordo.model.core.OAuthClient;
import com.rekordo.model.exception.OAuthFailedException;
import com.rekordo.services.auth.JwtService;
import com.rekordo.services.auth.oauth.OAuthService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.Duration;
import java.util.Map;

/**
 * Signing the operator in, through Authentik and nothing else.
 *
 * <p>Separate from {@link OAuthService}, which ends in a user account. This ends in a session
 * that names nobody in the users table, so no account of the app can ever be "made admin".
 */
@Service
@RequiredArgsConstructor
public class AdminAuthService {

    private static final Logger log = LoggerFactory.getLogger(AdminAuthService.class);

    /** What the state rows of this flow are filed under. Not a provider anybody can pick. */
    static final String FLOW = "admin";

    private final AdminProperties properties;
    private final OAuthProperties oauthProperties;
    private final OAuthService oauthService;
    private final JwtService jwtService;
    private final RestClient restClient = RestClient.builder().requestFactory(timeouts()).build();

    public boolean configured() {
        return properties.configured();
    }

    /**
     * @param switchAccount asks Authentik for the password again instead of reusing whoever is
     *                      signed in there, which is the only way out of having the wrong account
     */
    public OAuthService.Authorization begin(boolean switchAccount) {
        OAuthService.PendingState pending = oauthService.issueState(FLOW, OAuthClient.WEB);
        UriComponentsBuilder url = UriComponentsBuilder.fromUriString(properties.authorizeUrl())
                .queryParam("client_id", properties.clientId())
                .queryParam("redirect_uri", appUrl("/api/v1/admin/auth/callback"))
                .queryParam("response_type", "code")
                .queryParam("scope", "openid profile")
                .queryParam("state", pending.state());
        if (switchAccount) {
            url.queryParam("prompt", "login");
        }
        return new OAuthService.Authorization(url.build().encode().toUriString(), pending.binding());
    }

    /**
     * Finishes the flow.
     *
     * @return who it was, with a session only when they are in the group
     * @throws OAuthFailedException when the flow itself does not hold up
     */
    public SignIn complete(String code, String state, String binding) {
        oauthService.consumeState(FLOW, state, binding);
        AdminIdentity identity = AdminIdentity.read(exchange(code));
        if (!identity.audience().contains(properties.clientId())) {
            throw new OAuthFailedException("That sign-in was meant for another application.");
        }
        if (!identity.groups().contains(properties.group())) {
            log.warn("Admin sign-in refused: {} is not in {}", identity.name(), properties.group());
            return new SignIn(identity.name(), null);
        }
        log.info("Admin {} signed in", identity.name());
        return new SignIn(
                identity.name(),
                jwtService.issueAdminToken(identity.subject(), identity.name(), properties.sessionTtl()));
    }

    /** @param session null when Authentik knows them but they are not in the group */
    public record SignIn(String name, String session) {}

    /** A page of the web app, on the one origin this environment calls its own. */
    public String appUrl(String path) {
        String base = oauthProperties.publicBaseUrl();
        return (base.endsWith("/") ? base.substring(0, base.length() - 1) : base) + path;
    }

    private String exchange(String code) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "authorization_code");
        form.add("code", code);
        form.add("redirect_uri", appUrl("/api/v1/admin/auth/callback"));
        form.add("client_id", properties.clientId());
        form.add("client_secret", properties.clientSecret());
        Map<?, ?> token = restClient
                .post()
                .uri(properties.tokenUrl())
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(Map.class);
        if (token == null || !(token.get("id_token") instanceof String idToken)) {
            throw new OAuthFailedException("Authentik did not identify the account.");
        }
        return idToken;
    }

    private static SimpleClientHttpRequestFactory timeouts() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(10));
        return factory;
    }
}

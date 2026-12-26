package com.rekordo.services.admin;

import com.rekordo.configuration.AdminProperties;
import com.rekordo.configuration.JwtProperties;
import com.rekordo.configuration.OAuthProperties;
import com.rekordo.model.core.TokenType;
import com.rekordo.model.exception.OAuthFailedException;
import com.rekordo.services.auth.JwtService;
import com.rekordo.services.auth.oauth.OAuthService;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The admin sign-in against a token endpoint that answers whatever the test says. */
class AdminAuthServiceTest {

    private final OAuthService oauthService = mock(OAuthService.class);
    private final JwtService jwtService = new JwtService(new JwtProperties(
            "test-only-jwt-secret-not-for-production-0123456789",
            Duration.ofMinutes(15), Duration.ofDays(30), Duration.ofHours(12)));
    private HttpServer tokenEndpoint;
    private String claims;

    @BeforeEach
    void setUp() throws Exception {
        tokenEndpoint = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        tokenEndpoint.createContext("/token", exchange -> {
            String payload = Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(claims.getBytes(StandardCharsets.UTF_8));
            byte[] body = "{\"id_token\":\"e30.%s.sig\"}".formatted(payload).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        tokenEndpoint.start();
    }

    @AfterEach
    void tearDown() {
        tokenEndpoint.stop(0);
    }

    private AdminAuthService service() {
        return new AdminAuthService(
                new AdminProperties(
                        "rekordo-admin", "secret", "https://sso.example/authorize",
                        "http://localhost:" + tokenEndpoint.getAddress().getPort() + "/token",
                        "rekordo-admins", Duration.ofHours(8)),
                new OAuthProperties("https://rekordo.example/", null, Map.of(), List.of()),
                oauthService,
                jwtService);
    }

    @Test
    void sendsTheBrowserToAuthentikWithItsOwnCallback() {
        when(oauthService.issueState(any(), any())).thenReturn(new OAuthService.PendingState("st", "bind"));

        OAuthService.Authorization authorization = service().begin(false);

        assertThat(authorization.binding()).isEqualTo("bind");
        assertThat(authorization.url())
                .startsWith("https://sso.example/authorize?client_id=rekordo-admin")
                .contains("redirect_uri=https://rekordo.example/api/v1/admin/auth/callback")
                .contains("state=st")
                .doesNotContain("prompt");
        assertThat(service().begin(true).url()).endsWith("&prompt=login");
    }

    @Test
    void letsAMemberOfTheGroupInWithASessionThatIsNoUserToken() {
        claims = """
                {"sub":"abc","aud":"rekordo-admin","name":"Janne","groups":["other","rekordo-admins"]}""";

        String session = service().complete("code", "st", "bind").session();

        assertThat(jwtService.parseAdmin(session)).get().extracting("name").isEqualTo("Janne");
        assertThat(jwtService.parse(session, TokenType.ACCESS)).isEmpty();
        assertThat(jwtService.parse(session, TokenType.REFRESH)).isEmpty();
    }

    @Test
    void turnsAwaySomebodyOutsideTheGroup() {
        claims = """
                {"sub":"abc","aud":"rekordo-admin","name":"Eve","groups":["rekordo-admins-not"]}""";
        assertThat(service().complete("code", "st", "bind")).isEqualTo(new AdminAuthService.SignIn("Eve", null));

        claims = """
                {"sub":"abc","aud":"rekordo-admin","name":"Eve"}""";
        assertThat(service().complete("code", "st", "bind").session()).isNull();
    }

    @Test
    void refusesATokenIssuedToAnotherApplication() {
        claims = """
                {"sub":"abc","aud":"wichtler","name":"Janne","groups":["rekordo-admins"]}""";

        assertThatThrownBy(() -> service().complete("code", "st", "bind")).isInstanceOf(OAuthFailedException.class);
    }

    @Test
    void neverAsksForATokenWhenTheStateIsNotThisBrowsers() {
        when(oauthService.consumeState("admin", "st", null)).thenThrow(new OAuthFailedException("no"));

        assertThatThrownBy(() -> service().complete("code", "st", null)).isInstanceOf(OAuthFailedException.class);
    }
}

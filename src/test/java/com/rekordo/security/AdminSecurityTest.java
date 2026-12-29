package com.rekordo.security;

import com.rekordo.configuration.CacheConfig;
import com.rekordo.configuration.JwtProperties;
import com.rekordo.configuration.MusicBrainzProperties;
import com.rekordo.controller.v1.implementation.AdminController;
import com.rekordo.entity.UserEntity;
import com.rekordo.model.core.admin.AdminOverviewDto;
import com.rekordo.repository.UserRepository;
import com.rekordo.services.admin.AdminCookieFactory;
import com.rekordo.services.admin.AdminDirectoryService;
import com.rekordo.services.auth.JwtService;
import com.rekordo.services.storage.PhotoService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Who the two filter chains let through to the admin API, and who they do not. */
@WebMvcTest(AdminController.class)
@Import({CacheConfig.class, AdminSecurityConfig.class, SecurityConfig.class, JwtFilter.class, JwtService.class,
    SimpleMeterRegistry.class})
// The cache, MusicBrainz and the meter registry only because the slice starts the application
// class, which switches caching on, and picks up every filter bean, the metadata rate limiter
// and the traffic counter included.
@EnableConfigurationProperties({JwtProperties.class, MusicBrainzProperties.class})
class AdminSecurityTest {

    @Autowired private MockMvc mvc;
    @Autowired private JwtService jwtService;
    @MockitoBean private AdminDirectoryService directory;
    @MockitoBean private PhotoService photoService;
    @MockitoBean private UserRepository userRepository;

    private UserEntity user;

    @BeforeEach
    void setUp() {
        when(directory.overview()).thenReturn(new AdminOverviewDto(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11));
        user = new UserEntity();
        user.setId(UUID.randomUUID());
        user.setEmail("anna@example.com");
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
    }

    private static Cookie cookie(String token) {
        return new Cookie(AdminCookieFactory.SESSION_COOKIE, token);
    }

    @Test
    void letsAnAdminSessionIn() throws Exception {
        String session = jwtService.issueAdminToken("abc", "Janne", Duration.ofHours(1));

        mvc.perform(get("/api/v1/admin/overview").cookie(cookie(session)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.users").value(1));
        mvc.perform(get("/api/v1/admin/session").cookie(cookie(session)))
                .andExpect(jsonPath("$.name").value("Janne"));
    }

    @Test
    void refusesNobodyAtAll() throws Exception {
        mvc.perform(get("/api/v1/admin/overview")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/admin/users/" + user.getId())).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/admin/photos/" + user.getId() + "/content")).andExpect(status().isUnauthorized());
    }

    @Test
    void refusesAnOrdinaryAccountHoweverItsTokenIsPresented() throws Exception {
        String access = jwtService.issueAccessToken(user);

        mvc.perform(get("/api/v1/admin/overview").header("Authorization", "Bearer " + access))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/admin/overview").cookie(cookie(access))).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/admin/overview").cookie(cookie(jwtService.issueRefreshToken(user, true))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void refusesAnExpiredSession() throws Exception {
        String session = jwtService.issueAdminToken("abc", "Janne", Duration.ofSeconds(-1));

        mvc.perform(get("/api/v1/admin/overview").cookie(cookie(session))).andExpect(status().isUnauthorized());
    }
}

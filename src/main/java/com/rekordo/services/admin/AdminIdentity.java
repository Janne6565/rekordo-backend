package com.rekordo.services.admin;

import com.rekordo.model.exception.OAuthFailedException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * Who Authentik says just signed in.
 *
 * <p>The signature is not checked, and as in {@code IdTokenClaims} that is safe only because
 * the token came from Authentik's own token endpoint over TLS, in answer to this server.
 */
record AdminIdentity(String subject, String name, List<String> audience, List<String> groups) {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    static AdminIdentity read(String idToken) {
        String[] parts = idToken.split("\\.");
        if (parts.length < 2) {
            throw new OAuthFailedException("Authentik did not identify the account.");
        }
        JsonNode claims;
        try {
            claims = MAPPER.readTree(new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8));
        } catch (RuntimeException e) {
            throw new OAuthFailedException("Authentik did not identify the account.");
        }
        String subject = text(claims, "sub");
        if (subject == null) {
            throw new OAuthFailedException("Authentik did not identify the account.");
        }
        String name = text(claims, "name");
        String username = text(claims, "preferred_username");
        return new AdminIdentity(
                subject,
                name != null ? name : username != null ? username : subject,
                texts(claims.get("aud")),
                texts(claims.get("groups")));
    }

    private static String text(JsonNode claims, String field) {
        JsonNode value = claims.get(field);
        return value == null || !value.isString() || value.asString().isBlank() ? null : value.asString();
    }

    /** {@code aud} may be one string or a list of them; anything else counts as nothing. */
    private static List<String> texts(JsonNode value) {
        List<String> found = new ArrayList<>();
        if (value != null && value.isString()) {
            found.add(value.asString());
        } else if (value != null && value.isArray()) {
            for (JsonNode entry : value) {
                if (entry.isString()) {
                    found.add(entry.asString());
                }
            }
        }
        return found;
    }
}

package com.rekordo.security;

import com.rekordo.services.auth.JwtService.ParsedAdmin;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;

/**
 * The operator, signed in through Authentik. Deliberately not an {@link AuthenticationToken}:
 * there is no user of this app behind it, so {@link CurrentUser} must never find one.
 */
public class AdminAuthenticationToken extends AbstractAuthenticationToken {

    public static final String ROLE = "ADMIN";

    private final ParsedAdmin admin;

    public AdminAuthenticationToken(ParsedAdmin admin) {
        super(AuthorityUtils.createAuthorityList("ROLE_" + ROLE));
        this.admin = admin;
        setAuthenticated(true);
    }

    @Override
    public Object getCredentials() {
        return null;
    }

    @Override
    public ParsedAdmin getPrincipal() {
        return admin;
    }
}

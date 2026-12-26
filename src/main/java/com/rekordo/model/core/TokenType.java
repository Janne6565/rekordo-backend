package com.rekordo.model.core;

/**
 * Carried as a claim so a refresh token can never be presented as an access token. Without
 * this, a long-lived refresh token would authenticate every request.
 */
public enum TokenType {
    ACCESS,
    REFRESH,
    /** The operator's session on the admin panel. Names no account of this app at all. */
    ADMIN
}

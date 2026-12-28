package com.rekordo.services.metrics;

import com.rekordo.model.core.ClientPlatform;

/**
 * An account was made.
 *
 * @param method   "email", or the provider's id
 * @param platform null when the client was not recognised
 */
public record AccountCreatedEvent(String method, ClientPlatform platform) {}

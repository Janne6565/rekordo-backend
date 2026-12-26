package com.rekordo.model.core.admin;

import java.time.Instant;

/** Who is signed in to the admin panel, and until when. */
public record AdminSessionDto(String name, Instant expiresAt) {}

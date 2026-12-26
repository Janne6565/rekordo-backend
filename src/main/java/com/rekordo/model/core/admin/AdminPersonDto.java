package com.rekordo.model.core.admin;

import java.util.UUID;

/** One account, as far as a list has to name it. Handle, name and picture may all be null. */
public record AdminPersonDto(UUID id, String handle, String displayName, String email, String avatarUrl) {}

package com.rekordo.model.core.admin;

import java.util.UUID;

/**
 * One uploaded photo. Exactly one of {@code copyId} and {@code wishId} is set.
 *
 * @param title what it pictures; null when that has no name, or is gone from the account
 */
public record AdminPhotoDto(
        UUID id,
        String contentType,
        long byteSize,
        Long createdAt,
        UUID copyId,
        UUID wishId,
        String title,
        String artistName) {}

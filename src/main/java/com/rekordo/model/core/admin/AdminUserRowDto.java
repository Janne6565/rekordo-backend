package com.rekordo.model.core.admin;

import java.time.Instant;

/**
 * One line of the user list.
 *
 * @param copies       hidden and still unidentified ones included, unlike a friend's count
 * @param storageBytes photos and profile picture, the number the allowance is measured by
 * @param lastAddedAt  epoch milliseconds of the newest copy or wish, null when there is none
 */
public record AdminUserRowDto(
        AdminPersonDto person,
        boolean emailVerified,
        Instant joinedAt,
        long copies,
        long wishes,
        long friends,
        long photos,
        long storageBytes,
        Long lastAddedAt) {}

package com.rekordo.model.core.admin;

import com.rekordo.model.core.ClientPlatform;

import java.time.Instant;

/**
 * One line of the user list.
 *
 * @param signupMethod   "email" or a provider's id, null when it cannot be told
 * @param signupPlatform null for accounts made before it was recorded, and unknown clients
 * @param copies       hidden and still unidentified ones included, unlike a friend's count
 * @param copiesBeforeSignup added on a device before there was an account
 * @param firstCopyAt  epoch milliseconds by that device's clock, null without copies
 * @param storageBytes photos and profile picture, the number the allowance is measured by
 * @param lastAddedAt  epoch milliseconds of the newest copy or wish, null when there is none
 */
public record AdminUserRowDto(
        AdminPersonDto person,
        boolean emailVerified,
        Instant joinedAt,
        String signupMethod,
        ClientPlatform signupPlatform,
        long copies,
        long copiesBeforeSignup,
        Long firstCopyAt,
        long wishes,
        long friends,
        long photos,
        long storageBytes,
        Long lastAddedAt) {}

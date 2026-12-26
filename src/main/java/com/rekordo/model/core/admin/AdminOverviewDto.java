package com.rekordo.model.core.admin;

/**
 * The totals above the user list. Deleted records are not in any of them.
 *
 * @param mostCopies the largest collection any one account has
 * @param quotaBytes what every account together is allowed to store
 */
public record AdminOverviewDto(
        long users,
        long usersWithHandle,
        long usersWithAvatar,
        long usersWithPhotos,
        long copies,
        long mostCopies,
        long wishes,
        long mostWishes,
        long photos,
        long storageBytes,
        long quotaBytes) {}

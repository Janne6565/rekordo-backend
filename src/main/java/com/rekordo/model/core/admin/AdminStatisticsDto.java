package com.rekordo.model.core.admin;

import java.time.Instant;
import java.util.List;

/**
 * How the app is used, over all accounts.
 *
 * <p>Counted from what is stored now, so deleted accounts and records are missing from the
 * past as well. Nothing here knows about people who never made an account.
 *
 * @param groups             how many accounts are in each group, all of them, zeros included
 * @param copiesBeforeSignup copies added before their owner had an account
 * @param earliestFirstCopySeconds how long before its sign-up the earliest such account
 *                           started, null when there is none
 */
public record AdminStatisticsDto(
        Instant at,
        long users,
        long usersWithCopies,
        long copies,
        long copiesBeforeSignup,
        Long earliestFirstCopySeconds,
        List<Group> groups) {

    public record Group(AdminUserGroup group, long users) {}
}

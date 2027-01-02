package com.rekordo.model.core.admin;

/**
 * A group of accounts a number on the statistics page stands for, so that the user list can
 * show exactly the people who were counted.
 *
 * <p>{@code FIRST_*} is when the first copy was added, measured against the sign-up. The app
 * works without an account, so that is often before it.
 */
public enum AdminUserGroup {
    BEFORE_SIGNUP,
    FIRST_DAYS_BEFORE,
    FIRST_HOURS_BEFORE,
    FIRST_MINUTES_BEFORE,
    FIRST_MINUTES_AFTER,
    FIRST_HOURS_AFTER,
    FIRST_DAYS_AFTER,
    NO_COPIES,
    COPIES_1_TO_9,
    COPIES_10_TO_49,
    COPIES_50_TO_99,
    COPIES_100_UP,
    ACTIVE_7_DAYS,
    ACTIVE_30_DAYS,
    EMAIL_UNVERIFIED,
    METHOD_GOOGLE,
    METHOD_APPLE,
    METHOD_EMAIL,
    METHOD_UNKNOWN,
    PLATFORM_IOS,
    PLATFORM_ANDROID,
    PLATFORM_WEB,
    PLATFORM_UNKNOWN,
    WITH_HANDLE,
    WITH_WISHES,
    WITH_FRIENDS,
    WITH_PHOTOS,
    WITH_PUSH
}

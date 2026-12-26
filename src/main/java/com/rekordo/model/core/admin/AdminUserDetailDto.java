package com.rekordo.model.core.admin;

import com.rekordo.model.core.StorageUsageDto;
import com.rekordo.model.core.Visibility;

import java.util.List;

/**
 * The head of one account's page.
 *
 * @param hasPassword whether a password can sign in, beside any {@code providers}
 * @param providers   external sign-ins linked to it, e.g. "google"
 * @param pushDevices phones registered for notifications
 */
public record AdminUserDetailDto(
        AdminUserRowDto summary,
        boolean hasPassword,
        List<String> providers,
        StorageUsageDto storage,
        Sharing sharing,
        int pushDevices) {

    /** The account's own answers, or the defaults when it never gave any. */
    public record Sharing(
            Visibility collectionVisibility,
            Visibility wishlistVisibility,
            boolean findable,
            boolean pricesPublic,
            boolean ratingsShared) {}
}

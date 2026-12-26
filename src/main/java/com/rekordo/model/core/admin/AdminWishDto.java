package com.rekordo.model.core.admin;

import java.util.UUID;

/** One wishlist entry. {@code desiredFormat} is null when any format will do. */
public record AdminWishDto(
        UUID id,
        String albumId,
        String releaseId,
        String title,
        String artistName,
        Integer year,
        String desiredFormat,
        String note,
        String coverArtUrl,
        String pendingBarcode,
        Long createdAt) {}

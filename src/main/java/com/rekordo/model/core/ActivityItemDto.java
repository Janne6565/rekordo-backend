package com.rekordo.model.core;

import java.time.Instant;
import java.util.UUID;

/**
 * One record behind a feed line, for the detail sheet that opens from it.
 *
 * @param subjectId the copy for a copy line, the wishlist item for a wish line: the id the
 *                  friend's shelf or wishlist opens that record by.
 * @param format    the copy's format, or for a wish the format being hunted for; null for a
 *                  wish that wants any.
 */
public record ActivityItemDto(
        UUID subjectId,
        String title,
        String artistName,
        String releaseId,
        Format format,
        Integer year,
        String coverArtUrl,
        Instant occurredAt) {}

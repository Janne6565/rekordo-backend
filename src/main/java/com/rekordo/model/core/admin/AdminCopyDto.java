package com.rekordo.model.core.admin;

import com.rekordo.model.core.Format;

import java.time.Instant;
import java.util.UUID;

/**
 * One copy with everything its owner wrote on it.
 *
 * @param title          null while the copy waits for its barcode to be looked up
 * @param previewPhotoId the owner's first photo of it, for the admin photo endpoint
 * @param hidden         withheld from the owner's friends
 * @param manual         typed in by hand rather than found in a catalogue
 * @param createdAt      by the clock of the device it was added on
 * @param uploadedAt     when it reached the server, null when that was not recorded
 */
public record AdminCopyDto(
        UUID id,
        String releaseId,
        String albumId,
        String title,
        String artistName,
        Integer year,
        Format format,
        String label,
        String catalogNumber,
        String coverArtUrl,
        UUID previewPhotoId,
        String condition,
        String sleeveCondition,
        Double rating,
        Integer pricePaidCents,
        String currency,
        String purchasedOn,
        String purchasedAt,
        String notes,
        String pendingBarcode,
        boolean hidden,
        boolean manual,
        Long createdAt,
        Instant uploadedAt) {}

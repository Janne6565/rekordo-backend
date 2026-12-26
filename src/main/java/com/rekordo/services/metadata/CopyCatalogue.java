package com.rekordo.services.metadata;

import com.rekordo.entity.CopyEntity;
import com.rekordo.entity.ReleaseEntity;
import com.rekordo.model.core.Format;
import com.rekordo.model.core.ReleaseDto;
import com.rekordo.repository.ReleaseRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What the catalogue mirror knows about a list of copies, for a reader that is not the
 * owner's device: a friend's shelf and the admin panel.
 */
@Component
@RequiredArgsConstructor
public class CopyCatalogue {

    private static final String LOCAL_PREFIX = "local:";

    private final ReleaseRepository releaseRepository;
    private final MetadataService metadataService;

    /**
     * The release behind each copy, by {@link #keyOf}.
     *
     * <p>Copies typed in by hand carry their own release facts and point at
     * {@code local:<their own id>}, which is in no mirror and never will be, so they are
     * absent here rather than looked up.
     */
    @Transactional(readOnly = true)
    public Map<String, ReleaseDto> forCopies(List<CopyEntity> copies) {
        return lookup(
                copies.stream().map(CopyCatalogue::keyOf).toList(),
                copies.stream()
                        .filter(copy -> copy.getReleaseId() == null)
                        .map(CopyEntity::getAlbumId)
                        .toList());
    }

    /**
     * Pressings and albums in one map, keyed by the ids that were asked for.
     *
     * <p>An album is a group row and not a release. Only the device that made a copy may have
     * handed its album over as a release row; without the second lookup every other one
     * showed on a friend's shelf as "Untitled" by "Unknown artist" with no sleeve.
     */
    @Transactional(readOnly = true)
    public Map<String, ReleaseDto> lookup(Collection<String> releaseIds, Collection<String> albumIds) {
        Map<String, ReleaseDto> byId = new HashMap<>();
        List<String> releases = releaseIds.stream().filter(CopyCatalogue::inMirror).distinct().toList();
        if (!releases.isEmpty()) {
            for (ReleaseEntity release : releaseRepository.findAllByExternalIdIn(releases)) {
                byId.put(release.getExternalId(), MetadataMapper.toDto(release, null));
            }
        }
        List<String> albums = albumIds.stream()
                .filter(CopyCatalogue::inMirror)
                .filter(id -> !byId.containsKey(id))
                .distinct()
                .toList();
        if (!albums.isEmpty()) {
            byId.putAll(metadataService.describeAlbums(albums));
        }
        return byId;
    }

    /**
     * The key a copy's release facts live under: the pressing when one was chosen, the
     * album otherwise.
     *
     * <p>A copy whose owner never picked a pressing still has to draw on a friend's shelf,
     * and {@code MetadataService.getReleases} answers for an album id by describing the
     * album itself.
     */
    public static String keyOf(CopyEntity copy) {
        return copy.getReleaseId() != null ? copy.getReleaseId() : copy.getAlbumId();
    }

    /** The copy's own answer first, exactly as {@code copyFormat} does on the clients. */
    public static Format formatOf(CopyEntity copy, ReleaseDto release) {
        if (copy.getManualFormat() != null && !copy.getManualFormat().isBlank()) {
            try {
                return Format.valueOf(copy.getManualFormat().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                return Format.OTHER;
            }
        }
        return release == null ? Format.OTHER : release.format();
    }

    private static boolean inMirror(String id) {
        return id != null && !id.startsWith(LOCAL_PREFIX);
    }
}

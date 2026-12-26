package com.rekordo.services.metadata;

import com.rekordo.client.applemusic.AppleMusicClient;
import com.rekordo.client.discogs.DiscogsClient;
import com.rekordo.client.musicbrainz.MusicBrainzClient;
import com.rekordo.client.musicbrainz.MusicBrainzResponses;
import com.rekordo.entity.ReleaseEntity;
import com.rekordo.entity.ReleaseGroupEntity;
import com.rekordo.model.core.ExternalRef;
import com.rekordo.model.core.ReleaseSource;
import com.rekordo.model.core.TrackMediumDto;
import com.rekordo.model.core.TracklistDto;
import com.rekordo.model.core.TracklistUnavailableReason;
import com.rekordo.repository.ReleaseGroupRepository;
import com.rekordo.repository.ReleaseRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The titles behind a release's track count (design 26).
 *
 * <p>Answered from the mirror, and from the catalogue exactly once per release. Everything
 * about the section on the sheet follows from that one upstream call being expensive:
 * MusicBrainz is paced at one request per second for the whole process, so a sheet that
 * re-asked on every open would queue behind every search in the app.
 *
 * <p>A pressing is read from the catalogue it came from, because only that knows its sides.
 * Where that catalogue lists no titles, and for a copy that names an album and no pressing,
 * Apple Music's list for the same record stands in: see {@link #fromAppleByName}.
 *
 * <p>An absent tracklist is a normal answer here, not an error: it comes back as a
 * {@link TracklistUnavailableReason} inside a 200 so the client can draw the labelled box
 * 26e asks for. A catalogue failing to answer is the opposite: it is the one state worth
 * retrying, so it stays a 502.
 */
@Service
@RequiredArgsConstructor
public class TracklistService {

    private static final Logger log = LoggerFactory.getLogger(TracklistService.class);

    /** Enough that a deluxe edition ranked above the plain album does not hide it. */
    private static final int APPLE_CANDIDATES = 10;

    private final MusicBrainzClient musicBrainzClient;
    private final AppleMusicClient appleMusicClient;
    private final DiscogsClient discogsClient;
    private final ReleaseRepository releaseRepository;
    private final ReleaseGroupRepository releaseGroupRepository;
    private final MetadataService metadataService;
    private final TrackMirror trackMirror;

    @Transactional
    public TracklistDto tracklist(String releaseId) {
        ExternalRef ref = ExternalRef.parse(releaseId);
        Optional<ReleaseEntity> mirrored = releaseRepository.findByExternalId(ref.toString());

        if (!isCatalogued(releaseId)) {
            // A hand-entered `local:` copy, or an id from a client this build does not know.
            // Checked against the raw prefix and not the parsed one: ExternalRef treats an
            // unrecognised source as MusicBrainz, which makes `local:<uuid>` look exactly
            // like an mbid and sends it upstream to be told "Invalid mbid." at the cost of
            // a paced request.
            return unavailable(releaseId, mirrored, TracklistUnavailableReason.NOT_IN_CATALOGUE);
        }
        if (ref.source() == ReleaseSource.APPLE_MUSIC) {
            return fromAppleMusic(releaseId, ref, mirrored);
        }
        Optional<ReleaseGroupEntity> album = releaseGroupRepository.findByExternalId(ref.toString());
        if (album.isPresent() && mirrored.map(row -> namesAlbum(row, album.get())).orElse(true)) {
            return fromAlbum(releaseId, ref, album.get(), mirrored);
        }
        return ref.source() == ReleaseSource.DISCOGS
                ? fromDiscogs(releaseId, ref, mirrored)
                : fromMusicBrainz(releaseId, ref, mirrored);
    }

    /**
     * Whether a mirrored "release" is really an album.
     *
     * <p>A copy with no pressing is described by a release row carrying the album's own id.
     * Telling the two apart matters most for Discogs, whose masters and releases are both
     * plain integers: read as a release, master 64995 is somebody else's record entirely.
     */
    private static boolean namesAlbum(ReleaseEntity row, ReleaseGroupEntity album) {
        return album.getId().equals(row.getReleaseGroupId());
    }

    /** A copy or a wish that names no pressing, so there are no sides to get right. */
    private TracklistDto fromAlbum(
            String releaseId, ExternalRef ref, ReleaseGroupEntity album, Optional<ReleaseEntity> mirrored) {
        List<TrackMediumDto> media = fromAppleByName(album.getArtistName(), album.getTitle());
        if (media.isEmpty() && ref.source() == ReleaseSource.DISCOGS) {
            media = albumOnDiscogs(ref.id());
        }
        return answer(releaseId, media, mirrored);
    }

    private List<TrackMediumDto> albumOnDiscogs(String id) {
        // A pressing with no master is its own album, under "release-<id>".
        if (id.startsWith(DiscogsMapper.OWN_ALBUM_PREFIX)) {
            return numeric(id.substring(DiscogsMapper.OWN_ALBUM_PREFIX.length()))
                    .flatMap(discogsClient::release)
                    .map(release -> DiscogsTracklist.toMedia(release.tracklist(), release.formats()))
                    .orElse(List.of());
        }
        return numeric(id)
                .flatMap(discogsClient::master)
                .map(master -> DiscogsTracklist.toMedia(master.tracklist(), null))
                .orElse(List.of());
    }

    /**
     * A Discogs pressing, numbered the way its own sides are.
     *
     * <p>Every pressing arrives through a search, which carries no tracks, so the first sheet
     * to open one pays for the lookup and none after it does. An id the mirror does not hold is
     * not looked up: it could as well be a master, and the wrong record's titles are worse
     * than none.
     */
    private TracklistDto fromDiscogs(String releaseId, ExternalRef ref, Optional<ReleaseEntity> mirrored) {
        Optional<Long> id = numeric(ref.id());
        if (mirrored.isEmpty() || id.isEmpty()) {
            return unavailable(releaseId, mirrored, TracklistUnavailableReason.NOT_IN_CATALOGUE);
        }
        ReleaseEntity entity = mirrored.get();
        // Without a token nothing was asked, so nothing may be marked as answered.
        if (entity.getTracksFetchedAt() == null && discogsClient.looksUpById()) {
            List<TrackMediumDto> media = discogsClient.release(id.get())
                    .map(release -> DiscogsTracklist.toMedia(release.tracklist(), release.formats()))
                    .orElse(List.of());
            if (!media.isEmpty()) {
                // A search result states neither, and the header shows them while titles load.
                entity.setTrackCount(countOf(media));
                entity.setDiscCount(media.size());
            }
            trackMirror.store(entity, media);
        }
        return fromMirror(releaseId, entity);
    }

    /** The stored titles, or Apple's for the same record where the catalogue listed none. */
    private TracklistDto fromMirror(String releaseId, ReleaseEntity entity) {
        List<TrackMediumDto> media = trackMirror.read(entity, entity.getArtistName());
        if (!media.isEmpty()) {
            // The rows are the better count once they exist: the release row's own number came
            // from whichever payload first persisted it, and a search's total has been known to
            // disagree with what the lookup actually lists.
            return new TracklistDto(releaseId, countOf(media), entity.getDiscCount(), media, null);
        }
        return answer(releaseId, fromAppleByName(entity.getArtistName(), entity.getTitle()), Optional.of(entity));
    }

    /**
     * Apple's tracks for a record known only by its artist and title.
     *
     * <p>The catalogues share no identifiers, so the name has to match: see
     * {@link AppleMusicMapper#sameRecord}. Not written to the mirror, whose rows are what a
     * pressing's own catalogue says about it.
     */
    private List<TrackMediumDto> fromAppleByName(String artist, String title) {
        return AppleMusicMapper.sameRecord(
                        appleMusicClient.searchAlbums(artist + " " + title, APPLE_CANDIDATES), artist, title)
                .flatMap(album -> appleMusicClient.albumWithTracks(album.id()))
                .map(AppleMusicMapper::toMedia)
                .orElse(List.of());
    }

    private TracklistDto answer(String releaseId, List<TrackMediumDto> media, Optional<ReleaseEntity> mirrored) {
        return media.isEmpty()
                ? unavailable(releaseId, mirrored, TracklistUnavailableReason.NOT_IN_CATALOGUE)
                : new TracklistDto(releaseId, countOf(media), media.size(), media, null);
    }

    private static int countOf(List<TrackMediumDto> media) {
        return media.stream().mapToInt(medium -> medium.tracks().size()).sum();
    }

    private static Optional<Long> numeric(String id) {
        try {
            return Optional.of(Long.parseLong(id));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    /**
     * An Apple album's tracks, straight from Apple.
     *
     * <p>Not through the mirror: an Apple id names an album, never a pressing, and the
     * mirror's tracklist hangs off pressings. Apple is not paced and the client caches the
     * answer, so the "ask once" rule above holds without a row to mark. A copy picked from
     * the Apple search has no pressing, so its sheet asks with the album id, and this is
     * the only place those titles can come from.
     */
    private TracklistDto fromAppleMusic(String releaseId, ExternalRef ref, Optional<ReleaseEntity> mirrored) {
        List<TrackMediumDto> media = appleMusicClient.albumWithTracks(ref.id())
                .map(AppleMusicMapper::toMedia)
                .orElse(List.of());
        return answer(releaseId, media, mirrored);
    }

    private TracklistDto fromMusicBrainz(String releaseId, ExternalRef ref, Optional<ReleaseEntity> mirrored) {
        if (!isMbid(ref.id())) {
            return unavailable(releaseId, mirrored, TracklistUnavailableReason.NOT_IN_CATALOGUE);
        }
        Optional<ReleaseEntity> resolved = mirrored.or(() -> metadataService.mirrorRow(ref));
        if (resolved.isEmpty()) {
            return unavailable(releaseId, Optional.empty(), TracklistUnavailableReason.NOT_IN_CATALOGUE);
        }

        ReleaseEntity entity = resolved.get();
        if (entity.getTracksFetchedAt() == null) {
            fetchTracks(entity, ref);
        }

        return fromMirror(releaseId, entity);
    }

    /**
     * The one upstream call, for a release the mirror holds without its titles.
     *
     * <p>Every release persisted from a <em>search</em> lands here: a search result carries
     * media with a count and no tracks at all, so the first sheet that opens it pays for the
     * lookup and no sheet after that does.
     */
    private void fetchTracks(ReleaseEntity entity, ExternalRef ref) {
        Optional<MusicBrainzResponses.Release> release =
                musicBrainzClient.lookupRelease(ref.id());
        if (release.isPresent() && TrackMirror.carriesTracks(release.get())) {
            trackMirror.store(entity, release.get());
            return;
        }
        // Nothing came back, or nothing with tracks on it. Marked anyway — an unmarked
        // release re-queries on every open, which is the trap `has_cover_art` exists to
        // avoid for covers.
        log.debug("MusicBrainz has no tracklist for {}", entity.getExternalId());
        entity.setTracksFetchedAt(Instant.now());
        releaseRepository.save(entity);
    }

    private TracklistDto unavailable(
            String releaseId, Optional<ReleaseEntity> entity, TracklistUnavailableReason reason) {
        return new TracklistDto(
                releaseId,
                entity.map(ReleaseEntity::getTrackCount).orElse(null),
                entity.map(ReleaseEntity::getDiscCount).orElse(null),
                List.of(),
                reason);
    }

    /**
     * Whether the id names a catalogue this app reads, rather than the copy's own store.
     *
     * <p>An unprefixed id passes: every id written before there were two catalogues came
     * from MusicBrainz, and {@link ExternalRef} still reads them that way. A prefix that
     * exists but names nothing — {@code local:} — does not.
     */
    private static boolean isCatalogued(String releaseId) {
        int separator = releaseId.indexOf(':');
        if (separator < 0) {
            return true;
        }
        String prefix = releaseId.substring(0, separator);
        for (ReleaseSource source : ReleaseSource.values()) {
            if (source.prefix().equalsIgnoreCase(prefix)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isMbid(String id) {
        try {
            UUID.fromString(id);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}

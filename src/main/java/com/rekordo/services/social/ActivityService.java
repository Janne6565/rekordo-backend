package com.rekordo.services.social;

import com.rekordo.entity.ActivityEventEntity;
import com.rekordo.entity.ReleaseEntity;
import com.rekordo.entity.ReleaseGroupEntity;
import com.rekordo.entity.UserEntity;
import com.rekordo.entity.WishlistItemEntity;
import com.rekordo.model.core.ActivityActorDto;
import com.rekordo.model.core.ActivityEntryDto;
import com.rekordo.model.core.ActivityFeedDto;
import com.rekordo.model.core.ActivityItemDto;
import com.rekordo.model.core.ActivityType;
import com.rekordo.model.core.CopyOrigin;
import com.rekordo.model.core.ExternalRef;
import com.rekordo.model.core.Format;
import com.rekordo.repository.ActivityEventRepository;
import com.rekordo.repository.CopyRepository;
import com.rekordo.repository.ReleaseGroupRepository;
import com.rekordo.repository.ReleaseRepository;
import com.rekordo.repository.UserRepository;
import com.rekordo.repository.WishlistItemRepository;
import com.rekordo.services.metadata.MetadataService;
import com.rekordo.services.storage.AvatarService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * The Friends feed: what gets written, and what anybody is allowed to read back.
 *
 * <p>Two rules do most of the work here. Nothing is written unless the client said the
 * record was added by hand — silence is the default, so a client whose intent we cannot
 * read announces nothing. And nothing is read back without asking
 * {@link VisibilityService} again at request time, so closing a shelf takes the history
 * with it instead of leaving it scattered across other people's feeds.
 */
@Service
@RequiredArgsConstructor
public class ActivityService {

    private static final Logger log = LoggerFactory.getLogger(ActivityService.class);

    /** How many lines the feed hands back. */
    private static final int FEED_SIZE = 50;

    /**
     * Read wider than that before filtering. Events belonging to a shelf that has since
     * closed drop out here, and reading exactly fifty would return a short page whenever
     * one did.
     */
    private static final int SCAN_SIZE = 400;

    /**
     * Adds by one person inside this window become one line. Somebody cataloguing a crate
     * on a Sunday afternoon is one event in their friends' lives, not eleven.
     */
    private static final Duration COLLAPSE_WINDOW = Duration.ofHours(2);

    private static final int COLLAPSED_COVERS = 5;

    /**
     * The most records one line hands the detail sheet. A burst is bounded by the scan
     * anyway; this keeps one evening of cataloguing from making the feed itself heavy.
     */
    private static final int MAX_ITEMS = 60;

    private final ActivityEventRepository activityRepository;
    private final CopyRepository copyRepository;
    private final ReleaseRepository releaseRepository;
    private final ReleaseGroupRepository releaseGroupRepository;
    private final WishlistItemRepository wishlistItemRepository;
    private final UserRepository userRepository;
    private final VisibilityService visibilityService;
    private final MetadataService metadataService;

    /**
     * Record that a copy was added by hand.
     *
     * <p>Called from the sync push for rows that did not exist before. An edit to an
     * existing copy pushes the same record again and must not announce it twice, which the
     * unique index on (actor, type, subject) enforces even if a caller forgets.
     *
     * @param occurredAt the device's own clock, in epoch millis
     */
    @Transactional
    public void recordCopyAdded(
            UUID actorId,
            UUID copyId,
            CopyOrigin origin,
            String releaseId,
            String albumId,
            String title,
            String artist,
            Long occurredAt) {
        if (origin != CopyOrigin.MANUAL) {
            // An import, a first sign-in, or a client that did not say. All silent.
            return;
        }
        if (activityRepository.existsByActorIdAndTypeAndSubjectId(actorId, ActivityType.COPY_ADDED, copyId)
                || activityRepository.existsByActorIdAndTypeAndSubjectId(
                        actorId, ActivityType.WISH_FULFILLED, copyId)) {
            return;
        }
        // "Off the wishlist, onto the shelf" is a better line than "added a copy", and it is
        // the same event -- so which one this is depends on whether they were hunting for it.
        Optional<WishMatch> wish = wishFor(actorId, releaseId, albumId);
        ActivityType type = wish.isPresent() ? ActivityType.WISH_FULFILLED : ActivityType.COPY_ADDED;
        // The album when no pressing was chosen: the feed draws its record through
        // MetadataService.getReleases, which answers for an album id by describing the album.
        save(
                actorId,
                type,
                copyId,
                releaseId != null ? releaseId : albumId,
                title,
                artist,
                null,
                wish.map(WishMatch::since).orElse(null),
                occurredAt);
    }

    /**
     * The wish a copy fulfilled. {@code since} is when the oldest matching wish was made, and
     * null when none of them says -- the line is still a find, it just cannot be dated.
     */
    private record WishMatch(Instant since) {}

    /**
     * Whether this album was on their wishlist when the copy turned up.
     *
     * <p>The wish is keyed by album and the copy by release, so this walks the copy's
     * release up to its group. A hand-entered copy points at no catalogue row at all and
     * simply never matches, which is the right answer -- nobody wishes for a pressing that
     * exists in one person's collection.
     */
    private Optional<WishMatch> wishFor(UUID actorId, String releaseId, String albumId) {
        // A copy that knows its own album asks the question directly. Before the copy
        // carried one this had to resolve the pressing first, so a wish went unmatched
        // whenever this server had never mirrored the pressing that satisfied it.
        if (albumId != null && !albumId.startsWith("local:")) {
            return wishFor(actorId, albumId);
        }
        if (releaseId == null || releaseId.startsWith("local:")) {
            return Optional.empty();
        }
        return releaseRepository
                .findByExternalId(releaseId)
                .flatMap(release -> releaseGroupRepository.findById(release.getReleaseGroupId()))
                .flatMap(group -> wishFor(actorId, group.getExternalId()));
    }

    private Optional<WishMatch> wishFor(UUID actorId, String albumId) {
        List<WishlistItemEntity> wishes =
                wishlistItemRepository.findAllByUserIdAndAlbumIdAndDeletedAtIsNull(actorId, albumId);
        if (wishes.isEmpty()) {
            return Optional.empty();
        }
        Instant since = wishes.stream()
                .map(WishlistItemEntity::getCreatedAt)
                .filter(Objects::nonNull)
                .min(Long::compare)
                .map(Instant::ofEpochMilli)
                .orElse(null);
        return Optional.of(new WishMatch(since));
    }

    /**
     * @param wantedFormat the format being hunted for, or null for a wish that wants any.
     *                     Stored on the line because an album has no format of its own —
     *                     without it the feed can say what somebody is looking for but not
     *                     draw it.
     */
    @Transactional
    public void recordWishAdded(
            UUID actorId,
            UUID wishId,
            String albumId,
            String title,
            String artist,
            String wantedFormat,
            Long occurredAt) {
        if (activityRepository.existsByActorIdAndTypeAndSubjectId(actorId, ActivityType.WISH_ADDED, wishId)) {
            return;
        }
        save(actorId, ActivityType.WISH_ADDED, wishId, albumId, title, artist, wantedFormat, null, occurredAt);
    }

    @Transactional
    public void recordFriendshipAccepted(UUID actorId, UUID otherId) {
        if (activityRepository.existsByActorIdAndTypeAndSubjectId(
                actorId, ActivityType.FRIENDSHIP_ACCEPTED, otherId)) {
            return;
        }
        save(actorId, ActivityType.FRIENDSHIP_ACCEPTED, otherId, null, null, null, null, null, null);
    }

    /**
     * Forget everything said about one record.
     *
     * <p>Deleting a copy has to take its announcement with it. A line saying somebody added
     * a record they have since removed is a claim about them that is no longer true.
     */
    @Transactional
    public void forget(UUID actorId, UUID subjectId) {
        activityRepository.deleteAllByActorIdAndSubjectId(actorId, subjectId);
    }

    private void save(
            UUID actorId,
            ActivityType type,
            UUID subjectId,
            String releaseId,
            String title,
            String artist,
            String wantedFormat,
            Instant wishedSince,
            Long occurredAt) {
        Instant now = Instant.now();
        // A copy typed in by hand carries its own title; a matched one carries none, and the
        // name comes from the mirror. Resolved once, here, rather than on every read -- the
        // mirror is a cache that may be evicted, and a feed line that loses its title six
        // months later is worse than one that cannot be re-resolved.
        if (isBlank(title) && releaseId != null && !releaseId.startsWith("local:")) {
            ReleaseEntity release = releaseRepository.findByExternalId(releaseId).orElse(null);
            if (release != null) {
                title = release.getTitle();
                artist = isBlank(artist) ? release.getArtistName() : artist;
            } else {
                // A copy with no pressing chosen names its album here, and an album is a
                // group row, not a release. Without this the line was stored with no title,
                // which the clients draw as a sentence about nothing.
                ReleaseGroupEntity album = releaseGroupRepository
                        .findByExternalId(ExternalRef.parse(releaseId).toString())
                        .orElse(null);
                if (album != null) {
                    title = album.getTitle();
                    artist = isBlank(artist) ? album.getArtistName() : artist;
                }
            }
        }
        ActivityEventEntity event = new ActivityEventEntity();
        event.setId(UUID.randomUUID());
        event.setActorId(actorId);
        event.setType(type);
        event.setSubjectId(subjectId);
        event.setReleaseId(releaseId);
        event.setTitle(title);
        event.setArtistName(artist);
        event.setWantedFormat(wantedFormat);
        event.setWishedSince(wishedSince);
        event.setOccurredAt(clamp(occurredAt, now));
        event.setRecordedAt(now);
        activityRepository.save(event);
        log.debug("Recorded {} by {} about {}", type, actorId, subjectId);
    }

    /**
     * The device's own time, trusted — but never allowed to be in the future.
     *
     * <p>Trusting the client is the right call for a local-first app: a copy added on a
     * plane and synced two days later belongs where the person put it, not where the server
     * first heard of it. What that cannot be allowed to buy is a permanent place at the top
     * of every friend's feed, which is all this clamp prevents.
     */
    private static Instant clamp(Long occurredAt, Instant now) {
        if (occurredAt == null) {
            return now;
        }
        Instant claimed = Instant.ofEpochMilli(occurredAt);
        return claimed.isAfter(now) ? now : claimed;
    }

    /**
     * The feed, as one viewer is allowed to see it.
     *
     * <p>Visibility is applied here, on the way out, rather than when the event was written.
     * That is what makes "Only me" reach backwards: the lines do not have to be found and
     * deleted from anywhere, they simply stop being readable.
     */
    @Transactional(readOnly = true)
    public ActivityFeedDto feed(UUID viewerId, Collection<UUID> friendIds) {
        List<UUID> actorIds = new ArrayList<>(friendIds);
        if (actorIds.isEmpty()) {
            return new ActivityFeedDto(List.of());
        }
        // Your own lines are read back too: "You accepted Anna Reuter's friend request"
        // is news to you and to nobody else, and the row is stored against you.
        actorIds.add(viewerId);

        List<ActivityEventEntity> events =
                activityRepository.feedFor(actorIds, PageRequest.of(0, SCAN_SIZE));
        // Whether the viewer may see this person's shelf or wishlist at all is decided
        // before the burst is folded; whether one copy in it is still shown, after. A burst
        // of seven with two since hidden is one line about five shown copies plus two
        // hidden: copyCount keeps meaning what older clients read it as, and the detail
        // sheet adds hiddenCount back to say what the friend did.
        List<ActivityEventEntity> readable = events.stream()
                .filter(event -> mayReadActor(viewerId, event))
                .toList();
        Set<UUID> withheld = readable.stream()
                .filter(event -> isAboutACopy(event) && !copyStillShown(event))
                .map(ActivityEventEntity::getId)
                .collect(Collectors.toSet());

        return new ActivityFeedDto(
                collapse(viewerId, readable, event -> !withheld.contains(event.getId()), lookupsFor(readable)));
    }

    /**
     * What one viewer is allowed to see from the last stretch — the Sunday digest's window.
     *
     * <p>Visibility is applied here, at send time, exactly as it is for the feed. That is
     * the whole reason the digest reads through this service rather than the repository: a
     * shelf closed on Saturday must not turn up in Sunday's mail, and a mail is the one copy
     * of a claim that cannot be taken back.
     *
     * <p>Only what somebody put on a shelf. Accepted requests are personal news and belong
     * in the feed, not in a summary about other people's records; wishes are not records.
     */
    @Transactional(readOnly = true)
    public List<ActivityEntryDto> since(UUID viewerId, Collection<UUID> friendIds, Instant since) {
        if (friendIds.isEmpty()) {
            return List.of();
        }
        List<ActivityEventEntity> events = activityRepository
                .feedSince(List.copyOf(friendIds), since, PageRequest.of(0, SCAN_SIZE))
                .stream()
                .filter(event -> event.getType() == ActivityType.COPY_ADDED
                        || event.getType() == ActivityType.WISH_FULFILLED)
                .filter(event -> mayRead(viewerId, event))
                .toList();

        return collapse(viewerId, events, event -> true, lookupsFor(events));
    }

    /** Everything a page of lines needs looked up, fetched once for the whole page. */
    private record Lookups(
            Map<UUID, UserEntity> actors,
            Map<String, ReleaseEntity> releases,
            Map<String, String> albumCovers,
            Map<String, Integer> albumYears,
            Map<UUID, Integer> wishYears) {}

    private Lookups lookupsFor(List<ActivityEventEntity> events) {
        Map<String, ReleaseEntity> releases = releasesOf(events);
        return new Lookups(
                actorsOf(events),
                releases,
                albumCoversOf(events, releases),
                albumYearsOf(events, releases),
                wishYearsOf(events));
    }

    private boolean mayRead(UUID viewerId, ActivityEventEntity event) {
        return mayReadActor(viewerId, event) && (!isAboutACopy(event) || copyStillShown(event));
    }

    private static boolean isAboutACopy(ActivityEventEntity event) {
        return event.getType() == ActivityType.COPY_ADDED || event.getType() == ActivityType.WISH_FULFILLED;
    }

    /** Whether the viewer may read this kind of line from this person at all. */
    private boolean mayReadActor(UUID viewerId, ActivityEventEntity event) {
        return switch (event.getType()) {
            // The two people in it, and nobody else. They read different sentences off
            // the same row — see byViewer in toDto — because it is news to the one who
            // asked and a note of what they did to the one who accepted.
            case FRIENDSHIP_ACCEPTED -> event.getActorId().equals(viewerId)
                    || Objects.equals(event.getSubjectId(), viewerId);
            case WISH_ADDED -> visibilityService.canSeeWishlist(viewerId, event.getActorId());
            case COPY_ADDED, WISH_FULFILLED -> visibilityService.canSeeCollection(viewerId, event.getActorId());
        };
    }

    /**
     * A line about a copy survives only as long as the copy does.
     *
     * <p>Deleting is handled by {@link #forget}, but hiding one copy is a mergeable field
     * that arrives through sync with no hook of its own, so the feed checks it here.
     */
    private boolean copyStillShown(ActivityEventEntity event) {
        if (event.getSubjectId() == null) {
            return true;
        }
        return copyRepository
                .findById(event.getSubjectId())
                .filter(copy -> copy.getDeletedAt() == null)
                .filter(copy -> !copy.isHidden())
                .isPresent();
    }

    /**
     * Fold a burst of adds by one person into a single line.
     *
     * <p>Only adjacent events by the same actor within the window, which keeps this a
     * rendering decision rather than something baked into the stored rows — the window can
     * change without a migration.
     */
    private List<ActivityEntryDto> collapse(
            UUID viewerId,
            List<ActivityEventEntity> events,
            Predicate<ActivityEventEntity> shown,
            Lookups lookups) {
        List<ActivityEntryDto> entries = new ArrayList<>();
        int index = 0;
        while (index < events.size() && entries.size() < FEED_SIZE) {
            ActivityEventEntity head = events.get(index);
            int end = index + 1;
            if (head.getType() == ActivityType.COPY_ADDED) {
                while (end < events.size()
                        && events.get(end).getType() == ActivityType.COPY_ADDED
                        && events.get(end).getActorId().equals(head.getActorId())
                        && Duration.between(events.get(end).getOccurredAt(), head.getOccurredAt())
                                .compareTo(COLLAPSE_WINDOW)
                                <= 0) {
                    end++;
                }
            }
            List<ActivityEventEntity> group = events.subList(index, end);
            List<ActivityEventEntity> visible = group.stream().filter(shown).toList();
            // A line whose every record has since been hidden says nothing anybody may read.
            if (!visible.isEmpty()) {
                entries.add(toDto(viewerId, visible, group.size() - visible.size(), lookups));
            }
            index = end;
        }
        return entries;
    }

    /**
     * @param visible     the records of the line the viewer may still see, newest first
     * @param hiddenCount how many more the burst held that have since been hidden or deleted
     */
    private ActivityEntryDto toDto(
            UUID viewerId, List<ActivityEventEntity> visible, int hiddenCount, Lookups lookups) {
        ActivityEventEntity head = visible.getFirst();
        int copyCount = visible.size();
        Map<UUID, UserEntity> actors = lookups.actors();
        Map<String, ReleaseEntity> releases = lookups.releases();
        Map<String, String> albumCovers = lookups.albumCovers();
        ReleaseEntity release = head.getReleaseId() == null ? null : releases.get(head.getReleaseId());
        List<String> covers = copyCount > 1
                ? visible.stream()
                        .limit(COLLAPSED_COVERS)
                        .map(event -> coverOf(event, releases, albumCovers))
                        .filter(url -> url != null)
                        .toList()
                : List.of();
        List<ActivityItemDto> items = head.getType() == ActivityType.FRIENDSHIP_ACCEPTED
                ? List.of()
                : visible.stream()
                        .limit(MAX_ITEMS)
                        .map(event -> itemOf(event, lookups))
                        .toList();
        /*
         * An accepted request is the one line both sides can see, and neither of them
         * wants to be told their own name: the person drawn is always the other one, and
         * byViewer says which way round it was so the client can pick the sentence.
         */
        boolean byViewer = head.getType() == ActivityType.FRIENDSHIP_ACCEPTED
                && head.getActorId().equals(viewerId);
        return new ActivityEntryDto(
                head.getId(),
                head.getType(),
                byViewer ? personOf(head.getSubjectId(), actors) : actorOf(head, actors),
                head.getTitle(),
                head.getArtistName(),
                head.getReleaseId(),
                formatOf(head, release),
                yearOf(head, lookups),
                coverOf(head, releases, albumCovers),
                head.getOccurredAt(),
                copyCount,
                covers,
                byViewer,
                items,
                hiddenCount,
                head.getWishedSince());
    }

    private ActivityItemDto itemOf(ActivityEventEntity event, Lookups lookups) {
        ReleaseEntity release = event.getReleaseId() == null ? null : lookups.releases().get(event.getReleaseId());
        return new ActivityItemDto(
                event.getSubjectId(),
                event.getTitle(),
                event.getArtistName(),
                event.getReleaseId(),
                formatOf(event, release),
                yearOf(event, lookups),
                coverOf(event, lookups.releases(), lookups.albumCovers()),
                event.getOccurredAt());
    }

    /**
     * The year to print beside a record: the pressing's, else the wish's own, else the
     * album's first release. A wish and a copy with no pressing chosen both store an album
     * id, which the release mirror never holds.
     */
    private static Integer yearOf(ActivityEventEntity event, Lookups lookups) {
        if (event.getReleaseId() == null) {
            return null;
        }
        if (event.getType() == ActivityType.WISH_ADDED) {
            Integer wished = lookups.wishYears().get(event.getSubjectId());
            return wished != null ? wished : lookups.albumYears().get(event.getReleaseId());
        }
        ReleaseEntity release = lookups.releases().get(event.getReleaseId());
        return release != null ? release.getYear() : lookups.albumYears().get(event.getReleaseId());
    }

    /** First-release years for the lines in a page that name an album rather than a pressing. */
    private Map<String, Integer> albumYearsOf(
            List<ActivityEventEntity> events, Map<String, ReleaseEntity> releases) {
        Set<String> ids = new HashSet<>();
        for (ActivityEventEntity event : events) {
            String id = event.getReleaseId();
            if (id != null && !id.startsWith("local:") && !releases.containsKey(id)) {
                ids.add(id);
            }
        }
        Map<String, Integer> years = new HashMap<>();
        if (ids.isEmpty()) {
            return years;
        }
        for (ReleaseGroupEntity group : releaseGroupRepository.findAllByExternalIdIn(ids)) {
            if (group.getFirstReleaseYear() != null) {
                years.put(group.getExternalId(), group.getFirstReleaseYear());
            }
        }
        return years;
    }

    /** The year each wish in a page names, read off the wish itself. */
    private Map<UUID, Integer> wishYearsOf(List<ActivityEventEntity> events) {
        Set<UUID> ids = new HashSet<>();
        for (ActivityEventEntity event : events) {
            if (event.getType() == ActivityType.WISH_ADDED && event.getSubjectId() != null) {
                ids.add(event.getSubjectId());
            }
        }
        Map<UUID, Integer> years = new HashMap<>();
        if (ids.isEmpty()) {
            return years;
        }
        for (WishlistItemEntity wish : wishlistItemRepository.findAllById(ids)) {
            if (wish.getYear() != null) {
                years.put(wish.getId(), wish.getYear());
            }
        }
        return years;
    }

    private ActivityActorDto actorOf(ActivityEventEntity event, Map<UUID, UserEntity> actors) {
        return personOf(event.getActorId(), actors);
    }

    /**
     * One person, thin. An id with no row behind it still answers, with nothing but the
     * id: a feed line is not worth dropping over a name that could not be looked up.
     */
    private ActivityActorDto personOf(UUID id, Map<UUID, UserEntity> actors) {
        UserEntity person = id == null ? null : actors.get(id);
        return person == null
                ? new ActivityActorDto(id, null, null, null)
                : new ActivityActorDto(
                        person.getId(), person.getHandle(), person.getDisplayName(), AvatarService.urlFor(person));
    }

    /**
     * The picture for one line.
     *
     * <p>Two lookups, because a WISH_ADDED line stores an <em>album</em> id where every
     * other type stores a pressing's. Looking an album up in the release mirror never
     * matches, which is why every wish line drew a blank tile: not a missing cover, a
     * lookup in the wrong table.
     */
    private String coverOf(
            ActivityEventEntity event, Map<String, ReleaseEntity> releases, Map<String, String> albumCovers) {
        if (event.getReleaseId() == null) {
            return null;
        }
        if (event.getType() == ActivityType.WISH_ADDED) {
            return albumCovers.get(event.getReleaseId());
        }
        ReleaseEntity release = releases.get(event.getReleaseId());
        if (release == null) {
            // A copy with no pressing chosen stores its album's id, which the release mirror
            // does not hold -- so it is drawn the way a wish for that album is.
            return albumCovers.get(event.getReleaseId());
        }
        if (Boolean.FALSE.equals(release.getHasCoverArt())) {
            return null;
        }
        return release.getCoverArtUrl();
    }

    /**
     * The format the tile should draw.
     *
     * <p>A wish is a want for an album in a format, so the line's format is the one being
     * hunted for rather than any pressing's — the entry for the vinyl of a record they
     * already own on CD should look like the thing they are after. Null for a wish that
     * wants any, and for a format this build does not know: the tile falls back to its
     * no-format placeholder, which is what it drew before either way.
     */
    private Format formatOf(ActivityEventEntity event, ReleaseEntity release) {
        if (event.getType() != ActivityType.WISH_ADDED) {
            return release == null ? null : release.getFormat();
        }
        String wanted = event.getWantedFormat();
        if (wanted == null || wanted.isBlank()) {
            return null;
        }
        try {
            return Format.valueOf(wanted);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * Album covers for the wish lines in one page, resolved without going upstream.
     *
     * <p>The feed is a read, and a page of unknown albums must not become a page of paced
     * catalogue calls with somebody waiting. What the mirror holds is answered at once and
     * the rest heal when a wishlist screen asks for them properly.
     */
    private Map<String, String> albumCoversOf(
            List<ActivityEventEntity> events, Map<String, ReleaseEntity> releases) {
        Set<String> ids = new HashSet<>();
        Set<String> unmirroredCopies = new HashSet<>();
        for (ActivityEventEntity event : events) {
            String id = event.getReleaseId();
            if (id == null || id.startsWith("local:")) {
                continue;
            }
            switch (event.getType()) {
                case WISH_ADDED -> ids.add(id);
                // A copy line names an album when no pressing was chosen, which shows as an
                // id the release mirror does not hold.
                case COPY_ADDED, WISH_FULFILLED -> {
                    if (!releases.containsKey(id)) {
                        unmirroredCopies.add(id);
                    }
                }
                case FRIENDSHIP_ACCEPTED -> { }
            }
        }
        if (!unmirroredCopies.isEmpty()) {
            // Only where that id really is an album. A pressing the mirror has not cached
            // would otherwise be read as an album id, and a MusicBrainz release mbid turned
            // into a release-group address that does not exist.
            Set<String> albums = new HashSet<>();
            releaseGroupRepository.findAllByExternalIdIn(unmirroredCopies)
                    .forEach(group -> albums.add(group.getExternalId()));
            unmirroredCopies.stream().filter(albums::contains).forEach(ids::add);
        }
        return ids.isEmpty() ? Map.of() : metadataService.mirroredAlbumCovers(ids);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private Map<UUID, UserEntity> actorsOf(List<ActivityEventEntity> events) {
        Set<UUID> ids = new HashSet<>();
        for (ActivityEventEntity event : events) {
            ids.add(event.getActorId());
            // For this one type the subject is a person rather than a record, and the
            // side of the line that reads "You accepted ..." names them.
            if (event.getType() == ActivityType.FRIENDSHIP_ACCEPTED && event.getSubjectId() != null) {
                ids.add(event.getSubjectId());
            }
        }
        Map<UUID, UserEntity> actors = new HashMap<>();
        if (ids.isEmpty()) {
            return actors;
        }
        for (UserEntity user : userRepository.findAllByIdIn(ids)) {
            actors.put(user.getId(), user);
        }
        return actors;
    }

    private Map<String, ReleaseEntity> releasesOf(List<ActivityEventEntity> events) {
        Set<String> ids = new HashSet<>();
        for (ActivityEventEntity event : events) {
            if (event.getReleaseId() != null && !event.getReleaseId().startsWith("local:")) {
                ids.add(event.getReleaseId());
            }
        }
        Map<String, ReleaseEntity> releases = new HashMap<>();
        if (ids.isEmpty()) {
            return releases;
        }
        for (ReleaseEntity release : releaseRepository.findAllByExternalIdIn(ids)) {
            releases.put(release.getExternalId(), release);
        }
        return releases;
    }
}

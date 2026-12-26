package com.rekordo.services.metadata;

import com.rekordo.client.discogs.DiscogsResponses;
import com.rekordo.model.core.TrackDto;
import com.rekordo.model.core.TrackMediumDto;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Discogs' flat tracklist, grouped into the discs it describes.
 *
 * <p>Discogs has no discs, only positions: "C1" is the second LP because sides come in pairs,
 * and "2-5" is the fifth track of disc two. The side letter is kept, being what a vinyl owner
 * looks for; a disc prefix is dropped, because the disc's own header already says it.
 */
final class DiscogsTracklist {

    /** "2-5", "CD1-12", "LP2-A3". A single letter before the dash is a side, not a disc. */
    private static final Pattern DISC_PREFIX = Pattern.compile("(\\d+|[A-Za-z]{2,}\\s?\\d*)-(.+)");

    /** "10-65" straight after track 9: one line for a run of silent tracks, not disc ten. */
    private static final Pattern RANGE = Pattern.compile("(\\d{1,3})-(\\d{1,3})");

    /** "A", "A1", "b2", "C1a". */
    private static final Pattern SIDE = Pattern.compile("([A-Za-z])(?![A-Za-z]).*");

    /** "CD5" and "DVD2": the extra disc of a set, numbered with no dash. */
    private static final Pattern NAMED_DISC = Pattern.compile("([A-Za-z]{2,})\\s?\\d+");

    private static final Pattern DURATION = Pattern.compile("(?:(\\d{1,2}):)?(\\d{1,3}):(\\d{2})");

    private DiscogsTracklist() {}

    static List<TrackMediumDto> toMedia(
            List<DiscogsResponses.Track> tracklist, List<DiscogsResponses.ReleaseFormat> formats) {
        if (tracklist == null) {
            return List.of();
        }
        Map<String, List<TrackDto>> byDisc = new LinkedHashMap<>();
        String disc = "";
        String previous = "";
        for (DiscogsResponses.Track track : flattened(tracklist)) {
            String position = track.position() == null ? "" : track.position().trim();
            // A line with no position belongs with the one above it.
            boolean range = continuesAsRange(previous, position);
            if (!range && (!position.isEmpty() || byDisc.isEmpty())) {
                disc = discOf(position);
            }
            previous = position;
            List<TrackDto> rows = byDisc.computeIfAbsent(disc, key -> new ArrayList<>());
            Matcher prefixed = DISC_PREFIX.matcher(position);
            String number = !range && prefixed.matches() ? prefixed.group(2) : position;
            rows.add(new TrackDto(
                    number.isEmpty() ? String.valueOf(rows.size() + 1) : number,
                    track.title().trim(),
                    lengthOf(track.duration()),
                    creditOf(track.artists())));
        }

        List<String> names = formatNames(formats, byDisc.size());
        List<TrackMediumDto> media = new ArrayList<>();
        byDisc.values().forEach(rows -> media.add(new TrackMediumDto(
                media.size() + 1, names.isEmpty() ? null : names.get(media.size()), null, List.copyOf(rows))));
        return List.copyOf(media);
    }

    /**
     * The lines that are tracks.
     *
     * <p>A work whose movements have positions of their own is listed as its movements, each
     * carrying the work's name; one whose parts share a single position is one track.
     */
    private static List<DiscogsResponses.Track> flattened(List<DiscogsResponses.Track> tracklist) {
        List<DiscogsResponses.Track> tracks = new ArrayList<>();
        for (DiscogsResponses.Track line : tracklist) {
            if (line == null || "heading".equals(line.type())) {
                continue;
            }
            List<DiscogsResponses.Track> parts = line.subTracks() == null
                    ? List.of()
                    : line.subTracks().stream()
                            .filter(part -> part != null && !isBlank(part.position()) && !isBlank(part.title()))
                            .toList();
            if (parts.isEmpty() || !isBlank(line.position())) {
                if (!isBlank(line.title())) {
                    tracks.add(line);
                }
                continue;
            }
            for (DiscogsResponses.Track part : parts) {
                tracks.add(new DiscogsResponses.Track(
                        part.position(),
                        part.type(),
                        isBlank(line.title()) ? part.title() : line.title().trim() + ": " + part.title().trim(),
                        part.duration(),
                        part.artists() == null || part.artists().isEmpty() ? line.artists() : part.artists(),
                        null));
            }
        }
        return tracks;
    }

    /** Only a number that follows on from an undashed one: on a real set every track has a dash. */
    private static boolean continuesAsRange(String previous, String position) {
        Matcher range = RANGE.matcher(position);
        if (!range.matches() || !previous.matches("\\d{1,3}")) {
            return false;
        }
        int from = Integer.parseInt(range.group(1));
        return from == Integer.parseInt(previous) + 1 && Integer.parseInt(range.group(2)) > from;
    }

    private static String discOf(String position) {
        Matcher prefixed = DISC_PREFIX.matcher(position);
        if (prefixed.matches()) {
            return "disc " + prefixed.group(1).toUpperCase();
        }
        Matcher side = SIDE.matcher(position);
        if (side.matches()) {
            return "sides " + (Character.toUpperCase(side.group(1).charAt(0)) - 'A') / 2;
        }
        Matcher named = NAMED_DISC.matcher(position);
        return named.matches() ? "disc " + named.group(1).toUpperCase() : "";
    }

    /** One name per disc, or none at all when the formats do not add up to the discs. */
    private static List<String> formatNames(List<DiscogsResponses.ReleaseFormat> formats, int discs) {
        if (formats == null) {
            return List.of();
        }
        List<String> names = new ArrayList<>();
        for (DiscogsResponses.ReleaseFormat format : formats) {
            // "All Media" describes the set and "Box Set" its box; neither holds a track.
            if (format == null || isBlank(format.name())
                    || "All Media".equals(format.name()) || "Box Set".equals(format.name())) {
                continue;
            }
            int quantity = format.qty() != null && format.qty().matches("\\d{1,2}")
                    ? Integer.parseInt(format.qty()) : 1;
            for (int index = 0; index < quantity; index++) {
                names.add(format.name());
            }
        }
        return names.size() == discs ? names : List.of();
    }

    private static Integer lengthOf(String duration) {
        Matcher parts = DURATION.matcher(duration == null ? "" : duration.trim());
        if (!parts.matches()) {
            return null;
        }
        int hours = parts.group(1) == null ? 0 : Integer.parseInt(parts.group(1));
        return ((hours * 60 + Integer.parseInt(parts.group(2))) * 60 + Integer.parseInt(parts.group(3))) * 1000;
    }

    private static String creditOf(List<DiscogsResponses.ArtistCredit> artists) {
        if (artists == null) {
            return null;
        }
        String credit = artists.stream()
                .map(DiscogsResponses.ArtistCredit::name)
                .filter(name -> !isBlank(name))
                .map(DiscogsMapper::withoutDiscogsBookkeeping)
                .collect(Collectors.joining(", "));
        return credit.isEmpty() ? null : credit;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}

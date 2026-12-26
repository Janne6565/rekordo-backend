package com.rekordo.services.metadata;

import com.rekordo.client.discogs.DiscogsResponses.ArtistCredit;
import com.rekordo.client.discogs.DiscogsResponses.ReleaseFormat;
import com.rekordo.client.discogs.DiscogsResponses.Track;
import com.rekordo.model.core.TrackDto;
import com.rekordo.model.core.TrackMediumDto;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Discogs lists positions and never discs, so the discs are what has to be read out of them. */
class DiscogsTracklistTest {

    private static Track at(String position) {
        return new Track(position, "track", "Title " + position, "", null, null);
    }

    private static List<List<String>> numbers(List<TrackMediumDto> media) {
        return media.stream().map(m -> m.tracks().stream().map(TrackDto::number).toList()).toList();
    }

    @Test
    void sidesComeInPairsAndKeepTheirLetters() {
        List<TrackMediumDto> media = DiscogsTracklist.toMedia(
                List.of(at("A1"), at("B1"), at("C"), at("D1")),
                List.of(new ReleaseFormat("Vinyl", "2", null), new ReleaseFormat("All Media", "1", null)));

        assertThat(numbers(media)).containsExactly(List.of("A1", "B1"), List.of("C", "D1"));
        assertThat(media).extracting(TrackMediumDto::format).containsExactly("Vinyl", "Vinyl");
    }

    @Test
    void aDiscPrefixBecomesTheDisc() {
        assertThat(numbers(DiscogsTracklist.toMedia(List.of(at("1-1"), at("1-2"), at("2-1")), null)))
                .containsExactly(List.of("1", "2"), List.of("1"));
        assertThat(numbers(DiscogsTracklist.toMedia(List.of(at("CD1-1"), at("CD2-1")), null)))
                .containsExactly(List.of("1"), List.of("1"));
    }

    /** HIM's "Greatest Lovesongs Vol. 666": silence up to the hidden track 66. */
    @Test
    void aRunOfSilentTracksIsNotADisc() {
        assertThat(numbers(DiscogsTracklist.toMedia(List.of(at("8"), at("9"), at("10-65"), at("66")), null)))
                .containsExactly(List.of("8", "9", "10-65", "66"));
    }

    @Test
    void aRecordWithABonusCdIsTwoDiscs() {
        assertThat(numbers(DiscogsTracklist.toMedia(List.of(at("A1"), at("B1"), at("1"), at("2")), null)))
                .containsExactly(List.of("A1", "B1"), List.of("1", "2"));
    }

    @Test
    void headingsAreSkippedAndBlankPositionsCounted() {
        assertThat(numbers(DiscogsTracklist.toMedia(
                List.of(new Track("", "heading", "Side One", "", null, null), at(""), at("")), null)))
                .containsExactly(List.of("1", "2"));
    }

    @Test
    void aWorkIsListedAsItsMovements() {
        List<TrackMediumDto> media = DiscogsTracklist.toMedia(List.of(new Track("", "index", "Suite", "", null,
                List.of(new Track("1", "track", "Allegro", "1:02:03", null, null)))), null);

        assertThat(media.getFirst().tracks()).containsExactly(new TrackDto("1", "Suite: Allegro", 3_723_000, null));
    }

    @Test
    void readsLengthsAndCreditsWithoutDiscogsBookkeeping() {
        List<TrackMediumDto> media = DiscogsTracklist.toMedia(List.of(
                new Track("1", "track", "One", "5:45", List.of(new ArtistCredit("Berlioz (2)")), null),
                new Track("2", "track", "Two", "n/a", null, null)), null);

        assertThat(media.getFirst().tracks()).containsExactly(
                new TrackDto("1", "One", 345_000, "Berlioz"), new TrackDto("2", "Two", null, null));
    }
}

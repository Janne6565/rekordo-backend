package com.rekordo.services.metadata;

import com.rekordo.client.CoverArtClient;
import com.rekordo.client.applemusic.AppleMusicClient;
import com.rekordo.client.applemusic.AppleMusicResponses;
import com.rekordo.client.discogs.DiscogsClient;
import com.rekordo.client.musicbrainz.MusicBrainzClient;
import com.rekordo.client.musicbrainz.MusicBrainzResponses;
import com.rekordo.model.core.AlbumDto;
import com.rekordo.model.core.ArtistDto;
import com.rekordo.model.exception.UpstreamUnavailableException;
import com.rekordo.repository.ArtistImageRepository;
import com.rekordo.repository.ReleaseGroupRepository;
import com.rekordo.repository.ReleaseRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Artists come from Apple Music, and MusicBrainz having a bad day is no longer anybody's problem. */
@ExtendWith(MockitoExtension.class)
class ArtistSearchTest {

    private static final String MBID = "bca46a0c-25c9-42ca-98c2-e64c8a5e337e";

    @Mock private MusicBrainzClient musicBrainzClient;
    @Mock private DiscogsClient discogsClient;
    @Mock private AppleMusicClient appleMusicClient;
    @Mock private CoverArtClient coverArtClient;
    @Mock private ReleaseRepository releaseRepository;
    @Mock private ReleaseGroupRepository releaseGroupRepository;
    @Mock private ArtistImageRepository artistImageRepository;

    @InjectMocks private MetadataService service;

    @Test
    void answersFromAppleWithoutAskingMusicBrainz() {
        when(appleMusicClient.searchArtists("fred", 5)).thenReturn(List.of(artist("7", "Fred again.."), artist("8", "Fred")));

        List<ArtistDto> found = service.searchArtists("fred", 5);

        assertThat(found).extracting(ArtistDto::mbid).containsExactly("applemusic:7", "applemusic:8");
        assertThat(found.getFirst().disambiguation()).isEqualTo("Electronic");
        assertThat(found.get(0).score()).isGreaterThan(found.get(1).score());
        verifyNoInteractions(musicBrainzClient);
    }

    @Test
    void asksMusicBrainzWhenAppleIsUnreachable() {
        when(appleMusicClient.searchArtists("fred", 5)).thenThrow(new UpstreamUnavailableException("Apple Music", null));
        when(musicBrainzClient.searchArtists("fred", 5)).thenReturn(List.of(
                new MusicBrainzResponses.Artist(MBID, "Fred again..", null, null, null, 100, null)));

        assertThat(service.searchArtists("fred", 5)).extracting(ArtistDto::mbid).containsExactly(MBID);
    }

    @Test
    void cutsOneDiscographyIntoTypesNewestFirst() {
        when(appleMusicClient.albumsOfArtist("7")).thenReturn(List.of(
                album("1", "Actual Life", "2021-04-16"), album("2", "ten days", "2024-09-06"),
                // The clean version of the same record.
                album("3", "ten days", "2024-09-06"),
                album("4", "Turn On The Lights - Single", "2022"), album("5", "USB - EP", null)));

        assertThat(service.albumsOfArtist("applemusic:7", "Album", 25).albums())
                .extracting(AlbumDto::albumId).containsExactly("applemusic:2", "applemusic:1");
        assertThat(service.albumsOfArtist("applemusic:7", "EP", 25).albums())
                .singleElement().extracting(AlbumDto::primaryType).isEqualTo("EP");
        assertThat(service.albumsOfArtist("applemusic:7", "Broadcast", 25).total()).isZero();
        // Nothing is cut off: the oldest records would be the ones to go.
        assertThat(service.albumsOfArtist("applemusic:7", null, 1)).satisfies(page -> {
            assertThat(page.albums()).hasSize(4);
            assertThat(page.total()).isEqualTo(4);
        });
        verifyNoInteractions(musicBrainzClient);
    }

    @Test
    void takesAnApplePortraitFromAppleAndKeepsNothing() {
        when(appleMusicClient.artist("7")).thenReturn(Optional.of(artist("7", "Fred again..")));
        when(appleMusicClient.artist("8")).thenThrow(new UpstreamUnavailableException("Apple Music", null));

        assertThat(service.artistImage("applemusic:7").imageUrl()).isEqualTo("https://mz/300x300bb.jpg");
        assertThat(service.artistImage("applemusic:8").imageUrl()).isNull();
        verifyNoInteractions(artistImageRepository);
    }

    private static AppleMusicResponses.Artist artist(String id, String name) {
        return new AppleMusicResponses.Artist(id, new AppleMusicResponses.ArtistAttributes(
                name, List.of("Electronic", "Dance"),
                new AppleMusicResponses.Artwork("https://mz/{w}x{h}bb.jpg", 1000, 1000, null, null)));
    }

    private static AppleMusicResponses.Album album(String id, String name, String date) {
        return new AppleMusicResponses.Album(id, new AppleMusicResponses.Attributes(
                name, "Fred again..", null, date, null, null, 8, null));
    }
}

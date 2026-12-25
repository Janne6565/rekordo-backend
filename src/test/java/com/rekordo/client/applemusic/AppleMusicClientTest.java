package com.rekordo.client.applemusic;

import com.rekordo.configuration.AppleMusicProperties;
import com.rekordo.model.exception.UpstreamUnavailableException;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * The search Apple answers, and the four shapes of answer that are not a list of albums.
 *
 * <p>What is worth pinning here is not the happy path. It is that a no-match arrives as a
 * missing key rather than an empty array, that half the album attributes are optional and
 * routinely absent, and that the artwork URL is a template which must survive untouched.
 * Each of those reads as a working response right up to the point something dereferences
 * it.
 */
class AppleMusicClientTest {

    private static final String BASE = "https://apple.example.test";

    private MockRestServiceServer server;

    private AppleMusicClient client(String privateKey) {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE);
        server = MockRestServiceServer.bindTo(builder).build();
        return new AppleMusicClient(
                builder.build(),
                new AppleMusicProperties(BASE, "TEAM", "KEY", privateKey, "de"));
    }

    private AppleMusicClient client() {
        return client("a-key");
    }

    @Test
    void readsTheAlbumsOutOfASearchResponse() {
        AppleMusicClient client = client();
        server.expect(requestTo(Matchers.startsWith(BASE + "/v1/catalog/de/search")))
                // Encoded, not raw: the matcher reads the query string as sent, and a bare
                // space there would be a malformed request rather than a search.
                .andExpect(queryParam("term", "bitches%20brew"))
                .andExpect(queryParam("types", "albums"))
                .andRespond(withSuccess(oneAlbum(), MediaType.APPLICATION_JSON));

        List<AppleMusicResponses.Album> albums = client.searchAlbums("bitches brew", 25);

        assertThat(albums).hasSize(1);
        assertThat(albums.getFirst().id()).isEqualTo("1440857781");
        assertThat(albums.getFirst().attributes().name()).isEqualTo("Bitches Brew");
        assertThat(albums.getFirst().attributes().artistName()).isEqualTo("Miles Davis");
    }

    @Test
    void keepsTheArtworkTemplateExactlyAsAppleSentIt() {
        // The {w}x{h} placeholders are the whole value of the field: a caller asks for the
        // size it needs. Substituting or escaping them here would hand every surface the
        // same fixed image and quietly undo the reason this source was chosen.
        AppleMusicClient client = client();
        server.expect(requestTo(Matchers.startsWith(BASE)))
                .andRespond(withSuccess(oneAlbum(), MediaType.APPLICATION_JSON));

        assertThat(client.searchAlbums("x", 25).getFirst().attributes().artwork().url())
                .isEqualTo("https://is1-ssl.mzstatic.com/image/thumb/x/{w}x{h}bb.jpg");
    }

    @Test
    void treatsAMissingAlbumsKeyAsNoMatches() {
        // Apple omits the key entirely rather than sending an empty array, so this is what
        // a search for nonsense actually looks like coming back.
        AppleMusicClient client = client();
        server.expect(requestTo(Matchers.startsWith(BASE)))
                .andRespond(withSuccess("{\"results\":{}}", MediaType.APPLICATION_JSON));

        assertThat(client.searchAlbums("qwertyuiop", 25)).isEmpty();
    }

    @Test
    void readsEveryPageOfAnArtistsAlbums() {
        AppleMusicClient client = client();
        String albums = BASE + "/v1/catalog/de/artists/7/albums?limit=100&offset=";
        server.expect(requestTo(albums + "0")).andRespond(withSuccess(
                "{\"data\":[{\"id\":\"1\",\"attributes\":{\"name\":\"A\"}}],\"next\":\"/more\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(albums + "100")).andRespond(withSuccess(
                "{\"data\":[{\"id\":\"2\",\"attributes\":{\"name\":\"B\"}}]}", MediaType.APPLICATION_JSON));

        assertThat(client.albumsOfArtist("7")).extracting(AppleMusicResponses.Album::id).containsExactly("1", "2");
        server.verify();
    }

    @Test
    void searchesArtistsAndTreatsAMissingKeyAsNoMatches() {
        AppleMusicClient client = client();
        server.expect(requestTo(Matchers.startsWith(BASE + "/v1/catalog/de/search")))
                .andExpect(queryParam("types", "artists"))
                .andRespond(withSuccess("{\"results\":{}}", MediaType.APPLICATION_JSON));

        assertThat(client.searchArtists("qwertyuiop", 8)).isEmpty();
    }

    @Test
    void readsAnAlbumThatHasNoReleaseDate() {
        // releaseDate, recordLabel and upc are all optional in Apple's schema. An album
        // missing them is ordinary, not broken, and must not take the search down with it.
        AppleMusicClient client = client();
        server.expect(requestTo(Matchers.startsWith(BASE)))
                .andRespond(withSuccess("""
                    {"results":{"albums":{"data":[{"id":"1","attributes":{
                      "name":"Untitled","artistName":"Unknown","trackCount":1,
                      "artwork":{"url":"https://x/{w}x{h}bb.jpg","width":1,"height":1},
                      "url":"https://music.apple.com/de/album/1"}}]}}}
                    """, MediaType.APPLICATION_JSON));

        var attributes = client.searchAlbums("x", 25).getFirst().attributes();

        assertThat(attributes.name()).isEqualTo("Untitled");
        assertThat(attributes.releaseDate()).isNull();
        assertThat(attributes.recordLabel()).isNull();
        assertThat(attributes.upc()).isNull();
    }

    @Test
    void neverAsksAppleForMoreThanAPageItWillServe() {
        // Our own endpoint allows up to 50. Apple answers 400 to that, which would turn a
        // generous limit into a failed search rather than a shorter one.
        AppleMusicClient client = client();
        server.expect(requestTo(Matchers.startsWith(BASE)))
                .andExpect(queryParam("limit", "25"))
                .andRespond(withSuccess(oneAlbum(), MediaType.APPLICATION_JSON));

        client.searchAlbums("x", 50);

        server.verify();
    }

    @Test
    void reportsAnUnreachableAppleAsAnUpstreamFailure() {
        AppleMusicClient client = client();
        server.expect(requestTo(Matchers.startsWith(BASE))).andRespond(withServerError());

        assertThatThrownBy(() -> client.searchAlbums("x", 25))
                .isInstanceOf(UpstreamUnavailableException.class)
                .hasMessageContaining("Apple Music");
    }

    @Test
    void doesNotCallAppleAtAllWithoutASigningKey() {
        // Local development, and every deployment before the secret lands. A request would
        // be refused anyway; not making it is what lets the caller fall back to Discogs.
        AppleMusicClient client = client("");

        assertThat(client.searchAlbums("x", 25)).isEmpty();

        server.verify();
    }

    @Test
    void readsOneAlbumById() {
        // A different envelope from search: Apple answers `data`, not `results.albums.data`.
        AppleMusicClient client = client();
        server.expect(requestTo(Matchers.startsWith(BASE + "/v1/catalog/de/albums/1440783617")))
                .andRespond(withSuccess("""
                    {"data":[{"id":"1440783617","attributes":{
                      "name":"Nevermind","artistName":"Nirvana","trackCount":13,
                      "artwork":{"url":"https://mz/{w}x{h}bb.jpg","width":1,"height":1},
                      "url":"https://music.apple.com/de/album/1440783617"}}]}
                    """, MediaType.APPLICATION_JSON));

        var album = client.album("1440783617");

        assertThat(album).isPresent();
        assertThat(album.get().attributes().artistName()).isEqualTo("Nirvana");
        assertThat(album.get().attributes().name()).isEqualTo("Nevermind");
    }

    @Test
    void hasNoAlbumForAnIdAppleDoesNotKnow() {
        // An answer about the album, not a failure of the request: the caller falls back to
        // offering no pressings rather than showing the record as broken.
        AppleMusicClient client = client();
        server.expect(requestTo(Matchers.startsWith(BASE)))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThat(client.album("nope")).isEmpty();
    }

    @Test
    void asksAppleForNothingWithoutAKeyWhenFetchingOneAlbum() {
        AppleMusicClient client = client("");

        assertThat(client.album("1440783617")).isEmpty();

        server.verify();
    }

    @Test
    void readsAnAlbumsTracksOutOfTheSameLookup() {
        // Apple includes the tracks relationship on an album by default; a disc number and a
        // music video on a deluxe edition are both things a real response carries.
        AppleMusicClient client = client();
        server.expect(requestTo(Matchers.startsWith(BASE + "/v1/catalog/de/albums/1440783617")))
                .andRespond(withSuccess("""
                    {"data":[{"id":"1440783617","type":"albums","attributes":{
                      "name":"Nevermind","artistName":"Nirvana","trackCount":2,
                      "url":"https://music.apple.com/de/album/1440783617"},
                     "relationships":{"tracks":{"href":"/v1/catalog/de/albums/1440783617/tracks","data":[
                       {"id":"1","type":"songs","attributes":{"name":"Smells Like Teen Spirit",
                         "trackNumber":1,"discNumber":1,"durationInMillis":301920,"artistName":"Nirvana"}},
                       {"id":"2","type":"music-videos","attributes":{"name":"In Bloom",
                         "trackNumber":1,"discNumber":2,"durationInMillis":255000,"artistName":"Nirvana"}}]}}}]}
                    """, MediaType.APPLICATION_JSON));

        var album = client.albumWithTracks("1440783617");

        assertThat(album).isPresent();
        var tracks = album.get().relationships().tracks().data();
        assertThat(tracks).hasSize(2);
        assertThat(tracks.get(0).attributes().name()).isEqualTo("Smells Like Teen Spirit");
        assertThat(tracks.get(0).attributes().durationInMillis()).isEqualTo(301920);
        assertThat(tracks.get(1).attributes().discNumber()).isEqualTo(2);
    }

    @Test
    void hasNoTracksForAnAlbumAppleDoesNotKnow() {
        AppleMusicClient client = client();
        server.expect(requestTo(Matchers.startsWith(BASE)))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThat(client.albumWithTracks("nope")).isEmpty();
    }

    private static String oneAlbum() {
        return """
            {"results":{"albums":{"href":"/v1/catalog/de/search","data":[
              {"id":"1440857781","type":"albums",
               "attributes":{"name":"Bitches Brew","artistName":"Miles Davis",
                 "artwork":{"width":1400,"height":1400,
                   "url":"https://is1-ssl.mzstatic.com/image/thumb/x/{w}x{h}bb.jpg",
                   "bgColor":"1d1b19","textColor1":"f5f1e8","textColor2":"d9d2c4"},
                 "genreNames":["Jazz"],"releaseDate":"1970-03-30",
                 "recordLabel":"Columbia","upc":"886443689510","trackCount":8,
                 "isSingle":false,"isCompilation":false,
                 "url":"https://music.apple.com/de/album/bitches-brew/1440857781"}}]}}}
            """;
    }
}

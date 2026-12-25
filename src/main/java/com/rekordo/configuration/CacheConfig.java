package com.rekordo.configuration;

import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * In-memory caches for the metadata proxy.
 *
 * <p>Every entry here stands in front of a catalogue that paces us: MusicBrainz allows one
 * request a second and Discogs sixty a minute, and {@code UpstreamPacer} enforces that by
 * blocking the request thread. So a cache miss is not merely slower than a hit, it is time
 * during which nobody else's search can proceed either. Measured cold against production:
 * a discography took 2.7 to 4.6 seconds and a barcode 7.9 in the worst case.
 *
 * <p>Sized and expired per catalogue rather than from one shared pool, because the four
 * questions have very different shapes -- see each constant.
 */
@Configuration
public class CacheConfig {

    /** Search queries are long-tail, so cache many for a short while. */
    public static final String METADATA_SEARCH = "metadataSearch";

    /** One artist's records, per type tab. Changes when they release something, so: a day. */
    public static final String ARTIST_DISCOGRAPHY = "artistDiscography";

    /**
     * The pressings of one album.
     *
     * <p>Small and slow-moving: pressings are added to Discogs long after a record is out,
     * and a day-old list of them is not wrong in any way a collector would notice.
     */
    public static final String ALBUM_PRESSINGS = "albumPressings";

    /**
     * Artist name to artists.
     *
     * <p>The one MusicBrainz question left uncached when the other three were done, and the
     * one asked most often: the add screen fires it beside every release search. Measured
     * against production before this existed, six searches in a row cost 0.13s and then
     * 0.86 to 1.15 seconds each -- the pacer, not the upstream -- and asking the same one
     * again paid it a second time.
     */
    public static final String ARTIST_SEARCH = "artistSearch";

    /**
     * Barcode to record.
     *
     * <p>The most stable question of the four -- the digits on a sleeve identify the same
     * pressing forever -- and the one a scanning session asks repeatedly.
     */
    public static final String BARCODE_LOOKUP = "barcodeLookup";

    /**
     * Query to albums, for the album-first search.
     *
     * <p>Separate from {@link #METADATA_SEARCH} because it answers a different question --
     * records rather than pressings -- and because nothing behind it is written down. The
     * pressing search mirrors what it finds; this one holds the only copy of an answer
     * between requests, so an entry is worth more here than there.
     */
    public static final String ALBUM_SEARCH = "albumSearch";

    /**
     * An Apple album's tracklist.
     *
     * <p>Apple is not paced, but nothing about an Apple album is mirrored either, so this is
     * the only thing standing between a tracklist sheet and a round trip on every open. A
     * released album's tracks do not change; a week is only there to bound the memory.
     */
    public static final String APPLE_ALBUM_TRACKS = "appleAlbumTracks";

    /** One Apple artist, for the portrait beside each search result. */
    public static final String APPLE_ARTIST = "appleArtist";

    /** Everything Apple lists by one artist, which every type tab is cut from. */
    public static final String APPLE_ARTIST_ALBUMS = "appleArtistAlbums";

    @Bean
    public CacheManager cacheManager() {
        CaffeineCacheManager manager = new CaffeineCacheManager();
        manager.setCaffeine(Caffeine.newBuilder()
                .maximumSize(2_000)
                .expireAfterWrite(Duration.ofHours(6))
                .recordStats());
        manager.registerCustomCache(METADATA_SEARCH, spec(2_000, Duration.ofHours(6)));
        manager.registerCustomCache(ARTIST_DISCOGRAPHY, spec(2_000, Duration.ofHours(24)));
        manager.registerCustomCache(ALBUM_PRESSINGS, spec(5_000, Duration.ofHours(24)));
        manager.registerCustomCache(BARCODE_LOOKUP, spec(10_000, Duration.ofHours(24)));
        manager.registerCustomCache(ARTIST_SEARCH, spec(2_000, Duration.ofHours(6)));
        manager.registerCustomCache(ALBUM_SEARCH, spec(2_000, Duration.ofHours(6)));
        manager.registerCustomCache(APPLE_ALBUM_TRACKS, spec(2_000, Duration.ofDays(7)));
        manager.registerCustomCache(APPLE_ARTIST, spec(5_000, Duration.ofDays(7)));
        manager.registerCustomCache(APPLE_ARTIST_ALBUMS, spec(500, Duration.ofHours(24)));
        return manager;
    }

    private static com.github.benmanes.caffeine.cache.Cache<Object, Object> spec(
            int maximumSize, Duration ttl) {
        // recordStats because Micrometer reads it: without it only cache.size is exported,
        // and the hit ratio is the number that says whether a cache is earning its entry --
        // the pacer measurements that justified artistSearch were taken blind for want of it.
        // Caffeine keeps the counters in padded longs, so the cost is memory, not latency.
        return Caffeine.newBuilder()
                .maximumSize(maximumSize)
                .expireAfterWrite(ttl)
                .recordStats()
                .build();
    }
}

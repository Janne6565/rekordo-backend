package com.rekordo.services.admin;

import com.rekordo.model.core.admin.AdminOverviewDto;
import com.rekordo.model.core.admin.AdminUserSort;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/**
 * The user list's numbers, counted and ordered by the database.
 *
 * <p>Plain SQL because the list can be ordered by any of the counts, which JPQL cannot do
 * without loading everybody first.
 */
@Repository
@RequiredArgsConstructor
public class AdminUserQuery {

    private static final String COUNTED = """
            SELECT u.id,
                   LOWER(COALESCE(u.display_name, u.handle, u.email)) AS name,
                   u.created_at AS joined,
                   COALESCE(c.n, 0) AS copies,
                   COALESCE(w.n, 0) AS wishes,
                   (SELECT COUNT(*) FROM friendships f
                     WHERE f.status = 'ACCEPTED' AND (f.requester_id = u.id OR f.addressee_id = u.id)) AS friends,
                   COALESCE(p.n, 0) AS photos,
                   COALESCE(p.bytes, 0)
                     + CASE WHEN u.avatar_key IS NULL THEN 0 ELSE COALESCE(u.avatar_bytes, 0) END AS storage,
                   GREATEST(c.newest, w.newest) AS last_added
            FROM users u
            LEFT JOIN (SELECT user_id, COUNT(*) AS n, MAX(created_at) AS newest
                         FROM copies WHERE deleted_at IS NULL GROUP BY user_id) c ON c.user_id = u.id
            LEFT JOIN (SELECT user_id, COUNT(*) AS n, MAX(created_at) AS newest
                         FROM wishlist_items WHERE deleted_at IS NULL GROUP BY user_id) w ON w.user_id = u.id
            LEFT JOIN (SELECT user_id, COUNT(*) AS n, SUM(byte_size) AS bytes
                         FROM photos WHERE deleted_at IS NULL AND storage_key IS NOT NULL GROUP BY user_id) p
                   ON p.user_id = u.id
            """;

    private static final String MATCHES = """
            WHERE :pattern = ''
               OR u.email ILIKE :pattern ESCAPE '\\'
               OR u.handle ILIKE :pattern ESCAPE '\\'
               OR u.display_name ILIKE :pattern ESCAPE '\\'
            """;

    private final JdbcClient jdbcClient;

    public List<Counts> page(String search, AdminUserSort sort, boolean descending, int page, int size) {
        // The column comes from the enum and never from the request, so this is not a string
        // anybody else gets to write.
        String order = " ORDER BY " + column(sort) + (descending ? " DESC" : " ASC") + " NULLS LAST, id";
        return jdbcClient
                .sql("SELECT * FROM (" + COUNTED + MATCHES + ") counted" + order + " LIMIT :size OFFSET :offset")
                .param("pattern", pattern(search))
                .param("size", size)
                .param("offset", (long) page * size)
                .query(AdminUserQuery::read)
                .list();
    }

    public long count(String search) {
        return jdbcClient
                .sql("SELECT COUNT(*) FROM users u " + MATCHES)
                .param("pattern", pattern(search))
                .query(Long.class)
                .single();
    }

    public Counts one(UUID userId) {
        return jdbcClient
                .sql(COUNTED + " WHERE u.id = :id")
                .param("id", userId)
                .query(AdminUserQuery::read)
                .single();
    }

    public AdminOverviewDto totals(long quotaPerUser) {
        return jdbcClient
                .sql("""
                        SELECT (SELECT COUNT(*) FROM users) AS users,
                               (SELECT COUNT(*) FROM users WHERE handle IS NOT NULL) AS with_handle,
                               (SELECT COUNT(*) FROM users WHERE avatar_key IS NOT NULL) AS with_avatar,
                               COUNT(DISTINCT user_id) AS with_photos,
                               (SELECT COUNT(*) FROM copies WHERE deleted_at IS NULL) AS copies,
                               (SELECT COALESCE(MAX(n), 0) FROM (SELECT COUNT(*) AS n FROM copies
                                 WHERE deleted_at IS NULL GROUP BY user_id) c) AS most_copies,
                               (SELECT COUNT(*) FROM wishlist_items WHERE deleted_at IS NULL) AS wishes,
                               (SELECT COALESCE(MAX(n), 0) FROM (SELECT COUNT(*) AS n FROM wishlist_items
                                 WHERE deleted_at IS NULL GROUP BY user_id) w) AS most_wishes,
                               COUNT(*) AS photos,
                               COALESCE(SUM(byte_size), 0)
                                 + (SELECT COALESCE(SUM(avatar_bytes), 0) FROM users WHERE avatar_key IS NOT NULL)
                                 AS storage
                        FROM photos WHERE deleted_at IS NULL AND storage_key IS NOT NULL
                        """)
                .query((row, index) -> new AdminOverviewDto(
                        row.getLong("users"),
                        row.getLong("with_handle"),
                        row.getLong("with_avatar"),
                        row.getLong("with_photos"),
                        row.getLong("copies"),
                        row.getLong("most_copies"),
                        row.getLong("wishes"),
                        row.getLong("most_wishes"),
                        row.getLong("photos"),
                        row.getLong("storage"),
                        row.getLong("users") * quotaPerUser))
                .single();
    }

    private static Counts read(java.sql.ResultSet row, int index) throws java.sql.SQLException {
        return new Counts(
                row.getObject("id", UUID.class),
                row.getLong("copies"),
                row.getLong("wishes"),
                row.getLong("friends"),
                row.getLong("photos"),
                row.getLong("storage"),
                row.getObject("last_added", Long.class));
    }

    private static String column(AdminUserSort sort) {
        return switch (sort) {
            case JOINED -> "joined";
            case NAME -> "name";
            case COPIES -> "copies";
            case WISHES -> "wishes";
            case FRIENDS -> "friends";
            case STORAGE -> "storage";
            case LAST_ADDED -> "last_added";
        };
    }

    /** Empty for no search. The input is a literal, so LIKE's own wildcards are escaped. */
    static String pattern(String search) {
        String trimmed = search == null ? "" : search.trim();
        if (trimmed.startsWith("@")) {
            trimmed = trimmed.substring(1);
        }
        return trimmed.isEmpty()
                ? ""
                : "%" + trimmed.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
    }

    public record Counts(
            UUID id, long copies, long wishes, long friends, long photos, long storageBytes, Long lastAddedAt) {}
}

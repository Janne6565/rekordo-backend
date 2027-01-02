package com.rekordo.services.admin;

import com.rekordo.model.core.admin.AdminOverviewDto;
import com.rekordo.model.core.admin.AdminStatisticsDto;
import com.rekordo.model.core.admin.AdminUserGroup;
import com.rekordo.model.core.admin.AdminUserSort;
import com.rekordo.model.core.admin.AdminWeekDto;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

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
                   COALESCE(c.before_signup, 0) AS before_signup,
                   c.oldest AS first_copy,
                   u.signup_method AS method,
                   u.signup_platform AS platform,
                   u.email_verified_at IS NOT NULL AS verified,
                   u.handle IS NOT NULL AS has_handle,
                   EXISTS (SELECT 1 FROM notification_devices d WHERE d.user_id = u.id) AS has_push,
                   COALESCE(w.n, 0) AS wishes,
                   (SELECT COUNT(*) FROM friendships f
                     WHERE f.status = 'ACCEPTED' AND (f.requester_id = u.id OR f.addressee_id = u.id)) AS friends,
                   COALESCE(p.n, 0) AS photos,
                   COALESCE(p.bytes, 0)
                     + CASE WHEN u.avatar_key IS NULL THEN 0 ELSE COALESCE(u.avatar_bytes, 0) END AS storage,
                   GREATEST(c.newest, w.newest) AS last_added
            FROM users u
            LEFT JOIN (SELECT k.user_id, COUNT(*) AS n, MAX(k.created_at) AS newest, MIN(k.created_at) AS oldest,
                              COUNT(*) FILTER (WHERE k.created_at < EXTRACT(EPOCH FROM o.created_at) * 1000)
                                AS before_signup
                         FROM copies k JOIN users o ON o.id = k.user_id
                        WHERE k.deleted_at IS NULL GROUP BY k.user_id) c ON c.user_id = u.id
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

    /** Milliseconds from signing up to the first copy. Negative when the copy was first. */
    private static final String DELAY = "(first_copy - EXTRACT(EPOCH FROM joined) * 1000)";

    private static final long HOUR = 3_600_000L;
    private static final long DAY = 24 * HOUR;

    private final JdbcClient jdbcClient;

    public List<Counts> page(
            String search, Collection<AdminUserGroup> groups, AdminUserSort sort, boolean descending, int page, int size) {
        // The column comes from the enum and never from the request, so this is not a string
        // anybody else gets to write.
        String order = " ORDER BY " + column(sort) + (descending ? " DESC" : " ASC") + " NULLS LAST, id";
        return jdbcClient
                .sql("SELECT * FROM (" + COUNTED + MATCHES + ") counted WHERE " + all(groups) + order + " LIMIT :size OFFSET :offset")
                .param("pattern", pattern(search))
                .param("size", size)
                .param("offset", (long) page * size)
                .query(AdminUserQuery::read)
                .list();
    }

    public long count(String search, Collection<AdminUserGroup> groups) {
        return jdbcClient
                .sql("SELECT COUNT(*) FROM (" + COUNTED + MATCHES + ") counted WHERE " + all(groups))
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

    /** How many accounts are in each group, by the same conditions the list filters with. */
    public List<AdminStatisticsDto.Group> groups() {
        String counts = Arrays.stream(AdminUserGroup.values())
                .map(group -> "COUNT(*) FILTER (WHERE " + condition(group) + ") AS " + group.name())
                .collect(Collectors.joining(", "));
        return jdbcClient
                .sql("SELECT " + counts + " FROM (" + COUNTED + ") counted")
                .query((row, index) -> {
                    List<AdminStatisticsDto.Group> groups = new java.util.ArrayList<>();
                    for (AdminUserGroup group : AdminUserGroup.values()) {
                        groups.add(new AdminStatisticsDto.Group(group, row.getLong(group.name())));
                    }
                    return groups;
                })
                .single();
    }

    public Usage usage() {
        return jdbcClient
                .sql("SELECT COUNT(*) AS users, COUNT(*) FILTER (WHERE copies > 0) AS with_copies,"
                        + " COALESCE(SUM(copies), 0) AS copies, COALESCE(SUM(before_signup), 0) AS before_signup,"
                        + " CAST(-MIN(" + DELAY + ") FILTER (WHERE before_signup > 0) / 1000 AS BIGINT) AS earliest"
                        + " FROM (" + COUNTED + ") counted")
                .query((row, index) -> new Usage(
                        row.getLong("users"),
                        row.getLong("with_copies"),
                        row.getLong("copies"),
                        row.getLong("before_signup"),
                        row.getObject("earliest", Long.class)))
                .single();
    }

    /** Weeks nothing happened in are in it too, as zeros, or a chart would close the gap. */
    public List<AdminWeekDto> weeks() {
        return jdbcClient
                .sql("""
                        WITH joined AS (
                            SELECT DATE_TRUNC('week', created_at AT TIME ZONE 'Europe/Berlin') AS week,
                                   COUNT(*) AS n
                              FROM users GROUP BY 1),
                        added AS (
                            SELECT DATE_TRUNC('week', TO_TIMESTAMP(created_at / 1000.0) AT TIME ZONE 'Europe/Berlin')
                                     AS week,
                                   COUNT(*) AS n, COUNT(DISTINCT user_id) AS people
                              FROM copies WHERE deleted_at IS NULL GROUP BY 1),
                        -- A device whose clock is years off must not stretch the axis.
                        span AS (
                            SELECT LEAST((SELECT MIN(week) FROM joined),
                                         (SELECT MIN(week) FROM added
                                           WHERE week >= (SELECT MIN(week) FROM joined) - INTERVAL '8 weeks')) AS first,
                                   DATE_TRUNC('week', NOW() AT TIME ZONE 'Europe/Berlin') AS last)
                        SELECT CAST(w AS DATE) AS start, COALESCE(j.n, 0) AS new_users,
                               COALESCE(a.n, 0) AS copies, COALESCE(a.people, 0) AS contributors
                          FROM span CROSS JOIN LATERAL GENERATE_SERIES(span.first, span.last, INTERVAL '7 days') w
                          LEFT JOIN joined j ON j.week = w
                          LEFT JOIN added a ON a.week = w
                         ORDER BY w
                        """)
                .query((row, index) -> new AdminWeekDto(
                        row.getObject("start", LocalDate.class),
                        row.getLong("new_users"),
                        row.getLong("copies"),
                        row.getLong("contributors")))
                .list();
    }

    /** Every group at once. The conditions are this class's own text, never the request's. */
    private static String all(Collection<AdminUserGroup> groups) {
        return groups.isEmpty()
                ? "TRUE"
                : groups.stream().map(group -> "(" + condition(group) + ")").collect(Collectors.joining(" AND "));
    }

    /** What makes an account one of the group, over the columns of {@link #COUNTED}. */
    private static String condition(AdminUserGroup group) {
        return switch (group) {
            case BEFORE_SIGNUP -> "before_signup > 0";
            case FIRST_DAYS_BEFORE -> DELAY + " < -" + DAY;
            case FIRST_HOURS_BEFORE -> DELAY + " >= -" + DAY + " AND " + DELAY + " < -" + HOUR;
            case FIRST_MINUTES_BEFORE -> DELAY + " >= -" + HOUR + " AND " + DELAY + " < 0";
            case FIRST_MINUTES_AFTER -> DELAY + " >= 0 AND " + DELAY + " < " + HOUR;
            case FIRST_HOURS_AFTER -> DELAY + " >= " + HOUR + " AND " + DELAY + " < " + DAY;
            case FIRST_DAYS_AFTER -> DELAY + " >= " + DAY;
            case NO_COPIES -> "copies = 0";
            case COPIES_1_TO_9 -> "copies BETWEEN 1 AND 9";
            case COPIES_10_TO_49 -> "copies BETWEEN 10 AND 49";
            case COPIES_50_TO_99 -> "copies BETWEEN 50 AND 99";
            case COPIES_100_UP -> "copies >= 100";
            case ACTIVE_7_DAYS -> addedWithin(7);
            case ACTIVE_30_DAYS -> addedWithin(30);
            case EMAIL_UNVERIFIED -> "NOT verified";
            case METHOD_GOOGLE -> "method = 'google'";
            case METHOD_APPLE -> "method = 'apple'";
            case METHOD_EMAIL -> "method = 'email'";
            case METHOD_UNKNOWN -> "method IS NULL OR method NOT IN ('google', 'apple', 'email')";
            case PLATFORM_IOS -> "platform = 'IOS'";
            case PLATFORM_ANDROID -> "platform = 'ANDROID'";
            case PLATFORM_WEB -> "platform = 'WEB'";
            case PLATFORM_UNKNOWN -> "platform IS NULL";
            case WITH_HANDLE -> "has_handle";
            case WITH_WISHES -> "wishes > 0";
            case WITH_FRIENDS -> "friends > 0";
            case WITH_PHOTOS -> "photos > 0";
            case WITH_PUSH -> "has_push";
        };
    }

    private static String addedWithin(int days) {
        return "last_added >= EXTRACT(EPOCH FROM NOW() - INTERVAL '" + days + " days') * 1000";
    }

    private static Counts read(java.sql.ResultSet row, int index) throws java.sql.SQLException {
        return new Counts(
                row.getObject("id", UUID.class),
                row.getLong("copies"),
                row.getLong("before_signup"),
                row.getObject("first_copy", Long.class),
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
            UUID id,
            long copies,
            long copiesBeforeSignup,
            Long firstCopyAt,
            long wishes,
            long friends,
            long photos,
            long storageBytes,
            Long lastAddedAt) {}

    public record Usage(
            long users, long usersWithCopies, long copies, long copiesBeforeSignup, Long earliestFirstCopySeconds) {}
}

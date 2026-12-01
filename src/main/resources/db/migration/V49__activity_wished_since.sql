-- When the wish behind a WISH_FULFILLED line was made.
--
-- The detail sheet says "Was on their wishlist · since 14 March". The wish itself is soft
-- deleted once it is fulfilled and may be purged later, so the date is copied onto the line
-- when it is written, the same way the title is.
ALTER TABLE activity_events ADD COLUMN wished_since TIMESTAMPTZ;

-- Backfilled from the wishes, which are still there (soft deleted) for most lines already on
-- somebody's feed. A line names either the album itself or a pressing of it; both are tried,
-- and the oldest matching wish wins. Lines whose wish cannot be found stay null, and the
-- sheet then draws the tag without a date.
UPDATE activity_events e
SET wished_since = to_timestamp(w.created_at / 1000.0)
FROM (
    SELECT e2.id AS event_id, min(wi.created_at) AS created_at
    FROM activity_events e2
    LEFT JOIN releases r ON r.external_id = e2.release_id
    LEFT JOIN release_groups g ON g.id = r.release_group_id
    JOIN wishlist_items wi
        ON wi.user_id = e2.actor_id
        AND (wi.album_id = e2.release_id OR wi.album_id = g.external_id)
        AND to_timestamp(wi.created_at / 1000.0) <= e2.occurred_at
    WHERE e2.type = 'WISH_FULFILLED'
    GROUP BY e2.id
) w
WHERE e.id = w.event_id;

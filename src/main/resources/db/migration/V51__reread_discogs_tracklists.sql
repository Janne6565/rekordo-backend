-- Discogs tracklists stored by v1.2.0 may read a range of silent tracks ("10-65") as a disc.
-- Forgetting that they were asked makes the next open read each one again, which replaces
-- its rows. The old rows stay until then.
UPDATE releases
SET tracks_fetched_at = NULL
WHERE external_id LIKE 'discogs:%'
  AND tracks_fetched_at IS NOT NULL;

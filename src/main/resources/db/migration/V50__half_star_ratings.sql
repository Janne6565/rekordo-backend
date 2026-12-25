-- Half stars.
--
-- The clients can give four and a half now, and an INTEGER has no way of saying so. Whatever
-- was rated before stays what it was: a whole number of stars is still a whole number.
--
-- DOUBLE PRECISION rather than NUMERIC because it is what Hibernate validates a Double
-- against, and because a half is exact in binary -- nothing here is ever rounded. No CHECK on
-- the scale, for the reason a push has always been lenient: one row that violates it takes
-- the whole batch down with it.

ALTER TABLE copies ALTER COLUMN rating TYPE DOUBLE PRECISION;

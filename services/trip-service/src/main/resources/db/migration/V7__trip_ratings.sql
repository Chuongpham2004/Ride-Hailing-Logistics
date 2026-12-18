-- Two-way ratings after a completed trip: the customer rates the driver and the driver rates the
-- customer, once each. Append-only: a rating cannot be changed or withdrawn.
CREATE TABLE trip_ratings (
    id          UUID         PRIMARY KEY,
    trip_id     UUID         NOT NULL REFERENCES trips (id),
    rater_type  VARCHAR(10)  NOT NULL CHECK (rater_type IN ('CUSTOMER', 'DRIVER')),
    rater_id    UUID         NOT NULL,
    ratee_id    UUID         NOT NULL,
    stars       SMALLINT     NOT NULL CHECK (stars BETWEEN 1 AND 5),
    comment     VARCHAR(300),
    created_at  TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_trip_ratings_side UNIQUE (trip_id, rater_type)
);

-- A person's score: ratings they received from the other side.
CREATE INDEX ix_trip_ratings_ratee ON trip_ratings (ratee_id, rater_type);

CREATE FUNCTION reject_rating_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'trip_ratings is append-only';
END;
$$;

CREATE TRIGGER trg_trip_ratings_immutable
    BEFORE UPDATE OR DELETE ON trip_ratings
    FOR EACH ROW EXECUTE FUNCTION reject_rating_change();

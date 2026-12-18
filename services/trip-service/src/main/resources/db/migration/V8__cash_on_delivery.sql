-- Cash on delivery (COD): the recipient pays the goods' price in cash to the driver at the door;
-- the driver hands it to the platform later. In VND (whole đồng), 0 = no COD.
ALTER TABLE delivery_details
    ADD COLUMN cod_amount BIGINT NOT NULL DEFAULT 0 CHECK (cod_amount >= 0);

-- One row per delivery whose COD the driver confirmed collecting, written with the completion.
-- Finance marks it remitted once the driver has handed the cash over; nothing is ever deleted.
CREATE TABLE cod_collections (
    trip_id       UUID         PRIMARY KEY REFERENCES trips (id),
    driver_id     UUID         NOT NULL,
    amount        BIGINT       NOT NULL CHECK (amount > 0),
    collected_at  TIMESTAMPTZ  NOT NULL,
    remitted_at   TIMESTAMPTZ,
    remitted_by   UUID,
    remit_note    VARCHAR(300),
    version       BIGINT       NOT NULL,
    CONSTRAINT ck_cod_remitted CHECK ((remitted_at IS NULL) = (remitted_by IS NULL))
);

-- What each driver still holds, and the finance list by date.
CREATE INDEX ix_cod_collections_driver ON cod_collections (driver_id, remitted_at);
CREATE INDEX ix_cod_collections_collected ON cod_collections (collected_at);

CREATE FUNCTION reject_cod_delete() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'cod_collections rows are never deleted';
END;
$$;

CREATE TRIGGER trg_cod_collections_no_delete
    BEFORE DELETE ON cod_collections
    FOR EACH ROW EXECUTE FUNCTION reject_cod_delete();

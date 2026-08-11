CREATE TABLE event (
    id         uuid        PRIMARY KEY,
    name       text        NOT NULL,
    venue      text,
    starts_at  timestamptz NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE reservation (
    id               uuid        PRIMARY KEY,
    event_id         uuid        NOT NULL REFERENCES event (id),
    customer_ref     text        NOT NULL,
    status           text        NOT NULL,
    expires_at       timestamptz NOT NULL,
    payment_id       text,
    payment_attempts int         NOT NULL DEFAULT 0,
    last_attempt_at  timestamptz,
    failure_reason   text,
    created_at       timestamptz NOT NULL DEFAULT now(),
    updated_at       timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE seat (
    id          uuid       PRIMARY KEY,
    event_id    uuid       NOT NULL REFERENCES event (id),
    section     text       NOT NULL,
    row_label   text       NOT NULL,
    number      int        NOT NULL,
    price_minor bigint     NOT NULL,
    -- varchar, not char: char(3) is bpchar in Postgres and space-pads its values.
    currency    varchar(3) NOT NULL,
    status      text       NOT NULL,
    held_by     uuid       REFERENCES reservation (id),
    held_until  timestamptz,
    -- Also the index behind the availability listing: the columns are the filter
    -- plus the sort order, so the query needs no separate sort step.
    CONSTRAINT seat_position_unique UNIQUE (event_id, section, row_label, number),
    CONSTRAINT seat_hold_consistent CHECK (
        (status = 'HELD' AND held_by IS NOT NULL AND held_until IS NOT NULL)
        OR (status <> 'HELD'))
);

CREATE TABLE reservation_seat (
    reservation_id uuid   NOT NULL REFERENCES reservation (id) ON DELETE CASCADE,
    seat_id        uuid   NOT NULL REFERENCES seat (id),
    -- Price captured at hold time, so a later price change does not rewrite what
    -- the customer agreed to.
    price_minor    bigint NOT NULL,
    PRIMARY KEY (reservation_id, seat_id)
);

CREATE INDEX reservation_status_attempt_idx ON reservation (status, last_attempt_at);

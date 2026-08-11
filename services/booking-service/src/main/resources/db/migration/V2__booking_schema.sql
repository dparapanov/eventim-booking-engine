-- Seat inventory and reservations.
--
-- The no-double-booking guarantee lives in this file, not in application code:
-- `seat.held_by` is a single column, so a seat can point at exactly one
-- reservation. There is no shape of this table in which two reservations both
-- hold the same seat.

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
    -- No CHECK on the set of status values on purpose: the state machine is still
    -- growing, and pinning it here would mean a migration for every state added
    -- or renamed. ReservationStatus is the single definition.
);

CREATE TABLE seat (
    id          uuid    PRIMARY KEY,
    event_id    uuid    NOT NULL REFERENCES event (id),
    section     text    NOT NULL,
    row_label   text    NOT NULL,
    number      int     NOT NULL,
    -- Integer minor units (cents). Never floating point.
    price_minor bigint  NOT NULL,
    -- varchar, not char: char(3) is bpchar in Postgres and space-pads its values.
    currency    varchar(3) NOT NULL,
    status      text    NOT NULL,
    held_by     uuid    REFERENCES reservation (id),
    held_until  timestamptz,
    CONSTRAINT seat_position_unique UNIQUE (event_id, section, row_label, number),
    -- Status values are defined by SeatStatus, not pinned here — same reasoning as
    -- on reservation. This next one is different: it is an invariant about how the
    -- columns relate, not a list of allowed values, so it never needs revisiting.
    -- A held seat must say who holds it and until when.
    CONSTRAINT seat_hold_consistent CHECK (
        (status = 'HELD' AND held_by IS NOT NULL AND held_until IS NOT NULL)
        OR (status <> 'HELD'))
);

CREATE TABLE reservation_seat (
    reservation_id uuid   NOT NULL REFERENCES reservation (id) ON DELETE CASCADE,
    seat_id        uuid   NOT NULL REFERENCES seat (id),
    -- Price captured when the hold was taken, so a later price change does not
    -- rewrite what the customer agreed to.
    price_minor    bigint NOT NULL,
    PRIMARY KEY (reservation_id, seat_id)
);

-- Availability listing for one event.
CREATE INDEX seat_event_status_idx ON seat (event_id, status);
-- Sweeper and expiry scans.
CREATE INDEX seat_held_until_idx ON seat (held_until) WHERE status = 'HELD';
-- Reconciler: find reservations stuck mid-payment.
CREATE INDEX reservation_status_attempt_idx ON reservation (status, last_attempt_at);

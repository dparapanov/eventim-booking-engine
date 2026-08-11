CREATE TABLE payment (
    id             uuid        PRIMARY KEY,
    reservation_id uuid        NOT NULL UNIQUE,
    amount_minor   bigint      NOT NULL,
    currency       varchar(3)  NOT NULL,
    status         text        NOT NULL,
    failure_reason text,
    created_at     timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE refund (
    id           uuid        PRIMARY KEY,
    payment_id   uuid        NOT NULL UNIQUE REFERENCES payment (id),
    amount_minor bigint      NOT NULL,
    reason       text,
    created_at   timestamptz NOT NULL DEFAULT now()
);

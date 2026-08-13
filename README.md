# Eventim Booking Engine

A high-concurrency event ticketing engine: two Spring Boot services backed by
PostgreSQL, packaged with Carvel and deployed to a local `kind` cluster by
kapp-controller.

The design goal that drives everything else: **no double-bookings and no leaked
inventory**, under traffic spikes, slow payments, and process failures.

```bash
./scripts/setup.sh
```

One command, clean machine to a verified running stack in about three and a
half minutes. It ends by proving the guarantee against the deployed cluster:
fifty concurrent requests for a single seat, one `201`, forty-nine `409`s.

## Requirements

| Tool | Purpose |
| --- | --- |
| JDK 17+ | Gradle downloads JDK 21 automatically if absent |
| Docker | local Postgres, image builds, kind nodes, registry |
| kind, kubectl | local cluster |
| ytt, kbld, kapp, imgpkg, kctrl | Carvel toolchain |

```bash
brew tap carvel-dev/carvel && brew trust carvel-dev/carvel
brew install ytt kbld kapp imgpkg vendir kctrl kind kubernetes-cli
```

## Quick start

```bash
./gradlew build                          # compile and test both services
./gradlew :services:booking-service:bootRun   # run it (starts Postgres too)

./scripts/cluster-up.sh          # registry + 3-node kind cluster + kapp-controller
./scripts/setup.sh               # the full path: build, publish, reconcile, verify
./scripts/cluster-down.sh        # tear the cluster down
```

Two commands worth knowing when something looks wrong:

```bash
kubectl get packagerepositories,packageinstalls,pods -n eventim   # what is deployed
curl -sk https://localhost:5001/v2/_catalog                       # what was published
```

Both services share one Postgres server and a database each, so the seat table
can be watched directly while requests are in flight:

```bash
kubectl exec -it -n eventim deploy/postgres -- psql -U eventim -d booking
kubectl exec -it -n eventim deploy/postgres -- psql -U eventim -d payment
```

## The API

Three endpoints, as the brief specifies. A demo event with 40 seats is seeded by
migration under a fixed id, so nothing has to be looked up first.

```bash
EVENT=11111111-1111-1111-1111-111111111111
BOOKING=http://localhost:18080

# real-time availability: AVAILABLE, HELD or BOOKED
curl -s $BOOKING/v1/events/$EVENT/seats | jq '.[:3]'

# hold specific seats for five minutes, all of them or none
SEATS=$(curl -s $BOOKING/v1/events/$EVENT/seats \
        | jq -c '[.[] | select(.status=="AVAILABLE") | .id][:2]')
RESERVATION=$(curl -s -X POST $BOOKING/v1/reservations \
  -H 'Content-Type: application/json' \
  -d "{\"eventId\":\"$EVENT\",\"seatIds\":$SEATS,\"customerRef\":\"me\"}" \
  | jq -r .reservationId)

# pay and book. The amount is computed from the reservation, never sent by the caller
curl -s -X POST $BOOKING/v1/checkout -H 'Content-Type: application/json' \
  -d "{\"reservationId\":\"$RESERVATION\",\"paymentMethod\":\"card-token\"}" | jq
```

### Making it fail on purpose

Two headers on `POST /v1/checkout` are passed through to the payment service, so
every failure path is reachable from one call.

| Header | What happens |
| --- | --- |
| `X-Simulate-Failure: decline` | `402`, reservation `FAILED`, seats released |
| `X-Simulate-Failure: error` | `503`, reservation left `PAYMENT_PENDING` for the reconciler |
| `X-Simulate-Delay-Ms: 2000` | the provider is slow; checkout still succeeds |
| `X-Simulate-Delay-Ms: 20000` | exceeds the 10s read timeout, so the reconciler finishes the job |

```bash
curl -s -X POST $BOOKING/v1/checkout -H 'Content-Type: application/json' \
  -H 'X-Simulate-Failure: decline' \
  -d "{\"reservationId\":\"$RESERVATION\",\"paymentMethod\":\"bad-card\"}" | jq
```

To watch a hold lapse mid-payment — the case that ends in an automatic refund —
shorten the hold rather than waiting five minutes, then pay slowly:

```bash
kubectl set env deploy/booking-service -n eventim EVENTIM_BOOKING_HOLD_TTL=3s
# ...hold a seat, then check out with X-Simulate-Delay-Ms: 6000
```

The result is a `409`, the reservation in `REFUNDED`, the seat back to
`AVAILABLE`, and a refund row in the payment database — both invariants holding
while the two of them briefly disagreed.

That edit is drift, and kapp-controller undoes it on its next sync: the packaged
value is the source of truth, and the cluster pulls itself back to it. Changing
it properly means editing the value in `installs/` and re-running `setup.sh`.

### Killing it mid-payment

The hardest case is a process that dies between taking the money and booking
the seats. Start a slow checkout, then destroy every replica serving it:

```bash
curl -s -X POST $BOOKING/v1/checkout -H 'Content-Type: application/json' \
  -H 'X-Simulate-Delay-Ms: 15000' \
  -d "{\"reservationId\":\"$RESERVATION\",\"paymentMethod\":\"card\"}" &

kubectl delete pod -n eventim -l app.kubernetes.io/name=booking-service \
  --grace-period=0 --force
```

The caller gets nothing: the connection dies with the pod. The reservation is
left in `PAYMENT_PENDING`, which is the durable record that a payment was in
flight — there is no outbox table, because the reservation row already is one.

About twenty seconds after the replicas come back, the reconciler finds it,
replays the charge, and finishes the booking:

```
reservation right after restart: PAYMENT_PENDING
  → CONFIRMED after 20s

charges recorded for this reservation: 1
refunds: 0
seats booked to it: 2
```

One charge, not two. Replaying is safe because `POST /v1/payments` is idempotent
per reservation, so the reconciler learns the original outcome instead of taking
more money — which is what makes an unknown outcome recoverable rather than a
guess.

## Development loop

Local iteration never touches Kubernetes. `compose.yaml` runs one Postgres with
a database per service, and Spring Boot's docker-compose support starts it on
`bootRun`, so a change is one command away — or one click from IntelliJ.

| | Booking | Payment |
| --- | --- | --- |
| URL | `http://localhost:18080` | `http://localhost:18081` |
| Database | `booking` | `payment` |
| Port inside the container | 8080 | 8081 |
| In-cluster NodePort | 30080 → host 18080 | 30081 → host 18081 |

The URL is the same whether a service is running locally via `bootRun` or
deployed to the cluster, so curl commands and demo scripts don't change.

The two services share a Postgres *container* but never a schema, so they stay
independently deployable while the demo stays a single container.

The ports are 18080/18081 rather than 8080/8081, which are the most contended
ports on a developer machine. `cluster-up.sh` checks them before creating the
cluster and names the offending container if one is taken; override with
`BOOKING_HOST_PORT` / `PAYMENT_HOST_PORT`.

## Layout

```
services/          Spring Boot sources, one Gradle subproject each
packages/          Carvel Package CRs, ytt templates, kbld config  (build-time)
installs/          PackageInstall CRs and values                   (deploy-time)
scripts/           setup.sh and the local platform lifecycle
specs/             implementation plan and open decisions
docs/              design notes and decision records
```

The `packages/` and `installs/` split is the point of the exercise: the first is
authored by whoever builds the software, the second by whoever runs it.

## How a commit becomes a running pod

```
Gradle  ──► jar ──► Docker image ─┐
                                  ├──► local registry ──► kapp-controller ──► pods
ytt templates ──► imgpkg bundle ──┘        (the seam)         (reconciles)
```

`scripts/setup.sh` prints its stages as **BUILD**, **PUBLISH**, **RECONCILE**.
In production the first two run in CI on commit and the third is the cluster's
job; they share one script here only because a reviewer has one laptop and no CI.
kapp-controller never builds anything — it has no source and no Docker daemon,
so it can only reconcile artifacts that already exist in the registry.

`kind load docker-image` is deliberately *not* used: kapp-controller fetches
imgpkg bundles over a registry API, and a sideloaded image is invisible to it.
That is why a registry exists from the very first script — and why it serves
TLS, since kapp-controller's fetcher has no plain-HTTP mode. See
[docs/packaging.md](docs/packaging.md).

## How the concurrency guarantee works

Seats are claimed by one statement, in `SeatRepository.claimSeats`:

```sql
UPDATE seat SET status='HELD', held_by=:reservationId, held_until=:heldUntil
 WHERE event_id=:eventId AND id IN (:seatIds)
   AND (status='AVAILABLE' OR (status='HELD' AND held_until < now()))
```

There is no read-then-write, so there is no window between checking a seat and
taking it. The caller compares the affected-row count against the number of
seats requested and rolls back if they differ — that is what makes a reservation
all-or-nothing.

Under READ COMMITTED, the loser of a race does not act on what it saw when it
started. It blocks on the row lock the winner holds, and when that lock is
released Postgres re-evaluates the `WHERE` clause against the newly committed
row. The seat no longer matches, so the loser updates zero rows and fails
cleanly. This is why the guard has to be in SQL rather than in Java: it must be
a condition the database re-checks after waiting.

Nothing is rolled back by Postgres itself. Both transactions succeed at the
database level; the loser simply updates nothing, and the application turns that
row count into a 409.

`held_until < now()` is also the entire expiry mechanism. A lapsed hold is
claimable by the next buyer, who takes it atomically, so no sweeper exists and
correctness never depends on a background job being alive. Reads apply the same
predicate, which is why the availability endpoint reports a seat with a lapsed
hold as `AVAILABLE` even though its stored status still says `HELD`.

`now()` comes from the database, never the JVM. With several replicas, clock
skew between pods would otherwise let two of them disagree about whether a hold
has lapsed.

## Design trade-offs

### One charge per reservation

`payment.reservation_id` carries a `UNIQUE` constraint, and a charge is recorded
with `INSERT … ON CONFLICT (reservation_id) DO NOTHING`. The affected-row count
tells the caller whether this request created the charge or replayed an existing
one, which is what makes `POST /v1/payments` idempotent: a retry after a timeout
returns the original outcome and stores nothing new. It is the same mechanism as
seat acquisition — a conditional write whose row count is the answer — rather
than a second idea to understand.

The cost is that a reservation gets **one payment attempt, ever**. A customer
whose card is declined cannot try a different one against the same reservation.

That is acceptable here only because of how the rest of the system behaves: a
decline moves the reservation to `FAILED` and releases the seats, and the
five-minute hold is not extended, so "try another card" means choosing seats
again and getting a new `reservationId` — a different row, which works. If the
hold ever survived a decline, this constraint would be wrong, and the fix is a
client-supplied idempotency key in its own table, allowing many attempts per
reservation with one charge per key. That is how real payment APIs do it, and it
is deliberately not built here because nothing in the brief needs it.

### Giving up strands money rather than inventory

The reconciler stops after a fixed number of attempts and parks the reservation
in `NEEDS_ATTENTION`. Because it can only reach that point when the payment
service is unreachable, it cannot refund on the way out — so it releases the
seats and leaves the charge, if one succeeded, for a human to reverse.

That is a deliberate choice between the two invariants. "At most one owner per
seat" is enforced structurally and no operator can repair leaked inventory by
hand; a stranded payment is a support ticket. So the seats go back on sale and
`NEEDS_ATTENTION` is the trace that says where to look. Retrying forever would
protect neither and would let a single unreachable provider starve the batch.

### Overlapping seat sets can deadlock, and that is answered with a 409

Seat acquisition locks rows by `id IN (...)`; promoting and releasing them lock
by `held_by`. Different predicates can be planned with different row-lock
orders, so two transactions whose seat sets overlap can form a cycle. Postgres
detects it and aborts one with `40P01`, having written nothing.

Rather than force a global lock order with an `ORDER BY id ... FOR UPDATE`
subselect — which would turn the single conditional `UPDATE` at the heart of the
design into a lock-then-write pair — the loser is mapped to a `409` that says
the request is safe to retry. The alternative buys prevention at the cost of the
property that makes the acquisition easy to reason about.

### The simulated provider hides a harder problem

This service *is* the payment provider, so recording the charge and making it
are one atomic statement and there is no window between them. A real provider
would put a network call in the middle, and this shape would no longer be safe:
both concurrent requests would reach the provider before either wrote a row.

The row would have to be claimed first, as a lease on the right to call out —
insert `PENDING`, call the provider, update with the outcome — which also forces
an answer for the request that loses the race and finds no outcome yet. Even
then the durable guarantee would not come from this table: a crash between
charging and recording leaves money taken and nothing written, and only the
provider's own idempotency key makes the retry safe. That key would have to be
derived from `reservationId` rather than randomly generated, or a retry after a
crash presents a new key and is charged again.

## Roadmap

Full plan, decisions and cut list: [specs/plan.md](specs/plan.md).

| Phase | Scope | State |
| --- | --- | --- |
| 0 | Repo skeleton, Gradle build, local platform, verified Carvel loop | **done** |
| 1 | Seat/reservation schema and the concurrency core | **done** |
| 2 | Booking API: seats, reservations | **done** |
| 3 | Payment API: payments, refunds, idempotency, simulation headers | **done** |
| 4 | Checkout saga, compensation, reconciler | **done** |
| 5 | Images (BUILD stage) | **done** |
| 6 | Carvel packaging (PUBLISH + RECONCILE stages) | **done** |
| 7 | setup.sh end to end | **done** |
| 8 | Load and chaos testing, trade-off docs, demo | in progress |

The guarantee the assignment is graded on is already in place: seat acquisition
is a single atomic conditional `UPDATE` whose affected-row count must equal the
number of seats requested, with lazy expiry of stale holds, so correctness never
depends on a background job being alive. A test drives 64 threads at one seat
and asserts exactly one winner.
